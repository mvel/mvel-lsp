package org.mvel3.completion;

import java.util.ArrayList;
import java.util.List;

import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.Token;
import org.eclipse.lsp4j.SemanticTokensLegend;
import org.mvel3.parser.antlr4.Mvel3Lexer;

/**
 * Semantic tokens for a document: each token gets a type and optional modifiers.
 * The result is delta-encoded as the LSP requires.
 */
public final class SemanticTokens {

    static final List<String> TOKEN_TYPES = List.of(
            "keyword", "type", "variable", "parameter", "property",
            "function", "method", "string", "number", "operator",
            "comment", "modifier", "namespace", "enumMember");

    static final List<String> TOKEN_MODIFIERS = List.of(
            "declaration", "definition", "readonly", "static", "deprecated", "abstract");

    public static final SemanticTokensLegend LEGEND = new SemanticTokensLegend(TOKEN_TYPES, TOKEN_MODIFIERS);

    private static final int T_KEYWORD = 0;
    private static final int T_TYPE = 1;
    private static final int T_STRING = 7;
    private static final int T_NUMBER = 8;
    private static final int T_OPERATOR = 9;
    private static final int T_COMMENT = 10;
    private static final int T_MODIFIER = 11;

    private SemanticTokens() {
    }

    static List<Integer> encode(String text) {
        Mvel3Lexer lexer = new Mvel3Lexer(CharStreams.fromString(text));
        lexer.removeErrorListeners();
        CommonTokenStream stream = new CommonTokenStream(lexer);
        stream.fill();

        Positions positions = new Positions(text);
        List<Integer> data = new ArrayList<>();
        int prevLine = 0;
        int prevChar = 0;

        for (Token token : stream.getTokens()) {
            if (token.getType() == Token.EOF) {
                break;
            }
            int tokenType = classify(token);
            if (tokenType < 0) {
                continue;
            }

            int line = positions.positionOf(token.getStartIndex()).getLine();
            int character = positions.positionOf(token.getStartIndex()).getCharacter();
            int length = token.getStopIndex() - token.getStartIndex() + 1;

            int deltaLine = line - prevLine;
            int deltaChar = deltaLine == 0 ? character - prevChar : character;

            data.add(deltaLine);
            data.add(deltaChar);
            data.add(length);
            data.add(tokenType);
            data.add(0);

            prevLine = line;
            prevChar = character;
        }

        return data;
    }

    private static int classify(Token token) {
        if (token.getChannel() != Token.DEFAULT_CHANNEL) {
            int type = token.getType();
            if (type == Mvel3Lexer.COMMENT || type == Mvel3Lexer.LINE_COMMENT) {
                return T_COMMENT;
            }
            return -1;
        }

        int type = token.getType();
        if (isKeyword(type)) {
            return T_KEYWORD;
        }
        if (isModifier(type)) {
            return T_MODIFIER;
        }
        if (isTypeName(type)) {
            return T_TYPE;
        }
        if (isStringLiteral(type)) {
            return T_STRING;
        }
        if (isNumberLiteral(type)) {
            return T_NUMBER;
        }
        if (isOperator(type)) {
            return T_OPERATOR;
        }
        return -1;
    }

