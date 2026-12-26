package org.mvel3.completion;

import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.github.javaparser.resolution.TypeSolver;
import com.github.javaparser.symbolsolver.resolution.typesolvers.TypeSolverBuilder;
import com.vmware.antlr4c3.CodeCompletionCore;
import org.eclipse.lsp4j.CompletionItem;
import org.eclipse.lsp4j.CompletionItemKind;
import org.eclipse.lsp4j.Position;
import org.mvel3.completion.CaretContext.DocumentKind;
import org.mvel3.completion.CaretContext.TargetBlock;
import org.mvel3.completion.SemanticAnalyzer.Scope;
import org.mvel3.parser.antlr4.Mvel3Lexer;
import org.mvel3.parser.antlr4.Mvel3Parser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Code completion for an MVEL3 document.
 * <p>
 * A document is either a compilation unit (a package, imports, types) or a script: statements
 * or one expression with nothing around them, as given to {@code MVEL.map(...)} and its
 * siblings. An empty document can become either.
 * <p>
 * What is offered depends on what is before the caret:
 * <ul>
 *   <li>after {@code value.}, {@code value?.} or {@code value!.}: the members of the value, and
 *       after {@code TypeName.} the static members of the type;</li>
 *   <li>after {@code root./} or {@code root./step/}: the properties that an OOPath can step to;</li>
 *   <li>anywhere else: the words that the grammar allows there (keywords, {@code true},
 *       {@code false}, {@code null}, named operators such as {@code in} and {@code contains}),
 *       the imported types where a type or a value can start, and inside {@code with},
 *       {@code modify} and {@code target{...}} the properties of the target.</li>
 * </ul>
 * Nothing is offered inside a comment or a string. The editor filters the items by what the
 * user has typed of a name, so the items do not depend on it.
 */
public class Mvel3CompletionHelper {

    private static final Logger logger = LoggerFactory.getLogger(Mvel3CompletionHelper.class);

    /** Words that are operators between two values: {@code a in b}, {@code a contains b}. */
    private static final List<Integer> NAMED_OPERATORS = List.of(
            Mvel3Lexer.IN, Mvel3Lexer.CONTAINS, Mvel3Lexer.MATCHES, Mvel3Lexer.SOUNDSLIKE, Mvel3Lexer.STRSIM);

    /** A script is analysed as the body of a method. */
    private static final String SCRIPT_HEAD = "class Script__ { void run__() {\n";
    private static final String SCRIPT_TAIL = "\n}}";

    private static final String COMPILATION_UNIT_TEMPLATE =
            """
                    package org.mvel3;

                    public class GeneratorEvaluator__ {
                        public void eval(java.util.Map __context) {
                            java.util.List l = (java.util.List) __context.get("l");
                            %s
                        }
                    }
                    """;
    private static final int TEMPLATE_LINES_BEFORE = 5;
    private static final int TEMPLATE_INDENT = 8;

    /** Fully qualified name to simple name, in the order the classes were added. */
    private final Map<String, String> importedClasses = new LinkedHashMap<>();

    private TypeSolver typeSolver;

    public Mvel3CompletionHelper() {
        initImportedClasses();
    }

    private void initImportedClasses() {
        // what java.lang gives every document, as far as it is commonly written out
        addImportedClass("java.lang.String");
        addImportedClass("java.lang.Integer");
        addImportedClass("java.lang.Long");
        addImportedClass("java.lang.Double");
        addImportedClass("java.lang.Float");
        addImportedClass("java.lang.Boolean");
    }

    /** Makes a class known by its simple name, as an import in the document does. */
    public void addImportedClass(Class<?> clazz) {
        addImportedClass(clazz.getCanonicalName());
    }

    /** Makes a class known by its simple name, as an import in the document does. */
    public void addImportedClass(String fqcn) {
        importedClasses.put(fqcn, fqcn.substring(fqcn.lastIndexOf('.') + 1));
    }

    /**
     * Completion in statements that are the body of a method with one variable, a list {@code l}.
     * A script can be completed as it is with {@link #getCompletionItems(String, Position)}.
     */
    public List<CompletionItem> getCompletionItemsAsBlock(String text, Position caretPosition) {
        String unit = COMPILATION_UNIT_TEMPLATE.formatted(text);
        // only the first line of the text is indented by the template
        int character = caretPosition.getCharacter() + (caretPosition.getLine() == 0 ? TEMPLATE_INDENT : 0);
        return getCompletionItems(unit, new Position(caretPosition.getLine() + TEMPLATE_LINES_BEFORE, character));
    }

