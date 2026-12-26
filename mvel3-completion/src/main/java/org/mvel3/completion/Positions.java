package org.mvel3.completion;

import java.util.ArrayList;
import java.util.List;

import org.eclipse.lsp4j.Position;
import org.eclipse.lsp4j.Range;

/**
 * Translates between the three ways to name a place in a document: a line and a character, as
 * the LSP does, an index into the Java string, and a count of code points, as ANTLR does.
 */
final class Positions {

    private final String text;
    private final List<Integer> lineStarts = new ArrayList<>();
    private final boolean codePointsAreChars;

    Positions(String text) {
        this.text = text;
        lineStarts.add(0);
        for (int i = text.indexOf('\n'); i >= 0; i = text.indexOf('\n', i + 1)) {
            lineStarts.add(i + 1);
        }
        codePointsAreChars = text.codePointCount(0, text.length()) == text.length();
    }

    String text() {
        return text;
    }

    int lineCount() {
        return lineStarts.size();
    }

    /** The index in the text of an LSP position; a position beyond a line is the end of that line. */
    int offsetOf(Position position) {
        if (position == null || position.getLine() >= lineStarts.size()) {
            return text.length();
        }
        int line = Math.max(0, position.getLine());
        int lineEnd = line + 1 < lineStarts.size() ? lineStarts.get(line + 1) - 1 : text.length();
        return Math.min(lineStarts.get(line) + Math.max(0, position.getCharacter()), lineEnd);
    }

    Position positionOf(int offset) {
        int low = 0;
        int high = lineStarts.size() - 1;
        while (low < high) {
            int middle = (low + high + 1) / 2;
            if (lineStarts.get(middle) <= offset) {
                low = middle;
            } else {
                high = middle - 1;
            }
        }
        return new Position(low, offset - lineStarts.get(low));
    }

    Range range(int startOffset, int endOffset) {
        return new Range(positionOf(startOffset), positionOf(endOffset));
    }

    /** The index in the text of what ANTLR counts as the given character. */
    int offsetOfCodePoint(int codePoint) {
        return codePointsAreChars ? codePoint : text.offsetByCodePoints(0, codePoint);
    }

    /** The index in the text of a place as ANTLR names it: a line from 1 and a count of code points from 0. */
    int offsetOfCodePoint(int line, int codePointInLine) {
        int start = lineStarts.get(line - 1);
        int end = line < lineStarts.size() ? lineStarts.get(line) - 1 : text.length();
        if (codePointInLine >= text.codePointCount(start, end)) {
            return end;
        }
        return text.offsetByCodePoints(start, codePointInLine);
    }
}
