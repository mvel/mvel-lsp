package org.mvel3.completion;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonToken;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.DefaultErrorStrategy;
import org.antlr.v4.runtime.FailedPredicateException;
import org.antlr.v4.runtime.InputMismatchException;
import org.antlr.v4.runtime.LexerNoViableAltException;
import org.antlr.v4.runtime.ListTokenSource;
import org.antlr.v4.runtime.NoViableAltException;
import org.antlr.v4.runtime.Parser;
import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.RecognitionException;
import org.antlr.v4.runtime.Recognizer;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.TokenStream;
import org.antlr.v4.runtime.misc.IntervalSet;
import org.antlr.v4.runtime.tree.ParseTree;
import org.eclipse.lsp4j.Diagnostic;
import org.eclipse.lsp4j.DiagnosticSeverity;
import org.eclipse.lsp4j.Range;
import org.mvel3.completion.CaretContext.DocumentKind;
import org.mvel3.parser.antlr4.Mvel3Lexer;
import org.mvel3.parser.antlr4.Mvel3Parser;

/**
 * The syntax errors of an MVEL3 document, as the editor shows them.
 * <p>
 * MVEL's own lexer and parser find them, so what is accepted here is what MVEL accepts. The
 * messages are written for someone who is typing: ANTLR would list every token that the
 * grammar allows. One error is reported for a line, because what follows the first one is
 * mostly the parser finding its way back.
 */
public final class SyntaxErrors {

    static final String SOURCE = "mvel";
    /** The code of the errors that a {@code ;} after their range mends. */
    static final String MISSING_SEMICOLON = "missing-semicolon";

    private static final int MAX_ERRORS = 100;
    /** More alternatives than this say nothing to a reader. */
    private static final int MAX_EXPECTED = 3;

    /** The named operators that MVEL defines; any other name can be an operator that an application adds. */
    private static final Set<Integer> DEFINED_OPERATORS = Set.of(
            Mvel3Lexer.IN, Mvel3Lexer.CONTAINS, Mvel3Lexer.MATCHES, Mvel3Lexer.SOUNDSLIKE, Mvel3Lexer.STRSIM);

    private final String text;
    private final Positions positions;
    private final List<Diagnostic> errors = new ArrayList<>();
    private final Set<Integer> linesWithError = new HashSet<>();
    /** Code points that the lexer could not make a token of. */
    private final BitSet unreadable = new BitSet();

    private SyntaxErrors(String text) {
        this.text = text;
        this.positions = new Positions(text);
    }

    /** The errors in the order of the document; empty if it parses, or if it has nothing in it yet. */
    public static List<Diagnostic> of(String text) {
        SyntaxErrors syntaxErrors = new SyntaxErrors(text);
        syntaxErrors.find();
        return syntaxErrors.errors;
    }

    private void find() {
        Mvel3Lexer lexer = new Mvel3Lexer(CharStreams.fromString(text));
        lexer.removeErrorListeners();
        lexer.addErrorListener(new BaseErrorListener() {
            @Override
            public void syntaxError(Recognizer<?, ?> recognizer, Object offendingSymbol, int line, int column,
                                    String message, RecognitionException e) {
                unreadable(e instanceof LexerNoViableAltException noToken ? noToken.getStartIndex() : lexer._tokenStartCharIndex,
                        lexer.getInputStream().index());
            }
        });
        CommonTokenStream tokens = new CommonTokenStream(lexer);
        tokens.fill();
        if (tokens.LA(1) == Token.EOF) {
            return; // nothing but blanks and comments: not a program yet, and not a mistake
        }

        Mvel3Parser parser = new Mvel3Parser(tokens);
        parser.removeErrorListeners();
        parser.setErrorHandler(new Reporter());
        ParseTree tree = new CaretContext(text, 0).documentKind() == DocumentKind.UNIT
                ? parser.compilationunit() : parser.mvelStart();
        findJoinedLines(tree, tokens);
        errors.sort((a, b) -> Integer.compare(a.getRange().getStart().getLine(), b.getRange().getStart().getLine()));
    }

