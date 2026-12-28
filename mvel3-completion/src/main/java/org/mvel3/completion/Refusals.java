package org.mvel3.completion;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.expr.AssignExpr;
import com.github.javaparser.ast.expr.BinaryExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.LambdaExpr;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.SwitchExpr;
import com.github.javaparser.ast.stmt.Statement;
import com.github.javaparser.resolution.types.ResolvedType;
import org.mvel3.MVELCompilationException;

/**
 * Finds what MVEL's rewriter refuses: an operator for types that it is not for. The rewriter says why,
 * and where the operation starts. There can be several with the same start, as in {@code 2 * 3 * patient}.
 */
final class Refusals {

    private static final Pattern OPERANDS = Pattern.compile("Bad operand types for (\\S+): (.+) and (.+)");
    private static final Pattern INCOMPARABLE = Pattern.compile("(Incomparable types): (.+) and (.+)");
    /** What MVEL calls every type that it knows from its source, also those of the project. */
    private static final String FROM_ITS_SOURCE = "a type of the script";

    /** What is refused, and what there is to say about it. */
    record Refusal(Expression expression, String message) {
    }

    private Refusals() {
    }

    /** What is refused in a node that was not rewritten; empty if it is not found. */
    static Optional<Refusal> find(Node written, MVELCompilationException refused) {
        String problem = refused.getJavacErrors();
        if (problem == null) {
            return Optional.empty();
        }
        Matcher operands = OPERANDS.matcher(problem);
        Matcher incomparable = INCOMPARABLE.matcher(problem);
        Matcher types = operands.matches() ? operands : incomparable.matches() ? incomparable : null;
        List<Expression> candidates = new ArrayList<>();
        written.walk(Node.TreeTraversal.POSTORDER, node -> {
            if (node instanceof Expression expression && startsAt(node, refused)
                    && (types == null || operandsOf(expression, types == operands ? types.group(1) : null) != null)) {
                candidates.add(expression);
            }
        });
        if (candidates.isEmpty()) {
            return Optional.empty();
        }
        if (types == null) {
            return Optional.of(new Refusal(candidates.get(candidates.size() - 1), problem));
        }
        // MVEL looks at the inner ones first
        Expression expression = candidates.stream().filter(candidate -> {
            List<Expression> two = operandsOf(candidate, null);
            return isCalled(types.group(2), two.get(0)) && isCalled(types.group(3), two.get(1));
        }).findFirst().orElse(candidates.get(0));
        List<Expression> two = operandsOf(expression, null);
        String left = nameFor(types.group(2), two.get(0));
        String right = nameFor(types.group(3), two.get(1));
        return Optional.of(new Refusal(expression, types == operands
                ? "'" + types.group(1) + "' cannot be applied to " + left + " and " + right
                : types.group(1) + ": " + left + " and " + right));
    }

    /**
     * The innermost statement that can be left out without a change to the meaning of what is around
     * it, or null. A lambda or a {@code switch} without one of its values would have another type.
     */
    static Statement statementToLeaveOut(Expression refused) {
        Statement found = null;
        for (Node node = refused; node != null; node = node.getParentNode().orElse(null)) {
            if (node instanceof LambdaExpr || node instanceof SwitchExpr) {
                found = null;
            } else if (found == null && node instanceof Statement statement && node.getParentNode().orElse(null) instanceof Statement) {
                found = statement;
            }
        }
        return found;
    }

    private static boolean startsAt(Node node, MVELCompilationException refused) {
        return node.getRange().filter(range -> range.begin.line == refused.getLine() && range.begin.column == refused.getColumn()).isPresent();
    }

    /**
     * Both sides of an operation, or null if it is none.
     *
     * @param operator the one that is looked for, or null for any
     */
    private static List<Expression> operandsOf(Expression expression, String operator) {
        if (expression instanceof BinaryExpr binary) {
            return operator == null || operator.equals(binary.getOperator().asString()) ? List.of(binary.getLeft(), binary.getRight()) : null;
        }
        if (expression instanceof AssignExpr assignment) {
            return assignment.getOperator() != AssignExpr.Operator.ASSIGN
                    && (operator == null || assignment.getOperator().asString().equals(operator + "="))
                    ? List.of(assignment.getTarget(), assignment.getValue()) : null;
        }
        if (expression instanceof MethodCallExpr power && power.getArguments().size() == 2) { // a ** b
            return operator == null || operator.equals("**") ? List.copyOf(power.getArguments()) : null;
        }
        return null;
    }

    private static boolean isCalled(String name, Expression operand) {
        return name.equals(FROM_ITS_SOURCE) || name.equals(typeNameOf(operand));
    }

    private static String nameFor(String name, Expression operand) {
        String known = name.equals(FROM_ITS_SOURCE) ? typeNameOf(operand) : null;
        return known == null ? name : known;
    }

    /** The name of the type without its package and its type arguments, or null if it is not known. */
    private static String typeNameOf(Expression operand) {
        try {
            ResolvedType type = operand.calculateResolvedType();
            return JavaMessages.shortened(type.describe()).replaceAll("<.*>", "");
        } catch (RuntimeException | StackOverflowError e) {
            return null;
        }
    }
}
