package org.mvel3.completion;

import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.FieldAccessExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.SimpleName;
import org.antlr.v4.runtime.Token;
import org.eclipse.lsp4j.Diagnostic;
import org.eclipse.lsp4j.DocumentSymbol;
import org.eclipse.lsp4j.FoldingRange;
import org.eclipse.lsp4j.Hover;
import org.eclipse.lsp4j.InlayHint;
import org.eclipse.lsp4j.Location;
import org.eclipse.lsp4j.MarkupContent;
import org.eclipse.lsp4j.MarkupKind;
import org.eclipse.lsp4j.Position;
import org.eclipse.lsp4j.PrepareRenameResult;
import org.eclipse.lsp4j.Range;
import org.eclipse.lsp4j.SelectionRange;
import org.eclipse.lsp4j.TextEdit;
import org.mvel3.completion.CaretContext.DocumentKind;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Answers questions about what is written in a document, one version of it: what a name
 * stands for, where that is declared and used, and what the document declares.
 * What could be written is the business of {@link Mvel3CompletionHelper}.
 * <p>
 * The document is read once, when the first question is asked. If it does not parse, it is read
 * without its broken statements.
 */
public final class Mvel3Document {

    private static final Logger logger = LoggerFactory.getLogger(Mvel3Document.class);

    private static final Pattern ACCESSOR = Pattern.compile("(?:get|is|set)(\\p{Lu}.*)");

    private final String text;
    private final Positions positions;
    private final ProjectClasses project;
    private Tree tree;

    /** The tree of the document. */
    private static final class Tree {
        /** The nodes that a name at an offset in the text became; one name can be in several places of the tree. */
        private final TreeMap<Integer, List<Node>> names = new TreeMap<>();
        private CompilationUnit unit;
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

    /** What the document declares, for the outline of the editor. */
    public List<DocumentSymbol> symbols() {
        try {
            return Outline.of(text);
        } catch (RuntimeException | StackOverflowError e) {
            logger.warn("No outline of the document", e);
            return List.of();
        }
    }

    public List<FoldingRange> foldingRanges() {
        return FoldingRanges.of(text);
    }

    public List<SelectionRange> selectionRanges(List<Position> positions) {
        return SelectionRanges.at(text, positions);
    }

    public List<InlayHint> inlayHints(Range range) {
        return ask(tree -> {
            if (tree.unit == null) {
                return Optional.of(List.<InlayHint>of());
            }
            return Optional.of(InlayHints.of(tree.unit, positions, project.typeSolver(), range));
        }).orElse(List.of());
    }

    public org.eclipse.lsp4j.SemanticTokens semanticTokensFull() {
        List<Integer> data = SemanticTokens.encode(text);
        return new org.eclipse.lsp4j.SemanticTokens(data);
    }

    public List<TextEdit> format(int tabSize, boolean insertSpaces) {
        return Formatting.format(text, tabSize, insertSpaces);
    }

    public List<TextEdit> formatRange(Range range, int tabSize, boolean insertSpaces) {
        return Formatting.formatRange(text, range, tabSize, insertSpaces);
    }

    /**
     * Where the thing is declared that the name at a position stands for.
     *
     * @param uri the URI of this document
     */
    public Optional<Location> definition(Position position, String uri) {
        return ask(tree -> {
            Integer offset = nameAt(tree, positions.offsetOf(position));
            Element element = offset == null ? null : elementAt(tree, offset).orElse(null);
            if (element == null) {
                return Optional.empty();
            }
            if (element.declaration() != null) {
                return placeOf(tree, element.declaration()).map(place -> new Location(uri, rangeOf(tree, place)));
            }
            if (element.member() == null) {
                return Optional.empty();
            }
            Documentation documentation = new Documentation(project);
            Member member = element.member();
            return documentation.declarationOf(member)
                    // nobody has to write a constructor
                    .or(() -> element.kind() == Element.Kind.CONSTRUCTOR ? documentation.declarationOf(new Member(member.type(), null, null)) : Optional.empty())
                    .flatMap(found -> Sources.locationOf(found, element.name()));
        });
    }

    public Optional<Location> typeDefinition(Position position, String uri) {
        return ask(tree -> {
            Integer offset  = nameAt(tree, positions.offsetOf(position));
            Element element = offset == null ? null : elementAt(tree, offset).orElse(null);
            if (element == null) {
                return Optional.empty();
            }
            if (element.kind() == Element.Kind.TYPE) {
                return definition(position, uri);
            }
            Member member = element.member();
            if (member != null) {
                Member        typeMember    = new Member(member.type(), null, null);
                Documentation documentation = new Documentation(project);
                return documentation.declarationOf(typeMember)
                                    .flatMap(found -> Sources.locationOf(found, member.type()));
            }
            return Optional.empty();
        });
    }


