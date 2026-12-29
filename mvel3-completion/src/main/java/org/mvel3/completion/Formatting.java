package org.mvel3.completion;

import java.util.List;
import java.util.Set;

import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.Token;
import org.eclipse.lsp4j.Position;
import org.eclipse.lsp4j.Range;
import org.eclipse.lsp4j.TextEdit;
import org.mvel3.parser.antlr4.Mvel3Lexer;

public final class Formatting {

    private static final Set<Integer> KEYWORDS = Set.of(
            Mvel3Lexer.IF, Mvel3Lexer.ELSE, Mvel3Lexer.FOR, Mvel3Lexer.FOREACH,
            Mvel3Lexer.WHILE, Mvel3Lexer.DO, Mvel3Lexer.SWITCH, Mvel3Lexer.CASE,
            Mvel3Lexer.BREAK, Mvel3Lexer.CONTINUE, Mvel3Lexer.RETURN, Mvel3Lexer.THROW,
            Mvel3Lexer.TRY, Mvel3Lexer.CATCH, Mvel3Lexer.FINALLY,
            Mvel3Lexer.NEW, Mvel3Lexer.VAR, Mvel3Lexer.THIS, Mvel3Lexer.SUPER,
            Mvel3Lexer.INSTANCEOF, Mvel3Lexer.ASSERT, Mvel3Lexer.YIELD,
            Mvel3Lexer.IMPORT, Mvel3Lexer.PACKAGE,
            Mvel3Lexer.CLASS, Mvel3Lexer.INTERFACE, Mvel3Lexer.ENUM, Mvel3Lexer.RECORD,
            Mvel3Lexer.EXTENDS, Mvel3Lexer.IMPLEMENTS, Mvel3Lexer.THROWS,
            Mvel3Lexer.PUBLIC, Mvel3Lexer.PRIVATE, Mvel3Lexer.PROTECTED,
            Mvel3Lexer.STATIC, Mvel3Lexer.FINAL, Mvel3Lexer.ABSTRACT,
            Mvel3Lexer.SYNCHRONIZED, Mvel3Lexer.VOLATILE, Mvel3Lexer.TRANSIENT,
            Mvel3Lexer.NATIVE, Mvel3Lexer.STRICTFP,
            Mvel3Lexer.SEALED, Mvel3Lexer.NON_SEALED, Mvel3Lexer.PERMITS,
            Mvel3Lexer.INT, Mvel3Lexer.LONG, Mvel3Lexer.SHORT, Mvel3Lexer.BYTE,
            Mvel3Lexer.CHAR, Mvel3Lexer.FLOAT, Mvel3Lexer.DOUBLE, Mvel3Lexer.BOOLEAN, Mvel3Lexer.VOID,
            Mvel3Lexer.MODIFY, Mvel3Lexer.WITH, Mvel3Lexer.STEP,
            Mvel3Lexer.IN, Mvel3Lexer.CONTAINS, Mvel3Lexer.MATCHES,
            Mvel3Lexer.SOUNDSLIKE, Mvel3Lexer.STRSIM, Mvel3Lexer.DEFAULT);

    private static final Set<Integer> BINARY_OPS = Set.of(
            Mvel3Lexer.ASSIGN, Mvel3Lexer.EQUAL, Mvel3Lexer.NOTEQUAL,
            Mvel3Lexer.LT, Mvel3Lexer.GT, Mvel3Lexer.LE, Mvel3Lexer.GE,
            Mvel3Lexer.ADD, Mvel3Lexer.SUB, Mvel3Lexer.MUL, Mvel3Lexer.DIV, Mvel3Lexer.MOD,
            Mvel3Lexer.AND, Mvel3Lexer.OR,
            Mvel3Lexer.BITAND, Mvel3Lexer.BITOR, Mvel3Lexer.CARET,
            Mvel3Lexer.POWER,
            Mvel3Lexer.ADD_ASSIGN, Mvel3Lexer.SUB_ASSIGN, Mvel3Lexer.MUL_ASSIGN,
            Mvel3Lexer.DIV_ASSIGN, Mvel3Lexer.MOD_ASSIGN,
            Mvel3Lexer.AND_ASSIGN, Mvel3Lexer.OR_ASSIGN, Mvel3Lexer.XOR_ASSIGN,
            Mvel3Lexer.LSHIFT_ASSIGN, Mvel3Lexer.RSHIFT_ASSIGN, Mvel3Lexer.URSHIFT_ASSIGN,
            Mvel3Lexer.ARROW, Mvel3Lexer.QUESTION, Mvel3Lexer.COLON, Mvel3Lexer.ELVIS,
            Mvel3Lexer.RANGE, Mvel3Lexer.RANGE_EXCL, Mvel3Lexer.PLUS_MINUS);

