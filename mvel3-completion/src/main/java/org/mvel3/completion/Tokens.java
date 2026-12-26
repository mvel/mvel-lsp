package org.mvel3.completion;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.Vocabulary;
import org.mvel3.parser.antlr4.Mvel3Lexer;

/**
 * Classifies the tokens of the MVEL3 lexer for code completion.
 * <p>
 * The sets are derived from the lexer's vocabulary rather than listed by hand, so a token
 * added to the grammar is classified without a change here: a token whose literal is a
 * word ({@code modify}, {@code step}, {@code non-sealed}) is a keyword that can be offered,
 * {@code true}, {@code false} and {@code null} are offered where a literal can stand, and
 * every other token (operators such as {@code ?.} or {@code **}, punctuation, literals,
 * identifiers, comments) is ignored.
 */
public final class Tokens {

    /** Tokens that are never offered as a completion. */
    public static final Set<Integer> IGNORED = computeIgnored();

    /** Tokens that the grammar's {@code identifier} rule accepts: a name, or a word that can be used as one. */
    private static final Set<Integer> NAMES = Set.of(
            Mvel3Lexer.IDENTIFIER, Mvel3Lexer.MODULE, Mvel3Lexer.OPEN, Mvel3Lexer.REQUIRES, Mvel3Lexer.EXPORTS,
            Mvel3Lexer.OPENS, Mvel3Lexer.TO, Mvel3Lexer.USES, Mvel3Lexer.PROVIDES, Mvel3Lexer.WHEN, Mvel3Lexer.WITH,
            Mvel3Lexer.TRANSITIVE, Mvel3Lexer.YIELD, Mvel3Lexer.SEALED, Mvel3Lexer.PERMITS, Mvel3Lexer.RECORD,
            Mvel3Lexer.VAR, Mvel3Lexer.CONTAINS, Mvel3Lexer.MATCHES, Mvel3Lexer.SOUNDSLIKE, Mvel3Lexer.STRSIM,
            Mvel3Lexer.FOREACH, Mvel3Lexer.IN, Mvel3Lexer.STEP);

    private Tokens() {
    }

    /** Whether the token type is a keyword: its literal consists of letters, possibly hyphenated. */
    public static boolean isKeyword(int tokenType) {
        return keywordText(tokenType) != null;
    }

    /** The text of a keyword token, or null if the token type is not a keyword. */
    public static String keywordText(int tokenType) {
        String literal = Mvel3Lexer.VOCABULARY.getLiteralName(tokenType);
        if (literal == null || literal.length() < 3) {
            return null;
        }
        String text = literal.substring(1, literal.length() - 1);
        return text.matches("[a-z]+(-[a-z]+)*") ? text : null;
    }

    /**
     * The words that can be typed for a token type: the keyword itself, or the literals that
     * the lexer reads as one token ({@code true} and {@code false}, {@code null}). Empty for
     * every other token.
     */
    public static List<String> wordsOf(int tokenType) {
        if (tokenType == Mvel3Lexer.BOOL_LITERAL) {
            return List.of("true", "false");
        }
        if (tokenType == Mvel3Lexer.NULL_LITERAL) {
            return List.of("null");
        }
        String keyword = keywordText(tokenType);
        return keyword == null ? List.of() : List.of(keyword);
    }

    /** Whether the token can be a name: an identifier, or a word that the grammar also accepts as one. */
    public static boolean isName(int tokenType) {
        return NAMES.contains(tokenType);
    }

    /** Whether the token is a word that a user types letter by letter: a name, a keyword or a literal word. */
    public static boolean isWord(int tokenType) {
        return tokenType == Mvel3Lexer.IDENTIFIER || !wordsOf(tokenType).isEmpty();
    }

    private static Set<Integer> computeIgnored() {
        Set<Integer> ignored = new HashSet<>();
        ignored.add(Token.EPSILON);
        ignored.add(Token.EOF);
        ignored.add(Token.INVALID_TYPE);

        Vocabulary vocabulary = Mvel3Lexer.VOCABULARY;
        for (int tokenType = 1; tokenType <= vocabulary.getMaxTokenType(); tokenType++) {
            if (wordsOf(tokenType).isEmpty()) {
                ignored.add(tokenType);
            }
        }
        return Set.copyOf(ignored);
    }
}
