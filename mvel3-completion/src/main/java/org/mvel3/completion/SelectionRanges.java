package org.mvel3.completion;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.tree.ParseTree;
import org.antlr.v4.runtime.tree.TerminalNode;
import org.eclipse.lsp4j.Position;
import org.eclipse.lsp4j.SelectionRange;
import org.mvel3.completion.CaretContext.DocumentKind;
import org.mvel3.parser.antlr4.Mvel3Parser;

/**
 * Selection ranges for smart expand/shrink selection. Each position gets a chain of
 * increasingly larger ranges: token, expression, statement, block, method, class, file.
 */
final class SelectionRanges {

    private SelectionRanges() {
    }

    static List<SelectionRange> at(String text, List<Position> positions) {
        CaretContext document = new CaretContext(text, 0);
        CommonTokenStream tokens = document.tokenStream();
        if (tokens.LA(1) == Token.EOF) {
            return positions.stream().map(p -> new SelectionRange()).toList();
        }
        Mvel3Parser parser = new Mvel3Parser(tokens);
        parser.removeErrorListeners();
        ParserRuleContext tree = document.documentKind() == DocumentKind.UNIT
                ? parser.compilationunit() : parser.mvelStart();

        Positions pos = new Positions(text);
        List<SelectionRange> result = new ArrayList<>();
        for (Position position : positions) {
            int offset = pos.offsetOf(position);
            result.add(selectionAt(tree, offset, pos));
        }
        return result;
    }

    private static SelectionRange selectionAt(ParserRuleContext root, int offset, Positions positions) {
        List<ParserRuleContext> ancestors = new ArrayList<>();
        collectAncestors(root, offset, ancestors);

        SelectionRange current = null;
        for (ParserRuleContext node : ancestors) {
            int start = node.getStart().getStartIndex();
            int stop = node.getStop() != null ? node.getStop().getStopIndex() + 1 : start;
            SelectionRange range = new SelectionRange();
            range.setRange(positions.range(start, stop));
            range.setParent(current);
            current = range;
        }

        // reverse: innermost should be the range, outermost the last parent
        if (current == null) {
            return new SelectionRange();
        }
        return reverse(current);
    }

    private static void collectAncestors(ParserRuleContext node, int offset, List<ParserRuleContext> ancestors) {
        if (node.getStart() == null || node.getStop() == null) {
            return;
        }
        int start = node.getStart().getStartIndex();
        int stop = node.getStop().getStopIndex() + 1;
        if (offset < start || offset > stop) {
            return;
        }
        ancestors.add(node);
        for (ParseTree child : node.children) {
            if (child instanceof ParserRuleContext ctx) {
                collectAncestors(ctx, offset, ancestors);
            }
        }
    }

    private static SelectionRange reverse(SelectionRange outermost) {
        List<SelectionRange> flat = new ArrayList<>();
        for (SelectionRange r = outermost; r != null; r = r.getParent()) {
            flat.add(r);
        }
        // flat is [outermost, ..., innermost], we want [innermost → ... → outermost]
        for (int i = 0; i < flat.size(); i++) {
            flat.get(i).setParent(i > 0 ? flat.get(i - 1) : null);
        }
        return flat.get(flat.size() - 1);
    }
}