    static boolean isError(Diagnostic diagnostic) {
        return diagnostic.getSeverity() == DiagnosticSeverity.Error;
    }

    /** Whether a tree that has no error reads two lines as one, because a {@code ;} is missing. */
    static boolean hasJoinedLines(String text, ParseTree tree, CommonTokenStream tokens) {
        SyntaxErrors syntaxErrors = new SyntaxErrors(text);
        syntaxErrors.findJoinedLines(tree, tokens);
        return !syntaxErrors.errors.isEmpty();
    }

    /** Whether a {@code ;} after the range of the diagnostic is all that is missing. */
    static boolean isMissingSemicolon(Diagnostic diagnostic) {
        return diagnostic.getCode() != null && MISSING_SEMICOLON.equals(diagnostic.getCode().getLeft());
    }

    // ---- from the lexer -------------------------------------------------------------------------

    private void unreadable(int startCodePoint, int endCodePoint) {
        int start = positions.offsetOfCodePoint(startCodePoint);
        int end = Math.max(positions.offsetOfCodePoint(endCodePoint), start + 1);
        unreadable.set(startCodePoint, Math.max(endCodePoint, startCodePoint + 1));
        char first = start < text.length() ? text.charAt(start) : ' ';
        if (first == '"' || first == '\'') {
            int lineEnd = text.indexOf('\n', start);
            end = lineEnd < 0 ? end : Math.min(end, lineEnd);
            add(first == '"' ? "The string is not closed" : "The character literal is not closed", positions.range(start, end));
        } else {
            String character = Character.toString(text.codePointAt(start));
            add("Unexpected character '" + character + "'", positions.range(start, start + character.length()));
        }
    }

    // ---- from the parser ------------------------------------------------------------------------

    /** Recovers as ANTLR does, and reports in words. */
    private final class Reporter extends DefaultErrorStrategy {

        @Override
        protected void reportNoViableAlternative(Parser recognizer, NoViableAltException e) {
            unexpected(recognizer, e.getOffendingToken(), new IntervalSet());
        }

        @Override
        protected void reportInputMismatch(Parser recognizer, InputMismatchException e) {
            unexpected(recognizer, e.getOffendingToken(), e.getExpectedTokens());
        }

        @Override
        protected void reportFailedPredicate(Parser recognizer, FailedPredicateException e) {
            unexpected(recognizer, e.getOffendingToken(), new IntervalSet());
        }

        @Override
        protected void reportUnwantedToken(Parser recognizer) {
            if (!inErrorRecoveryMode(recognizer)) {
                beginErrorCondition(recognizer);
                unexpected(recognizer, recognizer.getCurrentToken(), getExpectedTokens(recognizer));
            }
        }

        @Override
        protected void reportMissingToken(Parser recognizer) {
            if (!inErrorRecoveryMode(recognizer)) {
                beginErrorCondition(recognizer);
                Token previous = recognizer.getInputStream().LT(-1);
                List<String> expected = describe(getExpectedTokens(recognizer));
                if (previous == null || expected.isEmpty()) {
                    unexpected(recognizer, recognizer.getCurrentToken(), new IntervalSet());
                } else {
                    missing(recognizer, oneOf(expected), previous, recognizer.getCurrentToken());
                }
            }
        }
    }

    private void missing(Parser recognizer, String what, Token previous, Token next) {
        if (!followsUnreadable(previous, next) && !isFalseAlarmInParameters(recognizer)) {
            if (what.equals("';'")) {
                missingSemicolon(previous);
            } else {
                add("Missing " + what, lastCharacterOf(previous));
            }
        }
    }

