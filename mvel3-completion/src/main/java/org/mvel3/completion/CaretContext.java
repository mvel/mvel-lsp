package org.mvel3.completion;

import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.Token;
import org.mvel3.parser.antlr4.Mvel3Lexer;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

/**
 * What the tokens around the caret say about the place where the user is typing.
 * <p>
 * This looks at tokens only, so it works on a document that does not parse. It answers:
 * is the caret in a comment or a string, is a name being typed, what precedes that name
 * ({@code .}, {@code ?.}, {@code !.}, {@code ./}), which brackets are still open, and is
 * the caret inside a {@code with} or {@code modify} block.
 * <p>
 * Offsets are indexes into the text as Java sees it (UTF-16 units), as the LSP gives them.
 */
final class CaretContext {

    /** What the token before the caret, or before the name being typed, asks for. */
    enum Trigger {
        /** {@code a.}, {@code a?.} or {@code a!.}: a member of the value before it. */
        MEMBER,
        /** {@code a./} or {@code a./b/}: a step of an OOPath. */
        OOPATH_STEP,
        /** Anything else. */
        NONE
    }

    /** A block that works on one object: its properties can be named without a qualifier. */
    record TargetBlock(String targetExpression, int startOffset, boolean compact) {
    }

    /** An import that is being typed: {@code import java.util.} has the qualifier {@code java.util}. */
    record ImportPath(boolean isStatic, String qualifier) {
    }

    enum MatchPosition {
        /**
         * At a field-name position: {@code { <here>, ... }} or {@code { name: "Ann", <here> }}.
         */
        FIELD_NAME,
        /**
         * At a field-value position: {@code { field: <here>, ... }}.
         */
        FIELD_VALUE,
        /**
         * Between the inner and outer closing braces: {@code { ... } <here> }}.
         */
        AFTER_PATTERN
    }


    private enum BraceKind {
        /**
         * Statements: a method body, a control-flow block, a lambda body, a class body.
         */
        BLOCK,
        /**
         * Values or types: an array initializer, an iterable literal, {@code {T}}.
         */
        VALUE,
        /**
         * {@code with (target) { ... }} or {@code modify (target) { ... }}.
         */
        TARGET_BLOCK,
        /**
         * {@code target{name = value, ...}}.
         */
        COMPACT_WITH,
        /**
         * The outer brace of {@code match(expr) { structuralPattern }}.
         */
        MATCH_OUTER,
        /**
         * The inner brace of a structural pattern: {@code { field: value, ... }}.
         */
        MATCH_PATTERN
    }

    private record Open(Token token, int index, BraceKind kind) {
    }

    /** Whether the document is a compilation unit, or statements and expressions with nothing around them. */
    enum DocumentKind {
        UNIT, SCRIPT
    }

    /** Words after which a name and a brace are a declaration, not a compact {@code with}. */
    private static final Set<Integer> DECLARATION_WORDS = Set.of(
            Mvel3Lexer.CLASS, Mvel3Lexer.INTERFACE, Mvel3Lexer.ENUM, Mvel3Lexer.RECORD,
            Mvel3Lexer.EXTENDS, Mvel3Lexer.IMPLEMENTS, Mvel3Lexer.PERMITS, Mvel3Lexer.THROWS);

    private static final Set<Integer> MODIFIERS = Set.of(
            Mvel3Lexer.PUBLIC, Mvel3Lexer.PROTECTED, Mvel3Lexer.PRIVATE, Mvel3Lexer.ABSTRACT, Mvel3Lexer.STATIC,
            Mvel3Lexer.FINAL, Mvel3Lexer.STRICTFP, Mvel3Lexer.SEALED, Mvel3Lexer.NON_SEALED);

    private final String text;
    private final int caretOffset;
    /** Tokens on the default channel that end at or before the caret, without the name being typed. */
    private final List<Token> before = new ArrayList<>();
    private final Deque<Open> open = new ArrayDeque<>();
    private CommonTokenStream stream;
    private Token nameAtCaret;
    private boolean insideCommentOrString;
    private int caretTokenIndex;

    CaretContext(String text, int caretOffset) {
        this.text = text;
        this.caretOffset = Math.max(0, Math.min(caretOffset, text.length()));
        scan();
    }

