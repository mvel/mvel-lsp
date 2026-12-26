package org.mvel3.completion;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Function;

import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import org.eclipse.lsp4j.Hover;
import org.eclipse.lsp4j.MarkupContent;
import org.eclipse.lsp4j.MarkupKind;
import org.eclipse.lsp4j.Position;
import org.eclipse.lsp4j.Range;
import org.mvel3.completion.CaretContext.DocumentKind;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Answers questions about what is written in a document, one version of it: what a name stands for.
 * What could be written is the business of {@link Mvel3CompletionHelper}.
 * <p>
 * The document is read once, when the first question is asked. If it does not parse, it is read
 * without its broken statements.
 */
public final class Mvel3Document {

    private static final Logger logger = LoggerFactory.getLogger(Mvel3Document.class);

    private final String text;
    private final Positions positions;
    private final ProjectClasses project;
    private Tree tree;

    /** The tree of the document. */
    private static final class Tree {
        /** The nodes that a name at an offset in the text became; one name can be in several places of the tree. */
        private final TreeMap<Integer, List<Node>> names = new TreeMap<>();
        private Elements elements;
    }

    public Mvel3Document(String text, ProjectClasses project) {
        this.text = text;
        this.positions = new Positions(text);
        this.project = project;
    }

    // ---- questions ------------------------------------------------------------------------------

    /** What the name at a position is, with its documentation. Empty if there is no name, or if it is not known. */
    public Optional<Hover> hover(Position position) {
        return ask(tree -> {
            Integer offset = nameAt(tree, positions.offsetOf(position));
            return offset == null ? Optional.empty() : elementAt(tree, offset).map(element -> {
                StringBuilder markdown = new StringBuilder("```java\n").append(element.signature()).append("\n```");
                if (element.member() != null) {
                    new Documentation(project).markdownOf(element.member()).ifPresent(text -> markdown.append("\n\n").append(text));
                }
                return new Hover(new MarkupContent(MarkupKind.MARKDOWN, markdown.toString()), rangeOf(tree, offset));
            });
        });
    }

    // ---- names ----------------------------------------------------------------------------------

    /** The start of the name that is at an offset or ends there, or null. */
    private static Integer nameAt(Tree tree, int offset) {
        Map.Entry<Integer, List<Node>> name = tree.names.floorEntry(offset);
        return name != null && offset <= name.getKey() + lengthOf(name.getValue()) ? name.getKey() : null;
    }

    private static int lengthOf(List<Node> nodes) {
        return SourceNames.textOf(nodes.get(0)).length();
    }

    private static Optional<Element> elementAt(Tree tree, int offset) {
        return tree.names.get(offset).stream().map(tree.elements::of).flatMap(Optional::stream).findFirst();
    }

    private Range rangeOf(Tree tree, int offset) {
        return positions.range(offset, offset + lengthOf(tree.names.get(offset)));
    }

    // ---- the tree -------------------------------------------------------------------------------

    private <T> Optional<T> ask(Function<Tree, Optional<T>> question) {
        try {
            return SemanticAnalyzer.exclusively(() -> {
                SemanticAnalyzer.registerMvelVisitors();
                return question.apply(tree());
            });
        } catch (RuntimeException | StackOverflowError e) {
            // the document may be broken in any way: a failure must not reach the editor
            logger.warn("A question about the document failed", e);
            return Optional.empty();
        }
    }

    private Tree tree() {
        if (tree == null) {
            tree = read();
        }
        return tree;
    }

    private Tree read() {
        Tree result = new Tree();
        CaretContext end = new CaretContext(text, text.length());
        boolean script = end.documentKind() == DocumentKind.SCRIPT;
        List<Integer> insertions = new ArrayList<>();
        String readable = BrokenStatements.removedFrom(text, insertions).orElse(null);
        if (readable == null) {
            insertions.clear();
            readable = text;
        }

        SemanticAnalyzer analyzer = new SemanticAnalyzer(project.typeSolver(), end.importedTypeNames());
        int headLength = script ? Mvel3CompletionHelper.SCRIPT_HEAD.length() : 0;
        List<String> versions = script
                // an expression that is the whole script has no semicolon
                ? List.of(Mvel3CompletionHelper.asUnit(readable), Mvel3CompletionHelper.asUnit(readable + "\n;"))
                : List.of(readable);
        analyzer.firstTreeOf(versions).ifPresent(unit -> {
            result.elements = new Elements(unit, analyzer, project);
            collectNames(unit, result, headLength, insertions);
        });
        return result;
    }

    private void collectNames(CompilationUnit unit, Tree result, int headLength, List<Integer> insertions) {
        SourceNames.forEachNode(unit, node -> {
            Integer place = SourceNames.offsetOf(node);
            if (place == null || place < headLength) {
                return;
            }
            int inReadable = place - headLength;
            int offset = inReadable - (int) insertions.stream().filter(insertion -> insertion < inReadable).count();
            if (text.startsWith(SourceNames.textOf(node), offset)) {
                result.names.computeIfAbsent(offset, key -> new ArrayList<>()).add(node);
            }
        });
    }
}