    private void unexpected(Parser recognizer, Token token, IntervalSet expectedTokens) {
        Token previous = recognizer.getInputStream().get(Math.max(0, token.getTokenIndex())) == token
                ? previousOf(recognizer.getInputStream(), token) : null;
        if (followsUnreadable(previous, token)) {
            return; // the lexer's error has said it already
        }
        if (isFalseAlarmInParameters(recognizer)) {
            return;
        }
        int start = positions.offsetOfCodePoint(token.getStartIndex());
        if (text.startsWith("/*", start)) {
            // without its end it is no comment for the lexer, but a division and a multiplication
            unreadable.set(token.getStartIndex(), text.length());
            add("The comment is not closed", positions.range(start, start + 2));
            return;
        }
        // a statement that goes on in the next line most often lacks its end
        if (previous != null && expectedTokens.contains(Mvel3Parser.SEMI) && !expectedTokens.contains(Mvel3Parser.RBRACE)
                && (previous.getLine() < token.getLine() || token.getType() == Mvel3Parser.RBRACE)) {
            missingSemicolon(previous);
            return;
        }
        List<String> expected = describe(expectedTokens);
        String hint = expected.isEmpty() ? "" : ", expected " + oneOf(expected);
        if (token.getType() == Token.EOF) {
            add("Unexpected end of the document" + hint,
                    previous == null ? positions.range(0, text.length()) : lastCharacterOf(previous));
        } else {
            add("Unexpected '" + shortened(token.getText()) + "'" + hint, rangeOf(token));
        }
    }

    /** The token before the given one that the parser sees: not a blank and not a comment. */
    private static Token previousOf(TokenStream tokens, Token token) {
        for (int i = token.getTokenIndex() - 1; i >= 0; i--) {
            Token candidate = tokens.get(i);
            if (candidate.getChannel() == Token.DEFAULT_CHANNEL) {
                return candidate;
            }
        }
        return null;
    }

    private boolean followsUnreadable(Token previous, Token token) {
        int from = previous == null ? 0 : previous.getStopIndex() + 1;
        int next = unreadable.nextSetBit(from);
        return next >= 0 && next < token.getStartIndex();
    }

    /** The expected tokens as a reader knows them, or nothing if there are too many to be of help. */
    private static List<String> describe(IntervalSet expected) {
        List<String> words = new ArrayList<>();
        boolean name = expected.contains(Mvel3Lexer.IDENTIFIER);
        if (name) {
            words.add("a name");
        }
        for (int type : expected.toList()) {
            if (name && Tokens.isName(type)) {
                continue;
            }
            String literal = Mvel3Lexer.VOCABULARY.getLiteralName(type);
            if (literal == null) {
                return List.of(); // a literal or the end of the document: the list is one of values or statements
            }
            words.add(literal);
        }
        if (words.size() > 1) {
            words.remove("'@'"); // an annotation can stand before most things, and is hardly what is missing
        }
        return words.size() > MAX_EXPECTED ? List.of() : words;
    }

    /** {@code a}, {@code a or b}, {@code a, b or c}. */
    private static String oneOf(List<String> words) {
        int last = words.size() - 1;
        return last == 0 ? words.get(0) : String.join(", ", words.subList(0, last)) + " or " + words.get(last);
    }

    /**
     * Whether an error in the parameters of a method is not one. The grammar can read a list of
     * parameters in more than one way, so the parser looks past it for a difference, and when it
     * meets an error in the body it takes a wrong way and complains about the parameters. Read on
     * their own they show whether they are correct.
     */
    private static boolean isFalseAlarmInParameters(Parser recognizer) {
        ParserRuleContext context = recognizer.getContext();
        while (context != null && !(context instanceof Mvel3Parser.FormalParametersContext)) {
            context = context.getParent();
        }
        if (context == null) {
            return false;
        }
        List<Token> parameters = new ArrayList<>();
        int depth = 0;
        for (int i = context.getStart().getTokenIndex(); i < recognizer.getInputStream().size(); i++) {
            Token token = recognizer.getInputStream().get(i);
            if (token.getChannel() != Token.DEFAULT_CHANNEL) {
                continue;
            }
            parameters.add(new CommonToken(token));
            depth += token.getType() == Mvel3Parser.LPAREN ? 1 : token.getType() == Mvel3Parser.RPAREN ? -1 : 0;
            if (depth == 0) {
                break;
            }
        }
        if (depth != 0) {
            return false;
        }
        Mvel3Parser parser = new Mvel3Parser(new CommonTokenStream(new ListTokenSource(parameters)));
        parser.removeErrorListeners();
        parser.formalParameters();
        return parser.getNumberOfSyntaxErrors() == 0;
    }