    private void scan() {
        int caret = text.codePointCount(0, caretOffset);
        Mvel3Lexer lexer = new Mvel3Lexer(CharStreams.fromString(text));
        lexer.removeErrorListeners();
        stream = new CommonTokenStream(lexer);
        stream.fill();
        caretTokenIndex = stream.size() - 1; // the end of the document, unless a token is found below
        for (Token token : stream.getTokens()) {
            if (token.getChannel() == Token.DEFAULT_CHANNEL && token.getStartIndex() >= caret) {
                caretTokenIndex = token.getTokenIndex();
                break;
            }
        }

        for (Token token : stream.getTokens()) {
            int type = token.getType();
            if (type == Token.EOF || token.getStartIndex() >= caret) {
                break;
            }
            boolean caretInside = token.getStopIndex() + 1 > caret;
            boolean caretAtEnd = token.getStopIndex() + 1 == caret;
            if (isCommentOrString(type)) {
                // a line comment goes on to the end of its line, so its end is still inside it
                if (caretInside || (caretAtEnd && type == Mvel3Lexer.LINE_COMMENT)) {
                    insideCommentOrString = true;
                    return;
                }
            }
            if (token.getChannel() != Token.DEFAULT_CHANNEL) {
                continue;
            }
            if ((caretInside || caretAtEnd) && Tokens.isWord(type)) {
                nameAtCaret = token;
                caretTokenIndex = token.getTokenIndex();
                break;
            }
            if (caretInside) {
                break; // the caret splits an operator or a number: nothing useful before it
            }
            track(token);
            before.add(token);
        }
    }

    private static boolean isCommentOrString(int type) {
        return type == Mvel3Lexer.COMMENT || type == Mvel3Lexer.LINE_COMMENT
                || type == Mvel3Lexer.STRING_LITERAL || type == Mvel3Lexer.TEXT_BLOCK
                || type == Mvel3Lexer.CHAR_LITERAL;
    }

    private void track(Token token) {
        switch (token.getType()) {
            case Mvel3Lexer.LPAREN, Mvel3Lexer.LBRACK -> open.push(new Open(token, before.size(), BraceKind.VALUE));
            case Mvel3Lexer.LBRACE -> open.push(new Open(token, before.size(), classifyBrace()));
            case Mvel3Lexer.RPAREN -> close(Mvel3Lexer.LPAREN);
            case Mvel3Lexer.RBRACK -> close(Mvel3Lexer.LBRACK);
            case Mvel3Lexer.RBRACE -> close(Mvel3Lexer.LBRACE);
            default -> {
            }
        }
    }

    private void close(int openType) {
        // tolerate unbalanced brackets: drop what was opened inside and never closed
        for (Iterator<Open> it = open.iterator(); it.hasNext(); ) {
            Open candidate = it.next();
            if (candidate.token().getType() == openType) {
                while (open.peek() != candidate) {
                    open.pop();
                }
                open.pop();
                return;
            }
        }
    }

    private BraceKind classifyBrace() {
        if (before.isEmpty()) {
            return BraceKind.BLOCK;
        }
        Token previous = before.get(before.size() - 1);
        switch (previous.getType()) {
            case Mvel3Lexer.RPAREN:
                int headerKind = blockHeaderKeyword(before.size() - 1);
                if (headerKind == Mvel3Lexer.WITH || headerKind == Mvel3Lexer.MODIFY) {
                    return BraceKind.TARGET_BLOCK;
                }
                if (headerKind == Mvel3Lexer.MATCH_KW) {
                    return BraceKind.MATCH_OUTER;
                }
                return BraceKind.BLOCK;
            case Mvel3Lexer.ARROW, Mvel3Lexer.SEMI, Mvel3Lexer.RBRACE, Mvel3Lexer.COLON,
                 Mvel3Lexer.ELSE, Mvel3Lexer.TRY, Mvel3Lexer.DO, Mvel3Lexer.FINALLY,
                 Mvel3Lexer.STATIC, Mvel3Lexer.GT:
                return BraceKind.BLOCK;
            case Mvel3Lexer.LBRACE:
                if (!open.isEmpty() && open.peek().kind() == BraceKind.MATCH_OUTER) {
                    return BraceKind.MATCH_PATTERN;
                }
                return open.isEmpty() || open.peek().kind() != BraceKind.VALUE ? BraceKind.BLOCK : BraceKind.VALUE;
            default:
                if (Tokens.isName(previous.getType())) {
                    return isTypeDeclarationHeader() ? BraceKind.BLOCK : BraceKind.COMPACT_WITH;
                }
                return BraceKind.VALUE;
        }
    }

    private int blockHeaderKeyword(int closingParenIndex) {
        int openingParen = matchingOpen(closingParenIndex);
        if (openingParen < 1) {
            return -1;
        }
        return before.get(openingParen - 1).getType();
    }