    private static boolean isKeyword(int type) {
        return switch (type) {
            case Mvel3Lexer.ABSTRACT, Mvel3Lexer.ASSERT, Mvel3Lexer.BREAK, Mvel3Lexer.CASE,
                 Mvel3Lexer.CATCH, Mvel3Lexer.CLASS, Mvel3Lexer.CONST, Mvel3Lexer.CONTINUE,
                 Mvel3Lexer.DEFAULT, Mvel3Lexer.DO, Mvel3Lexer.ELSE, Mvel3Lexer.ENUM,
                 Mvel3Lexer.EXTENDS, Mvel3Lexer.FINAL, Mvel3Lexer.FINALLY, Mvel3Lexer.FOR,
                 Mvel3Lexer.FOREACH, Mvel3Lexer.IF, Mvel3Lexer.IMPLEMENTS, Mvel3Lexer.IMPORT,
                 Mvel3Lexer.INSTANCEOF, Mvel3Lexer.INTERFACE, Mvel3Lexer.NATIVE, Mvel3Lexer.NEW,
                 Mvel3Lexer.PACKAGE, Mvel3Lexer.RETURN, Mvel3Lexer.SUPER, Mvel3Lexer.SWITCH,
                 Mvel3Lexer.SYNCHRONIZED, Mvel3Lexer.THIS, Mvel3Lexer.THROW, Mvel3Lexer.THROWS,
                 Mvel3Lexer.TRANSIENT, Mvel3Lexer.TRY, Mvel3Lexer.VOID, Mvel3Lexer.VOLATILE,
                 Mvel3Lexer.WHILE, Mvel3Lexer.VAR, Mvel3Lexer.YIELD, Mvel3Lexer.RECORD,
                 Mvel3Lexer.SEALED, Mvel3Lexer.PERMITS, Mvel3Lexer.WITH, Mvel3Lexer.MODIFY,
                 Mvel3Lexer.IN, Mvel3Lexer.CONTAINS, Mvel3Lexer.MATCHES,
                 Mvel3Lexer.SOUNDSLIKE, Mvel3Lexer.STRSIM, Mvel3Lexer.WHEN -> true;
            default -> false;
        };
    }

    private static boolean isModifier(int type) {
        return switch (type) {
            case Mvel3Lexer.PUBLIC, Mvel3Lexer.PROTECTED, Mvel3Lexer.PRIVATE,
                 Mvel3Lexer.STATIC, Mvel3Lexer.ABSTRACT, Mvel3Lexer.FINAL,
                 Mvel3Lexer.STRICTFP -> true;
            default -> false;
        };
    }

    private static boolean isTypeName(int type) {
        return switch (type) {
            case Mvel3Lexer.BOOLEAN, Mvel3Lexer.BYTE, Mvel3Lexer.CHAR, Mvel3Lexer.DOUBLE,
                 Mvel3Lexer.FLOAT, Mvel3Lexer.INT, Mvel3Lexer.LONG, Mvel3Lexer.SHORT -> true;
            default -> false;
        };
    }

    private static boolean isStringLiteral(int type) {
        return switch (type) {
            case Mvel3Lexer.STRING_LITERAL, Mvel3Lexer.CHAR_LITERAL, Mvel3Lexer.TEXT_BLOCK -> true;
            default -> false;
        };
    }

    private static boolean isNumberLiteral(int type) {
        return switch (type) {
            case Mvel3Lexer.DECIMAL_LITERAL, Mvel3Lexer.HEX_LITERAL, Mvel3Lexer.OCT_LITERAL,
                 Mvel3Lexer.BINARY_LITERAL, Mvel3Lexer.FLOAT_LITERAL, Mvel3Lexer.HEX_FLOAT_LITERAL,
                 Mvel3Lexer.BOOL_LITERAL, Mvel3Lexer.NULL_LITERAL -> true;
            default -> false;
        };
    }

    private static boolean isOperator(int type) {
        return switch (type) {
            case Mvel3Lexer.ADD, Mvel3Lexer.SUB, Mvel3Lexer.MUL, Mvel3Lexer.DIV, Mvel3Lexer.MOD,
                 Mvel3Lexer.ASSIGN, Mvel3Lexer.GT, Mvel3Lexer.LT, Mvel3Lexer.BANG, Mvel3Lexer.TILDE,
                 Mvel3Lexer.EQUAL, Mvel3Lexer.NOTEQUAL, Mvel3Lexer.LE, Mvel3Lexer.GE,
                 Mvel3Lexer.AND, Mvel3Lexer.OR, Mvel3Lexer.INC, Mvel3Lexer.DEC,
                 Mvel3Lexer.BITAND, Mvel3Lexer.BITOR, Mvel3Lexer.CARET,
                 Mvel3Lexer.ADD_ASSIGN, Mvel3Lexer.SUB_ASSIGN, Mvel3Lexer.MUL_ASSIGN,
                 Mvel3Lexer.DIV_ASSIGN, Mvel3Lexer.MOD_ASSIGN,
                 Mvel3Lexer.ARROW, Mvel3Lexer.COLONCOLON -> true;
            default -> false;
        };
    }
}
