package org.mvel3.completion;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.github.javaparser.TokenRange;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.DataKey;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.expr.ArrayAccessExpr;
import com.github.javaparser.ast.expr.BooleanLiteralExpr;
import com.github.javaparser.ast.expr.CharLiteralExpr;
import com.github.javaparser.ast.expr.DoubleLiteralExpr;
import com.github.javaparser.ast.expr.FieldAccessExpr;
import com.github.javaparser.ast.expr.IntegerLiteralExpr;
import com.github.javaparser.ast.expr.LongLiteralExpr;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.Name;
import com.github.javaparser.ast.expr.NullLiteralExpr;
import com.github.javaparser.ast.expr.ObjectCreationExpr;
import com.github.javaparser.ast.expr.SimpleName;
import com.github.javaparser.ast.expr.StringLiteralExpr;
import com.github.javaparser.ast.expr.TextBlockLiteralExpr;
import com.github.javaparser.ast.expr.ThisExpr;
import com.github.javaparser.ast.stmt.BlockStmt;
import com.github.javaparser.ast.stmt.Statement;
import com.github.javaparser.printer.configuration.DefaultPrinterConfiguration;
import org.mvel3.parser.printer.MVELPrintVisitor;

/**
 * Java that was generated from a document, in which it can be found out where each part comes from.
 * <p>
 * Behind each name, literal and call that is also written in the document stands a comment with a
 * number, and so it does before each statement. The number tells the place in the document.
 */
final class MarkedJava {

    /** A part of the generated text, and the part of the document that it was made from. */
    record Place(int generatedStart, int generatedEnd, int start, int end) {
    }

    /** Number of the statement of a body that a node belongs to, as {@link MvelToJava} counts them. */
    static final DataKey<Integer> STATEMENT = new DataKey<>() {
    };

    private static final Pattern MARK = Pattern.compile("/\\*([@#])(\\d+)\\*/");

    private static final Pattern ACCESSOR = Pattern.compile("(?:get|is|set)(\\w+)");
    private static final Pattern PROPERTY = Pattern.compile("\\s*[?!]?\\.\\s*(\\w+)");

    private record Origin(int start, int end, int statement) {
    }

    /** What is before a statement: the statement of the body that it is in, and its own place. */
    record StatementPlace(int generatedStart, int statement, int start, int end) {
    }

    private final String text;
    /** In the order in which they end in the generated text. */
    private final List<Place> parts = new ArrayList<>();
    private final List<StatementPlace> statements = new ArrayList<>();

    private MarkedJava(String text, List<Origin> origins) {
        this.text = text;
        Matcher mark = MARK.matcher(text);
        while (mark.find()) {
            int number = Integer.parseInt(mark.group(2));
            if (number >= origins.size()) {
                continue; // it is written in a string
            }
            Origin origin = origins.get(number);
            if (mark.group(1).equals("#")) {
                statements.add(new StatementPlace(mark.start(), origin.statement(), origin.start(), origin.end()));
            } else {
                parts.add(new Place(startOfWord(mark.start()), mark.start(), origin.start(), origin.end()));
            }
        }
    }

    private int startOfWord(int end) {
        int start = end;
        while (start > 0 && Character.isJavaIdentifierPart(text.charAt(start - 1))) {
            start--;
        }
        return start;
    }

    static MarkedJava of(CompilationUnit unit, Positions positions) {
        Printer printer = new Printer(positions);
        unit.accept(printer, null);
        return new MarkedJava(printer.toString(), printer.origins);
    }

    String text() {
        return text;
    }

    /** A part of the generated text as it would be without marks. */
    String textOf(int start, int end) {
        return MARK.matcher(text.substring(start, end)).replaceAll("").strip();
    }

    /** Everything in a range of the generated text that is written in the document. */
    List<Place> partsIn(int start, int end) {
        // a mark stands behind its part, so the last one ends where the range ends
        return parts.stream().filter(part -> part.generatedEnd() > start && part.generatedEnd() <= end).toList();
    }

