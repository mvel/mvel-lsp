package org.mvel3.completion;

import com.github.javaparser.resolution.TypeSolver;
import com.vmware.antlr4c3.CodeCompletionCore;
import org.eclipse.lsp4j.CompletionItem;
import org.eclipse.lsp4j.CompletionItemKind;
import org.eclipse.lsp4j.CompletionList;
import org.eclipse.lsp4j.InsertTextFormat;
import org.eclipse.lsp4j.MarkupContent;
import org.eclipse.lsp4j.MarkupKind;
import org.eclipse.lsp4j.Position;
import org.eclipse.lsp4j.SignatureHelp;
import org.mvel3.completion.CaretContext.DocumentKind;
import org.mvel3.completion.CaretContext.TargetBlock;
import org.mvel3.completion.SemanticAnalyzer.Scope;
import org.mvel3.parser.antlr4.Mvel3Lexer;
import org.mvel3.parser.antlr4.Mvel3Parser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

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
 *   <li>where a value can start: the variables, parameters, fields and methods that can be named
 *       there without a qualifier;</li>
 *   <li>anywhere else: the words that the grammar allows there (keywords, {@code true},
 *       {@code false}, {@code null}, named operators such as {@code in} and {@code contains}),
 *       the types, imported or not, where a type or a value can start, and inside {@code with},
 *       {@code modify} and {@code target{...}} the properties of the target.</li>
 *   <li>in an import: the packages, the types and, if it is static, the members.</li>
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
    static final String SCRIPT_HEAD = "class __Script { void __run() {\n";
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

    private final ProjectClasses project;

    /** Completion with the classes of the JDK and of MVEL. */
    public Mvel3CompletionHelper() {
        this(ProjectClasses.NONE);
    }

    /** Completion in a document of a project. */
    public Mvel3CompletionHelper(ProjectClasses project) {
        this.project = project;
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
        return getCompletion(text, caretPosition).getItems();
    }

    /**
     * The same items, with the information whether these are all. If not, there are more types that
     * could be imported than a list can show, and the editor has to ask again when more is typed.
     */
    public CompletionList getCompletion(String text, Position caretPosition) {
        try {
            return SemanticAnalyzer.exclusively(() -> complete(text, new Positions(text).offsetOf(caretPosition)));
        } catch (RuntimeException | StackOverflowError e) {
            // completion runs on code that is being typed: a failure must not reach the editor
            logger.warn("Completion failed", e);
            return new CompletionList(new ArrayList<>());
        }
    }

    /**
     * Adds the Javadoc of the member or the type that an item offers. That may read the source of
     * it, which is why it is not done for every item at once.
     */
    public CompletionItem withDocumentation(CompletionItem item) {
        try {
            Member member = Member.of(item);
            if (member != null) {
                SemanticAnalyzer.exclusively(() -> new Documentation(project).markdownOf(member))
                        .ifPresent(text -> item.setDocumentation(new MarkupContent(MarkupKind.MARKDOWN, text)));
            }
        } catch (RuntimeException | StackOverflowError e) {
            logger.warn("No documentation for {}", item.getLabel(), e);
        }
        return item;
    }

    /** The methods that the call around a position can mean, or null if there is no call. */
    public SignatureHelp getSignatureHelp(String text, Position caretPosition) {
        try {
            return SemanticAnalyzer.exclusively(() -> new Signatures(project).at(text, new Positions(text).offsetOf(caretPosition)));
        } catch (RuntimeException | StackOverflowError e) {
            logger.warn("Signature help failed", e);
            return null;
        }
    }

    private CompletionList complete(String text, int caretOffset) {
        CaretContext caret = new CaretContext(text, caretOffset);
        caret.importedTypeNames().forEach(this::addImportedClass);

        if (caret.isInsideCommentOrString()) {
            return new CompletionList(new ArrayList<>());
        }
        ImportableTypes importable = new ImportableTypes(project, text, caret);
        if (caret.importPath() != null) {
            return new CompletionList(importable.inImport(caret.importPath()));
        }
        List<CompletionItem> items = switch (caret.trigger()) {
            case MEMBER -> membersOfScope(text, caret);
            case OOPATH_STEP -> ooPathSteps(text, caret);
            case NONE -> words(text, caret, importable);
        };
        return new CompletionList(!importable.isComplete(), items);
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

    private List<CompletionItem> words(String text, CaretContext caret, ImportableTypes importable) {
        CaretContext.MatchPosition matchPos = caret.matchPosition();
        if (matchPos != null) {
            return matchPatternCompletions(text, caret, matchPos);
        }

        Map<String, CompletionItem> items = new LinkedHashMap<>();

        TargetBlock block = caret.targetBlock();
        if (block != null) {
            // 'with (target) { name = ... }': the properties of the target come first
            String target = "(" + block.targetExpression() + ").";
            scopeAt(text, caret, block.startOffset(), target, block.startOffset())
                    .filter(scope -> !scope.isType())
                    .ifPresent(scope -> new MemberItems(typeSolver()).propertiesOf(scope.valueType())
                            .forEach(item -> {
                                item.setSortText("!0" + item.getLabel());
                                items.putIfAbsent(item.getLabel(), item);
                            }));
        }

        List<CodeCompletionCore.CandidatesCollection> allCandidates = candidatesAt(text, caret);
        if (allCandidates.stream().anyMatch(Mvel3CompletionHelper::canNameAValue)) {
            List<String> versions = versionsOf(text, caret, caret.nameStartOffset(), "", caret.caretOffset());
            analyzer().namesAtMarker(versions).forEach(item -> items.putIfAbsent(item.getLabel(), item));
        }
        List<String> documentTypes = caret.declaredTypeNames();
        boolean types = false;
        for (CodeCompletionCore.CandidatesCollection candidates : allCandidates) {
            types |= addWords(items, candidates, documentTypes);
        }
        List<CompletionItem> result = new ArrayList<>(items.values());
        if (!caret.isFollowedBy(Mvel3Lexer.LPAREN)) {
            for (int keyword : new int[] {Mvel3Lexer.MODIFY, Mvel3Lexer.WITH}) {
                if (allCandidates.stream().anyMatch(candidates -> candidates.tokens.containsKey(keyword))) {
                    result.add(blockSnippet(Tokens.keywordText(keyword)));
                }
            }
            if (allCandidates.stream().anyMatch(candidates -> candidates.tokens.containsKey(Mvel3Lexer.MODIFY))) {
                result.add(createCompletionItem("match", CompletionItemKind.Keyword));
                result.add(matchSnippet());
            }
        }
        if (types) {
            result.addAll(importable.matching(importedClasses.keySet()));
        }
        return result;
    }

    /** What the grammar allows at the caret, also when a statement before it is broken. */
    private static List<CodeCompletionCore.CandidatesCollection> candidatesAt(String text, CaretContext caret) {
        List<CodeCompletionCore.CandidatesCollection> candidates = new GrammarCandidates(caret).collect();
        if (candidates.stream().anyMatch(found -> !found.tokens.isEmpty() || !found.rules.isEmpty())) {
            return candidates;
        }
        // the walk does not get past a broken statement: leave it out
        int nameStart = caret.nameStartOffset();
        String withMarker = text.substring(0, nameStart) + SemanticAnalyzer.MARKER + ";" + caret.closersAt(nameStart);
        return BrokenStatements.removedFrom(withMarker, SemanticAnalyzer.MARKER)
                .map(repaired -> {
                    int place = repaired.indexOf(SemanticAnalyzer.MARKER);
                    String before = repaired.substring(0, place);
                    return new GrammarCandidates(new CaretContext(before, place)).collect();
                }).orElse(candidates);
    }

    /**
     * Whether a variable can be named: where {@code null} can stand, a value can start; and the
     * target of {@code modify} is a name. The callers of the rule {@code identifier} alone do not
     * tell, because the walk reports only one of the ways that lead to it.
     */
    private static boolean canNameAValue(CodeCompletionCore.CandidatesCollection candidates) {
        List<Integer> callers = candidates.rules.getOrDefault(Mvel3Parser.RULE_identifier, List.of());
        return candidates.tokens.containsKey(Mvel3Lexer.NULL_LITERAL)
                || (!callers.isEmpty() && callers.get(callers.size() - 1) == Mvel3Parser.RULE_modifyStatement);
    }

    /** @return whether a type can stand here */
    private boolean addWords(Map<String, CompletionItem> items, CodeCompletionCore.CandidatesCollection candidates,
                             List<String> documentTypes) {
        boolean types = false;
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
                        types = true;
                        addTypes(items, documentTypes);
                    }
                }
                case Mvel3Parser.RULE_identifier -> {
                    // a value can start with a type: Math.max(...), new Person()
                    if (caller == Mvel3Parser.RULE_primary || caller == Mvel3Parser.RULE_createdName) {
                        types = true;
                        addTypes(items, documentTypes);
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
        return types;
    }

    private void addTypes(Map<String, CompletionItem> items, List<String> documentTypes) {
        for (String type : documentTypes) {
            items.putIfAbsent(type, createCompletionItem(type, CompletionItemKind.Class));
        }
        for (Map.Entry<String, String> imported : importedClasses.entrySet()) {
            CompletionItem item = createCompletionItem(imported.getValue(), CompletionItemKind.Class);
            item.setDetail(imported.getKey());
            new Member(imported.getKey(), null, null).describe(item);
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
        return analyzer().scopeOfMarker(versionsOf(text, caret, insertAt, access, resumeAt));
    }

    private SemanticAnalyzer analyzer() {
        return new SemanticAnalyzer(typeSolver(), importedClasses.keySet());
    }

    /** The document with the marker in it, in the versions that {@link SemanticAnalyzer} tries. */
    static List<String> versionsOf(String text, CaretContext caret, int insertAt, String access, int resumeAt) {
        String head = text.substring(0, insertAt) + access + SemanticAnalyzer.MARKER;
        String tail = text.substring(resumeAt);
        String closers = caret.closersAt(insertAt);
        List<String> versions = new ArrayList<>(List.of(
                head + tail,               // the member is in the middle of an expression
                head + ";" + tail,         // the statement ends here, another one follows
                head + closers + ";"));    // nothing after the caret can be relied on
        int body = 0;
        while (body < closers.length() && closers.charAt(body) == ')') {
            body++;
        }
        if (body > 0) {
            // the header of a statement that needs a block: switch (, modify (
            versions.add(head + closers.substring(0, body) + " { }" + closers.substring(body) + ";");
        }

        boolean script = caret.documentKind() == DocumentKind.SCRIPT;
        return script
                ? versions.stream().map(Mvel3CompletionHelper::asUnit).toList()
                : versions;
    }

    /** Statements as the body of a method, which is what MVEL makes of a script. */
    static String asUnit(String script) {
        return SCRIPT_HEAD + script + SCRIPT_TAIL;
    }

    private TypeSolver typeSolver() {
        return project.typeSolver();
    }

    /** {@code modify (target) { }}, with the caret at the target and then in the block. */
    private static CompletionItem blockSnippet(String keyword) {
        CompletionItem item = createCompletionItem(keyword + " (target) { }", CompletionItemKind.Snippet);
        item.setInsertTextFormat(InsertTextFormat.Snippet);
        item.setInsertText(keyword + " (${1:target}) {\n\t$0\n}");
        item.setFilterText(keyword);
        item.setSortText(keyword + " ");
        item.setDetail(keyword.equals("modify") ? "Change properties and tell the engine" : "Change properties");
        return item;
    }

    private static CompletionItem matchSnippet() {
        CompletionItem item = createCompletionItem("match (target) { }", CompletionItemKind.Snippet);
        item.setInsertTextFormat(InsertTextFormat.Snippet);
        item.setInsertText("match (${1:target}) {\n\t{${2:field}: ${3:value}}$0\n}");
        item.setFilterText("match");
        item.setSortText("match ");
        item.setDetail("Structural pattern matching");
        return item;
    }

    private List<CompletionItem> matchPatternCompletions(String text, CaretContext caret, CaretContext.MatchPosition position) {
        List<CompletionItem> items = new ArrayList<>();
        switch (position) {
            case FIELD_NAME -> {
                String target = caret.matchTargetExpression();
                if (target != null) {
                    int    matchStart = caret.matchStartOffset();
                    String access     = "(" + target + ").";
                    scopeAt(text, caret, matchStart, access, matchStart)
                            .filter(scope -> !scope.isType())
                            .ifPresent(scope -> items.addAll(new MemberItems(typeSolver()).propertiesOf(scope.valueType())));
                }
            }
            case FIELD_VALUE -> {
                items.add(createCompletionItem("prefix", CompletionItemKind.Keyword));
                items.add(createCompletionItem("matches", CompletionItemKind.Keyword));
            }
            case AFTER_PATTERN -> {
                items.add(createCompletionItem("where", CompletionItemKind.Keyword));
            }
        }
        return items;
    }


    // ---- items --------------------------------------------------------------------------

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
