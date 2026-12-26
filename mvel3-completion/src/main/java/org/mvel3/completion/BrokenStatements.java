package org.mvel3.completion;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.Token;
import org.eclipse.lsp4j.Diagnostic;
import org.mvel3.parser.antlr4.Mvel3Lexer;

/**
 * Makes a document parse by taking out the statements that do not.
 * <p>
 * While one statement is typed, another one may still be broken. The parser recovers from that,
 * but the tree it makes then is often not one that can be worked with. Without the broken
 * statement the rest of the document is as good as before.
 */
final class BrokenStatements {

    /** Each round takes out one statement; a document with more broken ones is given up. */
    private static final int MAX_ROUNDS = 8;

    private BrokenStatements() {
    }

    /**
     * The text without its broken statements, or nothing if the part that must stay is broken itself.
     *
     * @param needed a word in the text; the statement that it is in is not taken out
     */
    static Optional<String> removedFrom(String text, String needed) {
        return removedFrom(text, needed, new ArrayList<>());
    }

    /**
     * The same for a text in which every statement may be taken out.
     *
     * @param insertions receives the places in the result where a {@code ;} was put in, in their order
     */
    static Optional<String> removedFrom(String text, List<Integer> insertions) {
        return removedFrom(text, null, insertions);
    }

    private static Optional<String> removedFrom(String text, String needed, List<Integer> insertions) {
        String current = text;
        for (int round = 0; round < MAX_ROUNDS; round++) {
            Diagnostic error = SyntaxErrors.of(current).stream()
                    .filter(problem -> SyntaxErrors.isError(problem) || SyntaxErrors.isMissingSemicolon(problem)).findFirst().orElse(null);
            if (error == null) {
                return Optional.of(current);
            }
            String repaired = repaired(current, error, needed, insertions);
            if (repaired == null || repaired.equals(current)) {
                return Optional.empty();
            }
            current = repaired;
        }
        return Optional.empty();
    }

    private static String repaired(String text, Diagnostic error, String needed, List<Integer> insertions) {
        Positions positions = new Positions(text);
        int errorStart = positions.offsetOf(error.getRange().getStart());
        int errorEnd = positions.offsetOf(error.getRange().getEnd());
        if (SyntaxErrors.isMissingSemicolon(error)) {
            insertions.replaceAll(place -> place >= errorEnd ? place + 1 : place);
            insertions.add(errorEnd);
            insertions.sort(null);
            return text.substring(0, errorEnd) + ";" + text.substring(errorEnd);
        }

        int start = 0;
        int end = text.length();
        for (Token token : tokensOf(text)) {
            boolean separator = token.getType() == Mvel3Lexer.SEMI || token.getType() == Mvel3Lexer.LBRACE
                    || token.getType() == Mvel3Lexer.RBRACE;
            if (!separator) {
                continue;
            }
            int tokenStart = positions.offsetOfCodePoint(token.getStartIndex());
            if (tokenStart < errorStart) {
                start = tokenStart + 1;
            } else {
                end = token.getType() == Mvel3Lexer.SEMI ? tokenStart + 1 : tokenStart;
                break;
            }
        }
        if (text.substring(start, end).isBlank()) {
            start = errorStart; // a bracket too many
            end = errorEnd;
        }
        String broken = text.substring(start, end);
        if (needed == null) {
            // a name alone, 'patient', is no statement, but with a ';' it is one that can be asked about
            int statementEnd = start + broken.stripTrailing().length();
            String ended = text.substring(0, statementEnd) + ";" + text.substring(statementEnd);
            Diagnostic next = SyntaxErrors.of(ended).stream().filter(SyntaxErrors::isError).findFirst().orElse(null);
            if (next == null || new Positions(ended).offsetOf(next.getRange().getStart()) > statementEnd + 1) {
                insertions.replaceAll(place -> place >= statementEnd ? place + 1 : place);
                insertions.add(statementEnd);
                insertions.sort(null);
                return ended;
            }
        }
        // blanks in its place, so that every other place stays where it is
        return needed != null && broken.contains(needed) ? null
                : text.substring(0, start) + broken.replaceAll("[^\\n]", " ") + text.substring(end);
    }

    private static List<Token> tokensOf(String text) {
        Mvel3Lexer lexer = new Mvel3Lexer(CharStreams.fromString(text));
        lexer.removeErrorListeners();
        CommonTokenStream tokens = new CommonTokenStream(lexer);
        tokens.fill();
        return tokens.getTokens().stream()
                .filter(token -> token.getChannel() == Token.DEFAULT_CHANNEL && token.getType() != Token.EOF).toList();
    }
}