    /** The index in {@link #before} of the bracket that the closing bracket at the index matches, or -1. */
    private int matchingOpen(int closingIndex) {
        int depth = 0;
        for (int i = closingIndex; i >= 0; i--) {
            int type = before.get(i).getType();
            if (type == Mvel3Lexer.RPAREN || type == Mvel3Lexer.RBRACK || type == Mvel3Lexer.RBRACE) {
                depth++;
            } else if (type == Mvel3Lexer.LPAREN || type == Mvel3Lexer.LBRACK || type == Mvel3Lexer.LBRACE) {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    /** Whether the tokens since the last statement boundary are the header of a type or the end of a method header. */
    private boolean isTypeDeclarationHeader() {
        for (int i = before.size() - 1; i >= 0; i--) {
            int type = before.get(i).getType();
            if (type == Mvel3Lexer.SEMI || type == Mvel3Lexer.LBRACE || type == Mvel3Lexer.RBRACE) {
                return false;
            }
            if (DECLARATION_WORDS.contains(type)) {
                return true;
            }
        }
        return false;
    }

    // ---- what the caller asks -------------------------------------------------------------------

    boolean isInsideCommentOrString() {
        return insideCommentOrString;
    }

    /** The tokens of the whole document, for a parser. */
    CommonTokenStream tokenStream() {
        stream.seek(0);
        return stream;
    }

    /**
     * The index, among all tokens of the document, of the token that a completion would replace or
     * come before: the name being typed, or else the first token after the caret.
     */
    int caretTokenIndex() {
        return caretTokenIndex;
    }

    /** Whether the bracket that is the token with the given index is still open at the caret. */
    boolean isOpenAtCaret(int tokenIndex) {
        for (Open opened : open) {
            if (opened.token().getTokenIndex() == tokenIndex) {
                return true;
            }
        }
        return false;
    }

    /**
     * A document that starts as a compilation unit does (a package, an import, a type) is one;
     * anything else is a script.
     */
    DocumentKind documentKind() {
        List<Token> tokens = defaultChannelTokens();
        int i = 0;
        while (i < tokens.size() && MODIFIERS.contains(tokens.get(i).getType())) {
            i++;
        }
        if (i >= tokens.size()) {
            return DocumentKind.SCRIPT;
        }
        int type = tokens.get(i).getType();
        int next = i + 1 < tokens.size() ? tokens.get(i + 1).getType() : Token.EOF;
        boolean unit = switch (type) {
            case Mvel3Lexer.PACKAGE, Mvel3Lexer.IMPORT, Mvel3Lexer.CLASS, Mvel3Lexer.INTERFACE, Mvel3Lexer.ENUM,
                 Mvel3Lexer.AT -> true;
            case Mvel3Lexer.RECORD, Mvel3Lexer.MODULE -> Tokens.isName(next);
            case Mvel3Lexer.OPEN -> next == Mvel3Lexer.MODULE;
            default -> false;
        };
        return unit ? DocumentKind.UNIT : DocumentKind.SCRIPT;
    }

    /** The import whose next name is typed at the caret, or null. */
    ImportPath importPath() {
        int start = before.size() - 1;
        while (start >= 0 && (Tokens.isName(before.get(start).getType()) || before.get(start).getType() == Mvel3Lexer.DOT)) {
            start--;
        }
        boolean isStatic = start > 0 && before.get(start).getType() == Mvel3Lexer.STATIC;
        int keyword = isStatic ? start - 1 : start;
        if (keyword < 0 || before.get(keyword).getType() != Mvel3Lexer.IMPORT) {
            return null;
        }
        StringBuilder path = new StringBuilder();
        before.subList(start + 1, before.size()).forEach(token -> path.append(token.getText()));
        if (path.isEmpty()) {
            return new ImportPath(isStatic, "");
        }
        return path.charAt(path.length() - 1) == '.' ? new ImportPath(isStatic, path.substring(0, path.length() - 1)) : null;
    }

    /** The package that the document declares, or an empty text. */
    String packageName() {
        List<Token> tokens = defaultChannelTokens();
        for (int i = 0; i < tokens.size(); i++) {
            if (tokens.get(i).getType() == Mvel3Lexer.PACKAGE) {
                return nameFrom(tokens, i + 1);
            }
        }
        return "";
    }

    /** The packages in {@code import a.b.*;}. */
    List<String> packagesImportedOnDemand() {
        List<String> packages = new ArrayList<>();
        List<Token> tokens = defaultChannelTokens();
        for (int i = 0; i < tokens.size(); i++) {
            if (tokens.get(i).getType() == Mvel3Lexer.IMPORT) {
                String name = nameFrom(tokens, i + 1);
                int end = i + 1;
                while (end < tokens.size() && (Tokens.isName(tokens.get(end).getType()) || tokens.get(end).getType() == Mvel3Lexer.DOT)) {
                    end++;
                }
                if (name.endsWith(".") && end < tokens.size() && tokens.get(end).getType() == Mvel3Lexer.MUL) {
                    packages.add(name.substring(0, name.length() - 1));
                }
            }
        }
        return packages;
    }

    private static String nameFrom(List<Token> tokens, int start) {
        StringBuilder name = new StringBuilder();
        for (int i = start; i < tokens.size(); i++) {
            Token token = tokens.get(i);
            if (!Tokens.isName(token.getType()) && token.getType() != Mvel3Lexer.DOT) {
                break;
            }
            name.append(token.getText());
        }
        return name.toString();
    }

    /** Whether the next token after the name at the caret, or after the caret, is of this type. */
    boolean isFollowedBy(int type) {
        for (Token token : defaultChannelTokens()) {
            if (token.getTokenIndex() >= caretTokenIndex && token != nameAtCaret) {
                return token.getType() == type;
            }
        }
        return false;
    }

    /** Where the last statement that starts with a keyword ends, behind its semicolon; or -1. */
    int endOfLast(int keyword) {
        int end = -1;
        boolean inside = false;
        for (Token token : defaultChannelTokens()) {
            if (token.getType() == Mvel3Lexer.SEMI && inside) {
                end = text.offsetByCodePoints(0, token.getStopIndex() + 1);
                inside = false;
            } else if (token.getType() == keyword) {
                inside = true;
            } else if (!Tokens.isName(token.getType()) && token.getType() != Mvel3Lexer.DOT
                    && token.getType() != Mvel3Lexer.MUL && token.getType() != Mvel3Lexer.STATIC) {
                inside = false;
            }
        }
        return end;
    }

    /** The fully qualified names that the document imports; static and on-demand imports are left out. */
    List<String> importedTypeNames() {
        List<String> names = new ArrayList<>();
        List<Token> tokens = defaultChannelTokens();
        for (int i = 0; i < tokens.size(); i++) {
            if (tokens.get(i).getType() != Mvel3Lexer.IMPORT) {
                continue;
            }
            StringBuilder name = new StringBuilder();
            boolean single = true;
            int j = i + 1;
            for (; j < tokens.size() && tokens.get(j).getType() != Mvel3Lexer.SEMI; j++) {
                int type = tokens.get(j).getType();
                if (Tokens.isName(type) || type == Mvel3Lexer.DOT) {
                    name.append(tokens.get(j).getText());
                } else {
                    single = false; // 'static', '*', or something that is not an import at all
                    break;
                }
            }
            if (single && j < tokens.size() && name.indexOf(".") > 0) {
                names.add(name.toString());
            }
            i = j;
        }
        return names;
    }

    /** The names of the types that the document declares. */
    List<String> declaredTypeNames() {
        List<String> names = new ArrayList<>();
        List<Token> tokens = defaultChannelTokens();
        for (int i = 0; i + 1 < tokens.size(); i++) {
            boolean declaration = switch (tokens.get(i).getType()) {
                case Mvel3Lexer.CLASS, Mvel3Lexer.INTERFACE, Mvel3Lexer.ENUM -> true;
                // 'record' can be a name as well: record Dose(
                case Mvel3Lexer.RECORD -> i + 2 < tokens.size()
                        && (tokens.get(i + 2).getType() == Mvel3Lexer.LPAREN || tokens.get(i + 2).getType() == Mvel3Lexer.LT);
                default -> false;
            };
            if (declaration && tokens.get(i + 1).getType() == Mvel3Lexer.IDENTIFIER) {
                names.add(tokens.get(i + 1).getText());
            }
        }
        return names;
    }

    private List<Token> defaultChannelTokens() {
        List<Token> tokens = new ArrayList<>();
        for (Token token : stream.getTokens()) {
            if (token.getChannel() == Token.DEFAULT_CHANNEL && token.getType() != Token.EOF) {
                tokens.add(token);
            }
        }
        return tokens;
    }

    /** Whether the document has no tokens at all before the caret and none being typed. */
    boolean isAtStartOfDocument() {
        return before.isEmpty();
    }

    /** The offset where the name being typed starts, or the caret if no name is being typed. */
    int nameStartOffset() {
        return nameAtCaret == null ? caretOffset : offsetOf(nameAtCaret.getStartIndex());
    }

    int caretOffset() {
        return caretOffset;
    }

    /** The type of the last token before the caret and before the name being typed, or {@link Token#EOF}. */
    int previousTokenType() {
        return before.isEmpty() ? Token.EOF : before.get(before.size() - 1).getType();
    }

    Trigger trigger() {
        if (insideCommentOrString || before.isEmpty()) {
            return Trigger.NONE;
        }
        switch (previousTokenType()) {
            case Mvel3Lexer.DOT, Mvel3Lexer.QUESTION_DOT, Mvel3Lexer.EXCL_DOT:
                return Trigger.MEMBER;
            case Mvel3Lexer.PATH_NAV:
                return Trigger.OOPATH_STEP;
            case Mvel3Lexer.DIV:
                return ooPathStart(before.size() - 1) >= 0 ? Trigger.OOPATH_STEP : Trigger.NONE;
            default:
                return Trigger.NONE;
        }
    }

    /**
     * The index in {@link #before} of the {@code ./} that starts the OOPath which the {@code /}
     * at the index continues, or -1 if that {@code /} is a division.
     */
    private int ooPathStart(int slashIndex) {
        for (int i = slashIndex - 1; i >= 0; i--) {
            int type = before.get(i).getType();
            if (type == Mvel3Lexer.PATH_NAV) {
                return i;
            }
            if (type == Mvel3Lexer.RBRACK || type == Mvel3Lexer.RPAREN || type == Mvel3Lexer.RBRACE) {
                i = matchingOpen(i); // a predicate, a group or a quantifier: skip it whole
                if (i < 0) {
                    return -1;
                }
            } else if (!Tokens.isName(type) && type != Mvel3Lexer.DIV && type != Mvel3Lexer.MUL
                    && type != Mvel3Lexer.ADD && type != Mvel3Lexer.QUESTION
                    && type != Mvel3Lexer.LT && type != Mvel3Lexer.GT) {
                return -1;
            }
        }
        return -1;
    }

    /** An OOPath that the caret is in: where its root ends, and the steps typed so far. */
    record OOPath(int rootEndOffset, List<String> steps, boolean stepsAreKnown) {
    }

    /**
     * The OOPath that the caret continues. Call only when {@link #trigger()} is {@link Trigger#OOPATH_STEP}.
     */
    OOPath ooPath() {
        int          last       = before.size() - 1;
        int          start      = before.get(last).getType() == Mvel3Lexer.PATH_NAV ? last : ooPathStart(last);
        List<String> steps      = new ArrayList<>();
        boolean      known      = true;
        boolean      expectName = true;
        for (int i = start + 1; i <= last; i++) {
            Token token = before.get(i);
            int   type  = token.getType();
            if (type == Mvel3Lexer.DIV) {
                expectName = true;
            } else if (type == Mvel3Lexer.LBRACK) {
                i = matchingClose(i, last); // a predicate filters; it does not change the type
            } else if (expectName && Tokens.isName(type)) {
                steps.add(token.getText());
                expectName = false;
            } else if (!expectName && (type == Mvel3Lexer.ADD || type == Mvel3Lexer.QUESTION || type == Mvel3Lexer.MUL)) {
                // quantifier after step name: +, ?, * — cardinality, not type
            } else if (!expectName && type == Mvel3Lexer.LBRACE) {
                i = matchingClose(i, last); // range quantifier {n,m}
            } else if (expectName && type == Mvel3Lexer.LT) {
                // selection step <Type> — narrows type, does not navigate a property
                for (int j = i + 1; j <= last; j++) {
                    if (before.get(j).getType() == Mvel3Lexer.GT) {
                        i = j;
                        break;
                    }
                }
                expectName = false;
            } else if (type == Mvel3Lexer.LPAREN) {
                i     = matchingClose(i, last); // group (alternation) — too complex to resolve
                known = false;
            } else {
                known = false;
            }
        }
        return new OOPath(offsetOf(before.get(start).getStartIndex()), steps, known);
    }

    private int matchingClose(int openIndex, int last) {
        int depth = 0;
        for (int i = openIndex; i <= last; i++) {
            int type = before.get(i).getType();
            if (type == Mvel3Lexer.LPAREN || type == Mvel3Lexer.LBRACK || type == Mvel3Lexer.LBRACE) {
                depth++;
            } else if (type == Mvel3Lexer.RPAREN || type == Mvel3Lexer.RBRACK || type == Mvel3Lexer.RBRACE) {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return last;
    }

    /**
     * The {@code with}, {@code modify} or compact-with block that the caret is directly in, if the
     * caret is where a property of its target can be named: at the start of a statement, or, in the
     * compact form, at the start of an assignment.
     */
    TargetBlock targetBlock() {
        if (insideCommentOrString || open.isEmpty()) {
            return null;
        }
        Open innermost = open.peek();
        int previous = previousTokenType();
        if (innermost.kind() == BraceKind.TARGET_BLOCK
                && (previous == Mvel3Lexer.LBRACE || previous == Mvel3Lexer.SEMI || previous == Mvel3Lexer.RBRACE)) {
            int closingParen = innermost.index() - 1;
            int openingParen = matchingOpen(closingParen);
            Token keyword = before.get(openingParen - 1);
            String target = textBetween(before.get(openingParen).getStopIndex() + 1, before.get(closingParen).getStartIndex());
            return new TargetBlock(target, offsetOf(keyword.getStartIndex()), false);
        }
        if (innermost.kind() == BraceKind.COMPACT_WITH
                && (previous == Mvel3Lexer.LBRACE || previous == Mvel3Lexer.COMMA)) {
            Token target = before.get(innermost.index() - 1);
            return new TargetBlock(target.getText(), offsetOf(target.getStartIndex()), true);
        }
        return null;
    }

    MatchPosition matchPosition() {
        if (insideCommentOrString || open.isEmpty()) {
            return null;
        }
        Open innermost = open.peek();
        if (innermost.kind() == BraceKind.MATCH_PATTERN) {
            int prev = previousTokenType();
            if (prev == Mvel3Lexer.LBRACE || prev == Mvel3Lexer.COMMA) {
                return MatchPosition.FIELD_NAME;
            }
            return MatchPosition.FIELD_VALUE;
        }
        if (innermost.kind() == BraceKind.MATCH_OUTER && previousTokenType() == Mvel3Lexer.RBRACE) {
            return MatchPosition.AFTER_PATTERN;
        }
        return null;
    }

    /**
     * The expression between {@code match(} and {@code )} — the target whose type determines
     * the field names offered. Returns null when not inside a match pattern.
     */
    String matchTargetExpression() {
        for (Open opened : open) {
            if (opened.kind() == BraceKind.MATCH_OUTER) {
                int outerBraceIndex = opened.index();
                int closingParen    = outerBraceIndex - 1;
                int openingParen    = matchingOpen(closingParen);
                if (openingParen < 0) {
                    return null;
                }
                return textBetween(before.get(openingParen).getStopIndex() + 1,
                                   before.get(closingParen).getStartIndex());
            }
        }
        return null;
    }

    /**
     * The offset where the {@code match} keyword of the enclosing match expression starts,
     * for building a scope query. Returns -1 when not inside a match expression.
     */
    int matchStartOffset() {
        for (Open opened : open) {
            if (opened.kind() == BraceKind.MATCH_OUTER) {
                int outerBraceIndex = opened.index();
                int closingParen    = outerBraceIndex - 1;
                int openingParen    = matchingOpen(closingParen);
                if (openingParen < 1) {
                    return -1;
                }
                return offsetOf(before.get(openingParen - 1).getStartIndex());
            }
        }
        return -1;
    }


    /**
     * The text that closes every bracket that is open at the given offset, innermost first.
     * A block gets a {@code ;} before its brace, so the statement that is being typed ends.
     */
    String closersAt(int offset) {
        int limit = text.codePointCount(0, offset);
        StringBuilder closers = new StringBuilder();
        for (Open opened : open) {
            if (opened.token().getStartIndex() >= limit) {
                continue;
            }
            switch (opened.token().getType()) {
                case Mvel3Lexer.LPAREN -> closers.append(')');
                case Mvel3Lexer.LBRACK -> closers.append(']');
                default -> closers.append(opened.kind() == BraceKind.VALUE || opened.kind() == BraceKind.COMPACT_WITH
                        ? "}" : ";}");
            }
        }
        return closers.toString();
    }

    private String textBetween(int startCodePoint, int endCodePoint) {
        return text.substring(offsetOf(startCodePoint), offsetOf(endCodePoint));
    }

    /** ANTLR counts code points; the text is indexed in UTF-16 units. */
    private int offsetOf(int codePointIndex) {
        return text.offsetByCodePoints(0, codePointIndex);
    }
}