    /**
     * The completion items at a position in a document.
     *
     * @param text          the whole document, as it is in the editor; it need not parse
     * @param caretPosition the line and the character in that line, both from zero, as the LSP
     *                      gives them; null means the end of the document
     * @return the items, never null; empty when nothing can be said about the position
     */
    public List<CompletionItem> getCompletionItems(String text, Position caretPosition) {
        try {
            return complete(text, offsetOf(text, caretPosition));
        } catch (RuntimeException | StackOverflowError e) {
            // completion runs on code that is being typed: a failure must not reach the editor
            logger.warn("Completion failed", e);
            return new ArrayList<>();
        }
    }

    private List<CompletionItem> complete(String text, int caretOffset) {
        CaretContext caret = new CaretContext(text, caretOffset);
        caret.importedTypeNames().forEach(this::addImportedClass);

        if (caret.isInsideCommentOrString()) {
            return new ArrayList<>();
        }
        return switch (caret.trigger()) {
            case MEMBER -> membersOfScope(text, caret);
            case OOPATH_STEP -> ooPathSteps(text, caret);
            case NONE -> words(text, caret);
        };
    }

    // ---- members: value. value?. value!. TypeName. --------------------------------------------------

    private List<CompletionItem> membersOfScope(String text, CaretContext caret) {
        Optional<Scope> scope = scopeAt(text, caret, caret.nameStartOffset(), "", caret.caretOffset());
        if (scope.isEmpty()) {
            return new ArrayList<>();
        }
        MemberItems members = new MemberItems(typeSolver());
        return scope.get().isType() ? members.ofType(scope.get().type()) : members.ofValue(scope.get().valueType());
    }

    // ---- OOPath: root./step/step --------------------------------------------------------------------

    private List<CompletionItem> ooPathSteps(String text, CaretContext caret) {
        CaretContext.OOPath path = caret.ooPath();
        if (!path.stepsAreKnown()) {
            return new ArrayList<>(); // a wildcard or a group: the types reached are not followed
        }
        // the root is what a member access at the same place would be on
        Optional<Scope> root = scopeAt(text, caret, path.rootEndOffset(), ".", caret.caretOffset());
        if (root.isEmpty() || root.get().isType()) {
            return new ArrayList<>();
        }
        MemberItems members = new MemberItems(typeSolver());
        return members.reachedBy(root.get().valueType(), path.steps())
                .map(members::propertiesOf)
                .orElseGet(ArrayList::new);
    }

    // ---- words: keywords, literals, operators, types, properties of a with/modify target ----------------

    private List<CompletionItem> words(String text, CaretContext caret) {
        Map<String, CompletionItem> items = new LinkedHashMap<>();

        TargetBlock block = caret.targetBlock();
        if (block != null) {
            // 'with (target) { name = ... }': the properties of the target come first
            String target = "(" + block.targetExpression() + ").";
            scopeAt(text, caret, block.startOffset(), target, block.startOffset())
                    .filter(scope -> !scope.isType())
                    .ifPresent(scope -> new MemberItems(typeSolver()).propertiesOf(scope.valueType())
                            .forEach(item -> items.putIfAbsent(item.getLabel(), item)));
        }

        for (CodeCompletionCore.CandidatesCollection candidates : new GrammarCandidates(caret).collect()) {
            addWords(items, candidates);
        }
        return new ArrayList<>(items.values());
    }

