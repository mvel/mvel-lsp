package org.mvel3.completion;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.DataKey;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.expr.MethodReferenceExpr;
import com.github.javaparser.ast.expr.Name;
import com.github.javaparser.ast.expr.SimpleName;
import com.github.javaparser.ast.expr.StringLiteralExpr;
import org.antlr.v4.runtime.CommonToken;
import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.tree.ParseTree;
import org.antlr.v4.runtime.tree.TerminalNode;
import org.mvel3.parser.antlr4.Mvel3Parser;

/**
 * Remembers where each name of a JavaParser tree stands in the text.
 * <p>
 * The tree that MVEL makes from its parse tree has no positions. But it is made from the texts of
 * the tokens, so the position is written into those: {@code patient} at 273 becomes
 * {@code patient$$273$$}. When the tree is done, the names in it get their own text back, and the
 * position is kept with the node. That also reaches the names that MVEL puts into strings, as the
 * steps of an OOPath.
 */
final class SourceNames {

    private static final DataKey<Integer> OFFSET = new DataKey<>() {
    };

    /** Set for the unit that is the document, not a source that was read because of it. */
    private static final DataKey<Boolean> DOCUMENT = new DataKey<>() {
    };

    private static final Pattern MARK = Pattern.compile("\\$\\$(\\d+)\\$\\$");

    private SourceNames() {
    }

    /** Writes the position of every name into its token. */
    static void mark(ParseTree tree, Positions positions) {
        if (!(tree instanceof ParserRuleContext context)) {
            return;
        }
        for (int i = 0; i < context.getChildCount(); i++) {
            ParseTree child = context.getChild(i);
            if (child instanceof TerminalNode terminal) {
                if (isNameRule(context.getRuleIndex()) && terminal.getSymbol() instanceof CommonToken token
                        && token.getStartIndex() >= 0 && Tokens.isName(token.getType()) && !token.getText().endsWith("$$")) {
                    token.setText(token.getText() + "$$" + positions.offsetOfCodePoint(token.getStartIndex()) + "$$");
                }
            } else {
                mark(child, positions);
            }
        }
    }

    private static boolean isNameRule(int rule) {
        return rule == Mvel3Parser.RULE_identifier || rule == Mvel3Parser.RULE_typeIdentifier
                || rule == Mvel3Parser.RULE_infixIdentifier;
    }

    /** Gives the names their own text back. */
    static void restore(CompilationUnit unit) {
        unit.setData(DOCUMENT, true);
        forEachNode(unit, node -> {
            if (node instanceof SimpleName name) {
                name.setIdentifier(restored(name, name.getIdentifier()));
            } else if (node instanceof Name name) {
                name.setIdentifier(restored(name, name.getIdentifier()));
            } else if (node instanceof StringLiteralExpr literal) {
                literal.setValue(restored(literal, literal.getValue()));
            } else if (node instanceof MethodReferenceExpr reference) {
                reference.setIdentifier(restored(reference, reference.getIdentifier()));
            }
        });
    }

    /** All nodes. In {@code import a.b.*} the name is not a child of the import, so a walk alone misses it. */
    static void forEachNode(CompilationUnit unit, Consumer<Node> action) {
        Set<Node> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        Consumer<Node> once = node -> {
            if (seen.add(node)) {
                action.accept(node);
            }
        };
        unit.walk(once);
        unit.getImports().forEach(imported -> imported.getName().walk(once));
    }

    /** Sets the position of a node whose text is one name, and returns the text without marks. */
    private static String restored(Node node, String text) {
        if (text.indexOf('$') < 0) {
            return text;
        }
        Matcher mark = MARK.matcher(text);
        int marks = 0;
        int end = 0;
        int offset = 0;
        while (mark.find()) {
            marks++;
            end = mark.end();
            offset = Integer.parseInt(mark.group(1));
        }
        if (marks == 1 && end == text.length()) {
            node.setData(OFFSET, offset);
        }
        return mark.replaceAll("");
    }

    /** The text of a token as it is written. */
    static String withoutMark(String token) {
        return token.indexOf('$') < 0 ? token : MARK.matcher(token).replaceAll("");
    }

    /** The unit of a node if that is the document that is asked about. */
    static Optional<CompilationUnit> documentOf(Node node) {
        return node.findCompilationUnit().filter(unit -> unit.containsData(DOCUMENT));
    }

    /** Where the name of a node starts in the text, or null if it is not written there. */
    static Integer offsetOf(Node node) {
        return node.containsData(OFFSET) ? node.getData(OFFSET) : null;
    }

    /** The text of a node that has a position. */
    static String textOf(Node node) {
        if (node instanceof SimpleName name) {
            return name.getIdentifier();
        }
        if (node instanceof Name name) {
            return name.getIdentifier();
        }
        if (node instanceof MethodReferenceExpr reference) {
            return reference.getIdentifier();
        }
        return ((StringLiteralExpr) node).getValue();
    }
}