    /** The end of the call whose name ends at the given place. */
    int endOfCall(int endOfName) {
        int depth = 0;
        for (int i = text.indexOf('(', endOfName); i >= 0 && i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '(') {
                depth++;
            } else if (c == ')' && --depth == 0) {
                return i + 1;
            }
        }
        return endOfName;
    }

    /** The innermost statement that is known at a place of the generated text, or null. */
    StatementPlace statementAt(int generated) {
        StatementPlace found = null;
        for (StatementPlace statement : statements) {
            if (statement.generatedStart() > generated) {
                break;
            }
            found = statement;
        }
        return found;
    }

    /** The innermost statement that has a range of the document in it, or null. */
    StatementPlace statementAround(int start, int end) {
        return statements.stream().filter(statement -> statement.start() >= 0 && statement.start() <= start && end <= statement.end())
                .min(Comparator.comparingInt(statement -> statement.end() - statement.start())).orElse(null);
    }

    /** The statements that were made of a statement of the document. */
    List<StatementPlace> statementsNumbered(int number) {
        return statements.stream().filter(statement -> statement.statement() == number && statement.start() >= 0).toList();
    }

    /** Where a node is written in the document, or null. */
    static int[] rangeOf(Node node, Positions positions) {
        int[] range = writtenRangeOf(node, positions);
        return range == null && node instanceof MethodCallExpr call ? rangeOfProperty(call, positions) : range;
    }

    /** From the first to the last of what is written in the document of a node and the ones in it, or null. */
    static int[] rangeOfAllIn(Node outer, Positions positions) {
        int[] range = {Integer.MAX_VALUE, -1};
        outer.walk(node -> {
            int[] part = rangeOf(node, positions);
            if (part != null) {
                range[0] = Math.min(range[0], part[0]);
                range[1] = Math.max(range[1], part[1]);
            }
        });
        return range[1] < 0 ? null : range;
    }

    /** {@code patient.getAge()} was made from {@code patient.age}, or from a call that looks the same. */
    private static int[] rangeOfProperty(MethodCallExpr call, Positions positions) {
        Matcher accessor = ACCESSOR.matcher(call.getNameAsString());
        int[] scope = call.getScope().map(value -> rangeOf(value, positions)).orElse(null);
        if (scope == null || !accessor.matches()) {
            return null;
        }
        Matcher property = PROPERTY.matcher(positions.text()).region(scope[1], positions.text().length());
        boolean same = property.lookingAt() && property.group(1).equalsIgnoreCase(accessor.group(1));
        return same ? new int[] {scope[0], property.end()} : null;
    }

    private static int[] writtenRangeOf(Node node, Positions positions) {
        Integer offset = SourceNames.offsetOf(node);
        if (offset != null) {
            return new int[] {offset, offset + SourceNames.textOf(node).length()};
        }
        TokenRange tokens = node.getTokenRange().orElse(null);
        if (tokens == null || tokens == TokenRange.INVALID || tokens.getBegin().getRange().isEmpty()) {
            return null;
        }
        com.github.javaparser.Range range = tokens.getBegin().getRange().get();
        if (range.begin.line < 1 || range.end.line > positions.lineCount()) {
            return null;
        }
        String first = SourceNames.withoutMark(tokens.getBegin().getText());
        // the end was counted with the mark that SourceNames wrote into the last name
        String last = tokens.getEnd().getText();
        int markLength = last.length() - SourceNames.withoutMark(last).length();
        int start = positions.offsetOfCodePoint(range.begin.line, range.begin.column - 1);
        int end = positions.offsetOfCodePoint(range.end.line, range.end.column - markLength);
        if (!positions.text().startsWith(first, start)) {
            return null; // the rewriter parses some Java of its own, which is not in this text
        }
        return end > start ? new int[] {start, end} : null;
    }

    private static final class Printer extends MVELPrintVisitor {

        private final Positions positions;
        private final List<Origin> origins = new ArrayList<>();

        Printer(Positions positions) {
            super(new DefaultPrinterConfiguration());
            this.positions = positions;
        }

        private void markBehind(Node node) {
            int[] range = MarkedJava.rangeOf(node, positions);
            if (range != null) {
                printer.print("/*@" + origins.size() + "*/");
                origins.add(new Origin(range[0], range[1], -1));
            }
        }

        @Override
        protected void printOrphanCommentsBeforeThisChildNode(Node node) {
            if (node instanceof Statement || node instanceof FieldDeclaration) {
                int[] range = node instanceof FieldDeclaration field ? rangeOfAllIn(field, positions) : MarkedJava.rangeOf(node, positions);
                if (range != null || node.containsData(STATEMENT)) {
                    printer.print("/*#" + origins.size() + "*/");
                    origins.add(new Origin(range == null ? -1 : range[0], range == null ? -1 : range[1], statementOf(node)));
                }
            }
        }

        private static int statementOf(Node node) {
            for (Node outer = node; outer != null; outer = outer.getParentNode().orElse(null)) {
                if (outer.containsData(STATEMENT)) {
                    return outer.getData(STATEMENT);
                }
            }
            return -1;
        }

        @Override
        public void visit(BlockStmt n, Void arg) {
            super.visit(n, arg);
            int[] range = MarkedJava.rangeOf(n, positions);
            if (range != null) {
                // the closing brace, which is where a missing return is reported
                printer.print("/*@" + origins.size() + "*/");
                origins.add(new Origin(range[1] - 1, range[1], -1));
            }
        }

        @Override
        public void visit(ArrayAccessExpr n, Void arg) {
            boolean known;
            try {
                n.getName().calculateResolvedType();
                known = true;
            } catch (RuntimeException e) {
                known = false;
            }
            if (known) {
                super.visit(n, arg);
            } else {
                // the printer of MVEL gives up here; the Java compiler can say what is wrong
                n.getName().accept(this, arg);
                printer.print("[");
                n.getIndex().accept(this, arg);
                printer.print("]");
            }
            markBehind(n);
        }

        @Override
        public void visit(SimpleName n, Void arg) {
            super.visit(n, arg);
            markBehind(n);
        }

        @Override
        public void visit(Name n, Void arg) {
            super.visit(n, arg);
            markBehind(n);
        }

        @Override
        public void visit(FieldAccessExpr n, Void arg) {
            super.visit(n, arg);
            markBehind(n);
        }

        @Override
        public void visit(MethodCallExpr n, Void arg) {
            super.visit(n, arg);
            markBehind(n);
        }

        @Override
        public void visit(ObjectCreationExpr n, Void arg) {
            super.visit(n, arg);
            markBehind(n);
        }

        @Override
        public void visit(ThisExpr n, Void arg) {
            super.visit(n, arg);
            markBehind(n);
        }

        @Override
        public void visit(IntegerLiteralExpr n, Void arg) {
            super.visit(n, arg);
            markBehind(n);
        }

        @Override
        public void visit(LongLiteralExpr n, Void arg) {
            super.visit(n, arg);
            markBehind(n);
        }

        @Override
        public void visit(DoubleLiteralExpr n, Void arg) {
            super.visit(n, arg);
            markBehind(n);
        }

        @Override
        public void visit(StringLiteralExpr n, Void arg) {
            super.visit(n, arg);
            markBehind(n);
        }

        @Override
        public void visit(TextBlockLiteralExpr n, Void arg) {
            super.visit(n, arg);
            markBehind(n);
        }

        @Override
        public void visit(CharLiteralExpr n, Void arg) {
            super.visit(n, arg);
            markBehind(n);
        }

        @Override
        public void visit(BooleanLiteralExpr n, Void arg) {
            super.visit(n, arg);
            markBehind(n);
        }

        @Override
        public void visit(NullLiteralExpr n, Void arg) {
            super.visit(n, arg);
            markBehind(n);
        }
    }
}