    private void addWords(Map<String, CompletionItem> items, CodeCompletionCore.CandidatesCollection candidates) {
        for (Integer tokenType : candidates.tokens.keySet()) {
            for (String word : Tokens.wordsOf(tokenType)) {
                CompletionItemKind kind = tokenType == Mvel3Lexer.INSTANCEOF ? CompletionItemKind.Operator : CompletionItemKind.Keyword;
                items.putIfAbsent(word, createCompletionItem(word, kind));
            }
        }
        for (Map.Entry<Integer, List<Integer>> rule : candidates.rules.entrySet()) {
            List<Integer> callers = rule.getValue();
            int caller = callers.isEmpty() ? -1 : callers.get(callers.size() - 1);
            int callerOfCaller = callers.size() < 2 ? -1 : callers.get(callers.size() - 2);
            switch (rule.getKey()) {
                case Mvel3Parser.RULE_typeIdentifier -> {
                    // 'Type::new' is reported after any value as well; a type is offered where
                    // a declaration, a cast or a value can start, which other callers report
                    boolean constructorReference = caller == Mvel3Parser.RULE_classType
                            && callerOfCaller == Mvel3Parser.RULE_expression;
                    if (!constructorReference) {
                        addTypes(items);
                    }
                }
                case Mvel3Parser.RULE_identifier -> {
                    // a value can start with a type: Math.max(...), new Person()
                    if (caller == Mvel3Parser.RULE_primary || caller == Mvel3Parser.RULE_createdName) {
                        addTypes(items);
                    }
                }
                case Mvel3Parser.RULE_infixIdentifier -> {
                    if (caller == Mvel3Parser.RULE_expression) {
                        for (Integer operator : NAMED_OPERATORS) {
                            String word = Tokens.keywordText(operator);
                            items.putIfAbsent(word, createCompletionItem(word, CompletionItemKind.Operator));
                        }
                    }
                }
                default -> {
                }
            }
        }
    }

    private void addTypes(Map<String, CompletionItem> items) {
        for (Map.Entry<String, String> imported : importedClasses.entrySet()) {
            CompletionItem item = createCompletionItem(imported.getValue(), CompletionItemKind.Class);
            item.setDetail(imported.getKey());
            items.putIfAbsent(imported.getValue(), item);
        }
    }

    // ---- asking for a type ----------------------------------------------------------------------------

    /**
     * The scope of a member access that is put into the document.
     *
     * @param insertAt where the access goes; the text before it is kept
     * @param access   what comes before the member name: nothing if the document already has the
     *                 value and the dot, or {@code (expression).} to ask for the type of an expression
     * @param resumeAt where the document continues after the member name
     */
    private Optional<Scope> scopeAt(String text, CaretContext caret, int insertAt, String access, int resumeAt) {
        String head = text.substring(0, insertAt) + access + SemanticAnalyzer.MARKER;
        String tail = text.substring(resumeAt);
        List<String> versions = List.of(
                head + tail,                               // the member is in the middle of an expression
                head + ";" + tail,                         // the statement ends here, another one follows
                head + caret.closersAt(insertAt) + ";");   // nothing after the caret can be relied on

        boolean script = caret.documentKind() == DocumentKind.SCRIPT;
        List<String> units = script
                ? versions.stream().map(version -> SCRIPT_HEAD + version + SCRIPT_TAIL).toList()
                : versions;
        return new SemanticAnalyzer(typeSolver(), importedClasses.keySet()).scopeOfMarker(units);
    }

    private TypeSolver typeSolver() {
        if (typeSolver == null) {
            // TODO: the class path and the sources of the project that the document belongs to
            TypeSolverBuilder builder = new TypeSolverBuilder().withCurrentClassloader();
            if (Paths.get("src/main/java").toFile().exists()) {
                builder.withSourceCode("src/main/java");
            }
            typeSolver = builder.build();
        }
        return typeSolver;
    }

    // ---- positions and items --------------------------------------------------------------------------

    /** The index in the text of an LSP position; a position beyond a line is the end of that line. */
    private static int offsetOf(String text, Position position) {
        if (position == null) {
            return text.length();
        }
        int lineStart = 0;
        for (int line = 0; line < position.getLine(); line++) {
            int lineEnd = text.indexOf('\n', lineStart);
            if (lineEnd < 0) {
                return text.length();
            }
            lineStart = lineEnd + 1;
        }
        int lineEnd = text.indexOf('\n', lineStart);
        if (lineEnd < 0) {
            lineEnd = text.length();
        }
        return Math.min(lineStart + Math.max(0, position.getCharacter()), lineEnd);
    }

    static CompletionItem createCompletionItem(String label, CompletionItemKind itemKind) {
        CompletionItem completionItem = new CompletionItem();
        completionItem.setInsertText(label);
        completionItem.setLabel(label);
        completionItem.setKind(itemKind);
        return completionItem;
    }

    /** The texts that the items insert. Convenient for logging and for tests. */
    public static List<String> completionItemStrings(List<CompletionItem> result) {
        return result.stream().map(CompletionItem::getInsertText).toList();
    }
}