    private Formatting() {
    }

    public static List<TextEdit> format(String text, int tabSize, boolean insertSpaces) {
        String formatted = reformat(text, tabSize, insertSpaces);
        if (formatted.equals(text)) {
            return List.of();
        }
        Positions positions = new Positions(text);
        return List.of(new TextEdit(new Range(new Position(0, 0), positions.positionOf(text.length())), formatted));
    }

    public static List<TextEdit> formatRange(String text, Range range, int tabSize, boolean insertSpaces) {
        return format(text, tabSize, insertSpaces);
    }

    static String reformat(String text, int tabSize, boolean insertSpaces) {
        if (text.isBlank()) {
            return text;
        }
        Mvel3Lexer lexer = new Mvel3Lexer(CharStreams.fromString(text));
        lexer.removeErrorListeners();
        CommonTokenStream tokens = new CommonTokenStream(lexer);
        tokens.fill();

        String ind = insertSpaces ? " ".repeat(tabSize) : "\t";
        StringBuilder out = new StringBuilder();
        int depth = 0;
        int parenDepth = 0;
        Token prev = null;
        Token prevVisible = null;

        for (int i = 0; i < tokens.size(); i++) {
            Token t = tokens.get(i);
            if (t.getType() == Token.EOF) {
                break;
            }
            if (t.getType() == Mvel3Lexer.WS) {
                continue;
            }

            boolean isComment = t.getChannel() != Token.DEFAULT_CHANNEL;

            if (isComment) {
                if (prev == null) {
                    // first non-WS content is a comment — no prefix
                } else if (sameLine(prev, t)) {
                    out.append(' ');
                } else {
                    out.append('\n').append(ind.repeat(depth));
                }
                out.append(t.getText());
                prev = t;
                continue;
            }

            if (t.getType() == Mvel3Lexer.RBRACE) {
                depth = Math.max(0, depth - 1);
            }

            if (prev == null) {
                // first token — no prefix
            } else if (prev.getChannel() != Token.DEFAULT_CHANNEL) {
                if (prev.getType() == Mvel3Lexer.COMMENT && sameLine(prev, t)) {
                    out.append(' ');
                } else {
                    out.append('\n').append(ind.repeat(depth));
                }
            } else if (prevVisible.getType() == Mvel3Lexer.LBRACE) {
                out.append('\n').append(ind.repeat(depth));
            } else if (t.getType() == Mvel3Lexer.RBRACE) {
                out.append('\n').append(ind.repeat(depth));
            } else if (prevVisible.getType() == Mvel3Lexer.SEMI && parenDepth == 0) {
                out.append('\n').append(ind.repeat(depth));
            } else if (prevVisible.getType() == Mvel3Lexer.RBRACE) {
                if (t.getType() == Mvel3Lexer.ELSE || t.getType() == Mvel3Lexer.CATCH
                        || t.getType() == Mvel3Lexer.FINALLY || t.getType() == Mvel3Lexer.WHILE) {
                    out.append(' ');
                } else {
                    out.append('\n').append(ind.repeat(depth));
                }
            } else if (needsSpace(prevVisible, t)) {
                out.append(' ');
            }

            out.append(t.getText());

            if (t.getType() == Mvel3Lexer.LBRACE) {
                depth++;
            }
            if (t.getType() == Mvel3Lexer.LPAREN) {
                parenDepth++;
            }
            if (t.getType() == Mvel3Lexer.RPAREN) {
                parenDepth = Math.max(0, parenDepth - 1);
            }
            prev = t;
            prevVisible = t;
        }

        if (text.endsWith("\n")) {
            out.append('\n');
        }
        return out.toString();
    }