    /**
     * All places in this document where the same thing is named as at a position.
     *
     * @param withDeclaration whether its declaration counts as well
     */
    public List<Range> uses(Position position, boolean withDeclaration) {
        return ask(tree -> {
            Integer offset = nameAt(tree, positions.offsetOf(position));
            Element element = offset == null ? null : elementAt(tree, offset).orElse(null);
            if (element == null) {
                return Optional.empty();
            }
            Set<Node> declarations = declarationsOf(tree, element);
            return Optional.of(usesOf(tree, element, declarations).stream()
                    .filter(use -> withDeclaration || tree.names.get(use).stream().noneMatch(declarations::contains))
                    .map(use -> rangeOf(tree, use)).toList());
        }).orElseGet(List::of);
    }

    // ---- another name ---------------------------------------------------------------------------

    /**
     * What can be done about an error of this document: a title, and the edit that does it.
     *
     * @param error one that {@link SyntaxErrors} or {@link TypeErrors} found
     */
    public Map<String, TextEdit> fixes(Diagnostic error) {
        String code = error.getCode() != null && error.getCode().isLeft() ? error.getCode().getLeft() : "";
        Position end = error.getRange().getEnd();
        if (code.equals(SyntaxErrors.MISSING_SEMICOLON)) {
            return Map.of("Insert ';'", new TextEdit(new Range(end, end), ";"));
        }
        if (!code.equals(TypeErrors.UNKNOWN_TYPE)) {
            return Map.of();
        }
        Positions positions = new Positions(text);
        String name = text.substring(positions.offsetOf(error.getRange().getStart()), positions.offsetOf(end));
        Map<String, TextEdit> fixes = new LinkedHashMap<>();
        new ImportableTypes(project, text, new CaretContext(text, text.length())).importsOf(name)
                .forEach((type, edit) -> fixes.put("Import '" + type + "'", edit));
        return fixes;
    }

    /**
     * Whether what is named at a position can be renamed, which it can if this document declares it.
     *
     * @throws RenameException if not
     */
    public PrepareRenameResult prepareRename(Position position) {
        return askOrFail(tree -> {
            int offset = renamableAt(tree, position);
            return new PrepareRenameResult(rangeOf(tree, offset), SourceNames.textOf(tree.names.get(offset).get(0)));
        });
    }

    /**
     * The edits in this document that give another name to what is named at a position.
     *
     * @throws RenameException if it cannot be renamed, or if something else would be meant afterwards
     */
    public List<TextEdit> rename(Position position, String newName) {
        return askOrFail(tree -> rename(tree, renamableAt(tree, position), newName));
    }

    private int renamableAt(Tree tree, Position position) {
        if (SyntaxErrors.of(text).stream().anyMatch(SyntaxErrors::isError)) {
            throw new RenameException("The document has a syntax error, and a use of the name could be missed. Correct it first");
        }
        Integer offset = nameAt(tree, positions.offsetOf(position));
        if (offset == null) {
            throw new RenameException("There is no name here");
        }
        String name = SourceNames.textOf(tree.names.get(offset).get(0));
        Element element = elementAt(tree, offset)
                .orElseThrow(() -> new RenameException("It is not known what '" + name + "' stands for"));
        if (element.declaration() == null) {
            throw new RenameException("'" + name + "' is not declared in this document");
        }
        return offset;
    }

    private List<TextEdit> rename(Tree tree, int offset, String newName) {
        String oldName = SourceNames.textOf(tree.names.get(offset).get(0));
        if (!Renaming.isName(newName)) {
            throw new RenameException("'" + newName + "' is not a name");
        }
        if (newName.equals(oldName)) {
            return List.of();
        }
        Element element = elementAt(tree, offset).orElseThrow();
        Set<Node> declarations = declarationsOf(tree, element);
        List<Integer> uses = usesOf(tree, element, declarations);
        checkEveryUseIsKnown(tree, element, oldName, uses);
        for (Node declaration : declarations) {
            if (declaration.getParentNode().orElse(null) instanceof MethodDeclaration method) {
                Renaming.overriddenElsewhere(method, tree.unit).ifPresent(type -> {
                    throw new RenameException("'" + oldName + "' overrides a method of " + type);
                });
            }
            if (Renaming.isTaken(newName, (SimpleName) declaration, element.kind(), tree.unit, project.typeSolver())) {
                throw new RenameException("There is another '" + newName + "' already");
            }
        }

        StringBuilder renamed = new StringBuilder(text);
        List<Integer> expected = new ArrayList<>();
        int shift = newName.length() - oldName.length();
        for (int i = uses.size() - 1; i >= 0; i--) {
            renamed.replace(uses.get(i), uses.get(i) + oldName.length(), newName);
            expected.add(0, uses.get(i) + i * shift);
        }
        // the proof that it still means the same: ask the new document
        Tree after = new Mvel3Document(renamed.toString(), project).tree();
        Element same = after.names.containsKey(expected.get(0)) ? elementAt(after, expected.get(0)).orElse(null) : null;
        if (same == null || same.declaration() == null || !usesOf(after, same, declarationsOf(after, same)).equals(expected)) {
            throw new RenameException("'" + newName + "' would mean something else in one of the places");
        }
        return uses.stream().map(use -> new TextEdit(rangeOf(tree, use), newName)).toList();
    }

