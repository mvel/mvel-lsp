package org.mvel3.completion;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.Token;
import org.eclipse.lsp4j.FoldingRange;
import org.eclipse.lsp4j.FoldingRangeKind;
import org.mvel3.parser.antlr4.Mvel3Lexer;

/**
 * Folding ranges for a document: brace pairs that span multiple lines, multi-line comments,
 * and groups of consecutive import statements.
 */
final class FoldingRanges {

    private FoldingRanges() {
    }

    static List<FoldingRange> of(String text) {
        Positions positions = new Positions(text);
        Mvel3Lexer lexer = new Mvel3Lexer(CharStreams.fromString(text));
        lexer.removeErrorListeners();
        CommonTokenStream stream = new CommonTokenStream(lexer);
        stream.fill();

        List<FoldingRange> ranges = new ArrayList<>();
        Deque<Token> braceStack = new ArrayDeque<>();
        int importStart = -1;
        int importEnd = -1;

        for (Token token : stream.getTokens()) {
            int type = token.getType();
            if (type == Token.EOF) {
                break;
            }

            if (token.getChannel() != Token.DEFAULT_CHANNEL) {
                if (type == Mvel3Lexer.COMMENT || type == Mvel3Lexer.LINE_COMMENT) {
                    addCommentRange(token, positions, ranges);
                }
                continue;
            }

            if (type == Mvel3Lexer.LBRACE) {
                braceStack.push(token);
            } else if (type == Mvel3Lexer.RBRACE && !braceStack.isEmpty()) {
                Token open = braceStack.pop();
                int startLine = positions.positionOf(open.getStartIndex()).getLine();
                int endLine = positions.positionOf(token.getStartIndex()).getLine();
                if (endLine > startLine) {
                    FoldingRange range = new FoldingRange(startLine, endLine);
                    range.setKind(FoldingRangeKind.Region);
                    ranges.add(range);
                }
            }

            if (type == Mvel3Lexer.IMPORT) {
                int line = positions.positionOf(token.getStartIndex()).getLine();
                if (importStart < 0) {
                    importStart = line;
                }
                importEnd = line;
            } else if (importStart >= 0 && type != Mvel3Lexer.SEMI
                    && type != Mvel3Lexer.STATIC && type != Mvel3Lexer.IDENTIFIER
                    && type != Mvel3Lexer.DOT && type != Mvel3Lexer.MUL) {
                if (importEnd > importStart) {
                    FoldingRange range = new FoldingRange(importStart, importEnd);
                    range.setKind(FoldingRangeKind.Imports);
                    ranges.add(range);
                }
                importStart = -1;
            }
        }

        if (importEnd > importStart && importStart >= 0) {
            FoldingRange range = new FoldingRange(importStart, importEnd);
            range.setKind(FoldingRangeKind.Imports);
            ranges.add(range);
        }

        return ranges;
    }

    private static void addCommentRange(Token token, Positions positions, List<FoldingRange> ranges) {
        int startLine = positions.positionOf(token.getStartIndex()).getLine();
        int endLine = positions.positionOf(token.getStopIndex()).getLine();
        if (endLine > startLine) {
            FoldingRange range = new FoldingRange(startLine, endLine);
            range.setKind(FoldingRangeKind.Comment);
            ranges.add(range);
        }
    }
}