    private static boolean needsSpace(Token left, Token right) {
        int l = left.getType();
        int r = right.getType();

        // no space
        if (r == Mvel3Lexer.SEMI || r == Mvel3Lexer.COMMA) return false;
        if (l == Mvel3Lexer.LPAREN || r == Mvel3Lexer.RPAREN) return false;
        if (l == Mvel3Lexer.LBRACK || r == Mvel3Lexer.RBRACK) return false;
        if (l == Mvel3Lexer.DOT || r == Mvel3Lexer.DOT) return false;
        if (l == Mvel3Lexer.QUESTION_DOT || r == Mvel3Lexer.QUESTION_DOT) return false;
        if (l == Mvel3Lexer.EXCL_DOT || r == Mvel3Lexer.EXCL_DOT) return false;
        if (l == Mvel3Lexer.PATH_NAV || r == Mvel3Lexer.PATH_NAV) return false;
        if (l == Mvel3Lexer.COLONCOLON || r == Mvel3Lexer.COLONCOLON) return false;
        if (l == Mvel3Lexer.AT) return false;
        if (l == Mvel3Lexer.HASH || r == Mvel3Lexer.HASH) return false;
        if (l == Mvel3Lexer.DOLLAR) return false;
        if (r == Mvel3Lexer.ELLIPSIS) return false;
        if (r == Mvel3Lexer.LPAREN && isIdentifierLike(l)) return false;
        if (r == Mvel3Lexer.LBRACK && isIdentifierLike(l)) return false;
        if (l == Mvel3Lexer.BANG || l == Mvel3Lexer.TILDE) return false;
        if ((r == Mvel3Lexer.INC || r == Mvel3Lexer.DEC) && isIdentifierLike(l)) return false;
        if ((l == Mvel3Lexer.INC || l == Mvel3Lexer.DEC) && isIdentifierLike(r)) return false;

        // space
        if (l == Mvel3Lexer.SEMI) return true;
        if (l == Mvel3Lexer.COMMA) return true;
        if (BINARY_OPS.contains(l) || BINARY_OPS.contains(r)) return true;
        if (KEYWORDS.contains(l)) return true;
        if (r == Mvel3Lexer.LBRACE) return true;

        return isWordLike(l) && isWordLike(r);
    }

    private static boolean isIdentifierLike(int type) {
        return type == Mvel3Lexer.IDENTIFIER || type == Mvel3Lexer.THIS || type == Mvel3Lexer.SUPER
                || type == Mvel3Lexer.RPAREN || type == Mvel3Lexer.RBRACK
                || type == Mvel3Lexer.INT || type == Mvel3Lexer.LONG || type == Mvel3Lexer.SHORT
                || type == Mvel3Lexer.BYTE || type == Mvel3Lexer.CHAR || type == Mvel3Lexer.FLOAT
                || type == Mvel3Lexer.DOUBLE || type == Mvel3Lexer.BOOLEAN;
    }

    private static boolean isWordLike(int type) {
        return type == Mvel3Lexer.IDENTIFIER || KEYWORDS.contains(type)
                || type == Mvel3Lexer.BOOL_LITERAL || type == Mvel3Lexer.NULL_LITERAL;
    }

    private static boolean sameLine(Token a, Token b) {
        int endLine = a.getLine();
        for (int i = 0; i < a.getText().length(); i++) {
            if (a.getText().charAt(i) == '\n') {
                endLine++;
            }
        }
        return endLine == b.getLine();
    }
}