    private void checkEveryUseIsKnown(Tree tree, Element element, String oldName, List<Integer> uses) {
        for (int use : uses) {
            if (!SourceNames.textOf(tree.names.get(use).get(0)).equals(oldName)) {
                throw propertyIsUsed(oldName, use);
            }
        }
        if (element.kind() == Element.Kind.FIELD || element.kind() == Element.Kind.METHOD) {
            checkProperties(tree, element, oldName);
        }
        for (Token token : new CaretContext(text, 0).tokenStream().getTokens()) {
            if (Tokens.isName(token.getType()) && token.getText().equals(oldName)) {
                int place = positions.offsetOfCodePoint(token.getStartIndex());
                boolean known = tree.names.containsKey(place)
                        // a variable is known by its name alone, a member only with what is before it
                        && (element.kind() == Element.Kind.VARIABLE || elementAt(tree, place).isPresent());
                if (!known) {
                    throw new RenameException("It is not known what '" + oldName + "' in line "
                            + (positions.positionOf(place).getLine() + 1) + " stands for");
                }
            }
        }
    }

    /**
     * {@code value.name} is the field or the getter, whichever MVEL can reach. If a type has both,
     * one of them cannot get another name without the other.
     */
    private void checkProperties(Tree tree, Element element, String oldName) {
        TypeDeclaration<?> type = Renaming.typeAround(element.declaration()).orElse(null);
        String property = propertyOf(oldName);
        if (type == null || type.getMethods().stream().noneMatch(method ->
                !method.getNameAsString().equals(propertyOf(method.getNameAsString())) && propertyOf(method.getNameAsString()).equals(property))) {
            return;
        }
        for (Map.Entry<Integer, List<Node>> name : tree.names.entrySet()) {
            Node node = name.getValue().get(0);
            boolean unqualified = node.getParentNode().orElse(null) instanceof FieldAccessExpr access ? access.getScope().isThisExpr()
                    : node.getParentNode().orElse(null) instanceof NameExpr || node.getParentNode().orElse(null) instanceof VariableDeclarator;
            if (!unqualified && SourceNames.textOf(node).equals(property) && elementAt(tree, name.getKey())
                    .filter(found -> found.declaration() != null && Renaming.typeAround(found.declaration()).orElse(null) == type).isPresent()) {
                throw propertyIsUsed(oldName, name.getKey());
            }
        }
    }

    private RenameException propertyIsUsed(String name, int place) {
        return new RenameException("'" + name + "' is also used as a property, in line " + (positions.positionOf(place).getLine() + 1));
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

    private static Optional<Integer> placeOf(Tree tree, Node name) {
        return tree.names.entrySet().stream().filter(entry -> entry.getValue().stream().anyMatch(node -> node == name))
                .map(Map.Entry::getKey).findFirst();
    }

    /**
     * The names in this document that declare an element: more than one if a method overrides
     * another, or if a type has constructors. Empty if it is declared elsewhere.
     */
    private static Set<Node> declarationsOf(Tree tree, Element element) {
        Set<Node> declarations = Collections.newSetFromMap(new IdentityHashMap<>());
        if (element.declaration() == null) {
            return declarations;
        }
        if (element.kind() == Element.Kind.TYPE || element.kind() == Element.Kind.CONSTRUCTOR) {
            Node parent = element.declaration().getParentNode().orElseThrow();
            TypeDeclaration<?> type = parent instanceof TypeDeclaration<?> own ? own : Renaming.typeAround(parent).orElseThrow();
            declarations.add(type.getName());
            type.getConstructors().forEach(constructor -> declarations.add(constructor.getName()));
        } else {
            declarations.add(element.declaration());
            if (element.kind() == Element.Kind.METHOD) {
                Renaming.addOverriding(declarations, tree.unit);
            }
        }
        return declarations;
    }

    /** The places, in the order of the text, whose names stand for an element. */
    private static List<Integer> usesOf(Tree tree, Element element, Set<Node> declarations) {
        String name = propertyOf(element.name());
        List<Integer> uses = new ArrayList<>();
        for (Map.Entry<Integer, List<Node>> candidate : tree.names.entrySet()) {
            // only what can be the same is looked at closer
            if (propertyOf(SourceNames.textOf(candidate.getValue().get(0))).equals(name)
                    && elementAt(tree, candidate.getKey()).filter(found -> found.isSameAs(element) || declarations.contains(found.declaration())).isPresent()) {
                uses.add(candidate.getKey());
            }
        }
        return uses;
    }

    /** {@code name} for {@code getName}, {@code setName} and {@code isName}; any other name stays as it is. */
    private static String propertyOf(String name) {
        Matcher accessor = ACCESSOR.matcher(name);
        return accessor.matches() ? Character.toLowerCase(accessor.group(1).charAt(0)) + accessor.group(1).substring(1) : name;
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

    private <T> T askOrFail(Function<Tree, T> question) {
        try {
            return SemanticAnalyzer.exclusively(() -> {
                SemanticAnalyzer.registerMvelVisitors();
                return question.apply(tree());
            });
        } catch (RenameException e) {
            throw e;
        } catch (RuntimeException | StackOverflowError e) {
            logger.warn("Renaming failed", e);
            throw new RenameException("The document is not understood: " + e.getMessage());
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
            result.unit = unit;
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