    // ---- from the parse tree --------------------------------------------------------------------

    /**
     * MVEL lets a name be an operator ({@code a near b}) and a unit ({@code 10 km}), so a line
     * without its {@code ;} can go on in the next one and still parse:
     * <pre>
     *     var age = 41
     *     var name = "Ann";
     * </pre>
     * is {@code 41 var name}. That is never meant for {@code var}, and hardly for a name that
     * starts a line; the operators that MVEL defines are left alone there.
     */
    private void findJoinedLines(ParseTree tree, CommonTokenStream tokens) {
        Deque<ParseTree> nodes = new ArrayDeque<>(); // not recursive: a long sum is a deep tree
        nodes.push(tree);
        while (!nodes.isEmpty()) {
            ParseTree node = nodes.pop();
            if (node instanceof Mvel3Parser.InfixOperatorExpressionContext infix && infix.infixIdentifier() != null) {
                checkJoined(infix.infixIdentifier().getStart(), "an operator", tokens);
            } else if (node instanceof Mvel3Parser.BareSuffixExpressionContext suffix && suffix.identifier() != null) {
                checkJoined(suffix.identifier().getStart(), "a unit", tokens);
            }
            for (int i = 0; i < node.getChildCount(); i++) {
                nodes.push(node.getChild(i));
            }
        }
    }

    private void checkJoined(Token name, String readAs, CommonTokenStream tokens) {
        Token previous = name == null ? null : previousOf(tokens, name);
        if (previous == null || previous.getLine() == name.getLine() || DEFINED_OPERATORS.contains(name.getType())) {
            return;
        }
        if (name.getType() == Mvel3Lexer.VAR) {
            missingSemicolon(previous);
        } else {
            add("Is a ';' missing? '" + name.getText() + "' in the next line is read as " + readAs,
                    lastCharacterOf(previous), DiagnosticSeverity.Warning, MISSING_SEMICOLON);
        }
    }

    private static String shortened(String tokenText) {
        String line = tokenText.lines().findFirst().orElse("");
        return line.length() > 30 ? line.substring(0, 27) + "..." : line;
    }

    // ---- ranges ---------------------------------------------------------------------------------

    private Range rangeOf(Token token) {
        return positions.range(positions.offsetOfCodePoint(token.getStartIndex()),
                positions.offsetOfCodePoint(token.getStopIndex() + 1));
    }

    /** What is missing after a token is marked at its last character: an empty range is hard to see. */
    private Range lastCharacterOf(Token token) {
        return positions.range(positions.offsetOfCodePoint(token.getStopIndex()),
                positions.offsetOfCodePoint(token.getStopIndex() + 1));
    }

    private void add(String message, Range range) {
        add(message, range, DiagnosticSeverity.Error, null);
    }

    private void missingSemicolon(Token previous) {
        add("Missing ';'", lastCharacterOf(previous), DiagnosticSeverity.Error, MISSING_SEMICOLON);
    }

    private void add(String message, Range range, DiagnosticSeverity severity, String code) {
        if (errors.size() < MAX_ERRORS && linesWithError.add(range.getStart().getLine())) {
            errors.add(new Diagnostic(range, message, severity, SOURCE, code));
        }
    }
}
