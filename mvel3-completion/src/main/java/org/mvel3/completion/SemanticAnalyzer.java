package org.mvel3.completion;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

import com.github.javaparser.StaticJavaParser;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.NodeList;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.FieldAccessExpr;
import com.github.javaparser.ast.expr.LambdaExpr;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.SimpleName;
import com.github.javaparser.ast.stmt.BlockStmt;
import com.github.javaparser.ast.stmt.ExpressionStmt;
import com.github.javaparser.ast.stmt.Statement;
import com.github.javaparser.ast.type.ArrayType;
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import com.github.javaparser.ast.type.PrimitiveType;
import com.github.javaparser.ast.type.Type;
import com.github.javaparser.ast.type.VarType;
import com.github.javaparser.ast.visitor.CloneVisitor;
import com.github.javaparser.ast.visitor.EqualsVisitor;
import com.github.javaparser.ast.visitor.HashCodeVisitor;
import com.github.javaparser.resolution.TypeSolver;
import com.github.javaparser.resolution.declarations.ResolvedReferenceTypeDeclaration;
import com.github.javaparser.resolution.declarations.ResolvedTypeDeclaration;
import com.github.javaparser.resolution.model.SymbolReference;
import com.github.javaparser.resolution.types.ResolvedType;
import com.github.javaparser.symbolsolver.JavaSymbolSolver;
import com.github.javaparser.symbolsolver.javaparsermodel.JavaParserFacade;
import com.github.javaparser.symbolsolver.javaparsermodel.JavaParserFactory;
import com.github.javaparser.symbolsolver.javaparsermodel.TypeExtractor;
import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.RecognitionException;
import org.antlr.v4.runtime.Recognizer;
import org.antlr.v4.runtime.tree.ParseTree;
import org.eclipse.lsp4j.CompletionItem;
import org.mvel3.parser.antlr4.Mvel3Lexer;
import org.mvel3.parser.antlr4.Mvel3Parser;
import org.mvel3.parser.antlr4.Mvel3ToJavaParserVisitor;
import org.mvel3.parser.antlr4.mveltojavaparser.VariableConverter;
import org.mvel3.parser.ast.expr.NullSafeFieldAccessExpr;
import org.mvel3.parser.ast.expr.NullSafeMethodCallExpr;
import org.mvel3.parser.ast.type.TupleType;
import org.mvel3.parser.ast.visitor.MvelCloneVisitor;
import org.mvel3.parser.ast.visitor.MvelEqualsVisitor;
import org.mvel3.parser.ast.visitor.MvelHashCodeVisitor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Finds the type of the value that a member is being typed on.
 * <p>
 * The document at the caret rarely parses: {@code patient.} is not an expression. So the
 * caller puts a marker name where the member would be, and offers several versions of the
 * document around it (the text as it is, the same with the statement ended, the text cut at
 * the caret with every open bracket closed). The first version that parses and in which the
 * marker is a member of something gives the answer; if none parses cleanly, the versions
 * are tried again without their broken statements ({@link BrokenStatements}), and then as far as
 * the parser could recover them.
 * <p>
 * The parse tree is turned into a JavaParser tree as MVEL's compiler does, and the type is
 * asked from JavaParser's symbol solver with {@link CompletionTypeExtractor}.
 */
final class SemanticAnalyzer {

    private static final Logger logger = LoggerFactory.getLogger(SemanticAnalyzer.class);

    /** The name that stands where the member is being typed. */
    static final String MARKER = "__completion__";

    /** Types that the JavaParser tree names without a package, because MVEL's compiler imports them. */
    private static final List<String> MVEL_IMPORTS = List.of(
            "org.mvel3.collections.MvelIterable",
            "org.mvel3.units.UncertainQuantity");

    private static final String TUPLE = "org.mvel3.units.BaseTuple.Tuple";

    /** What a member is being typed on: a value of a type, or a type itself ({@code Math.}). */
    record Scope(ResolvedType valueType, ResolvedReferenceTypeDeclaration type) {

        boolean isType() {
            return type != null;
        }
    }

    private final TypeSolver typeSolver;
    private final Collection<String> importedClasses;

    SemanticAnalyzer(TypeSolver typeSolver, Collection<String> importedClasses) {
        this.typeSolver = typeSolver;
        this.importedClasses = importedClasses;
    }

    /**
     * Runs one analysis at a time. JavaParser keeps its visitors and what it has worked out in
     * static fields, and the types of a project in maps that are not made for several threads. What
     * it worked out for one document is of no use for the next, and would never be given back.
     */
    static synchronized <T> T exclusively(Supplier<T> analysis) {
        // The solver takes the registered type extractor as soon as a type solver is made,
        // so it has to be MVEL's before that, and what was made with another one must go.
        registerMvelVisitors();
        JavaParserFacade.clearInstances();
        try {
            return analysis.get();
        } finally {
            JavaParserFacade.clearInstances();
        }
    }

    /**
     * MVEL's nodes are not known to JavaParser's own visitors; MVEL's compiler registers its
     * visitors when its class loads, which completion never causes. The registration is static, so
     * it is repeated before every analysis in case something else replaced it.
     */
    static void registerMvelVisitors() {
        CloneVisitor.setFactory(MvelCloneVisitor::new);
        EqualsVisitor.setFactory(MvelEqualsVisitor::new);
        HashCodeVisitor.setFactory(MvelHashCodeVisitor::new);
        TypeExtractor.setFactory(CompletionTypeExtractor::new);
    }

    /**
     * The scope of the marker in the first of the given compilation units that has one.
     *
     * @param units versions of the document, each with {@link #MARKER} where the member is typed
     */
    Optional<Scope> scopeOfMarker(List<String> units) {
        return inFirstUnit(units, unit -> Optional.ofNullable(findScopeOfMarker(unit)).flatMap(this::resolve));
    }

    /**
     * The names that can be used where the marker is, in the first of the given compilation units
     * that has it.
     *
     * @param units versions of the document, each with {@link #MARKER} where a value is typed
     */
    List<CompletionItem> namesAtMarker(List<String> units) {
        return inFirstUnit(units, unit -> unit.findFirst(SimpleName.class, name -> isMarker(name.getIdentifier()))
                .map(marker -> NamesInScope.at(marker, typeSolver))).orElseGet(List::of);
    }

    /** The answer from the first unit that parses and has one, or else from the best recovered one. */
    <T> Optional<T> inFirstUnit(List<String> units, Function<CompilationUnit, Optional<T>> question) {
        registerMvelVisitors();

        List<Parsed> recovered = new ArrayList<>();
        for (String unit : units) {
            Parsed parsed = parse(unit);
            if (parsed.errors() > 0) {
                recovered.add(parsed);
                continue;
            }
            Optional<T> answer = answer(parsed, question);
            if (answer.isPresent()) {
                return answer;
            }
        }
        // nothing parsed cleanly: the versions cut at the caret have the least that can be wrong
        Collections.reverse(recovered);
        for (Parsed parsed : recovered) {
            Optional<T> answer = BrokenStatements.removedFrom(parsed.unit(), MARKER)
                    .flatMap(repaired -> answer(parse(repaired), question));
            if (answer.isPresent()) {
                return answer;
            }
        }
        for (Parsed parsed : recovered) {
            Optional<T> answer = answer(parsed, question);
            if (answer.isPresent()) {
                return answer;
            }
        }
        return Optional.empty();
    }

    private record Parsed(String unit, ParseTree tree, int errors) {
    }

    private static Parsed parse(String unit) {
        Mvel3Lexer lexer = new Mvel3Lexer(CharStreams.fromString(unit));
        lexer.removeErrorListeners();
        CommonTokenStream tokens = new CommonTokenStream(lexer);
        Mvel3Parser parser = new Mvel3Parser(tokens);
        parser.removeErrorListeners();
        int[] errors = {0};
        parser.addErrorListener(new BaseErrorListener() {
            @Override
            public void syntaxError(Recognizer<?, ?> recognizer, Object offendingSymbol, int line, int column,
                                    String message, RecognitionException e) {
                errors[0]++;
            }
        });
        ParseTree tree = parser.compilationunit();
        if (errors[0] == 0 && SyntaxErrors.hasJoinedLines(unit, tree, tokens)) {
            errors[0]++; // it parses, but the member would be on something that nobody meant
        }
        return new Parsed(unit, tree, errors[0]);
    }

    /**
     * The tree of the first compilation unit that parses, or else of the first one that can be made
     * sense of. Every name that is written in the text knows its place ({@link SourceNames}).
     */
    Optional<CompilationUnit> firstTreeOf(List<String> units) {
        registerMvelVisitors();
        List<Parsed> parsed = units.stream().map(SemanticAnalyzer::parse).sorted(Comparator.comparing(Parsed::errors)).toList();
        for (Parsed version : parsed) {
            Optional<CompilationUnit> tree = answer(version, Optional::of);
            if (tree.isPresent()) {
                return tree;
            }
        }
        return Optional.empty();
    }

    private <T> Optional<T> answer(Parsed parsed, Function<CompilationUnit, Optional<T>> question) {
        try {
            CompilationUnit unit = treeOf(parsed);
            if (unit == null) {
                return Optional.empty();
            }
            plainNavigation(unit);
            callInLambda(unit);
            flattenDestructuring(unit);
            lowerTupleTypes(unit);
            new JavaSymbolSolver(typeSolver).inject(unit);
            lowerVarArrays(unit);

            return question.apply(unit);
        } catch (RuntimeException | StackOverflowError e) {
            // a tree recovered from broken code can be anything; no answer is the answer
            logger.debug("Nothing known about the place of completion", e);
            return Optional.empty();
        }
    }

    /** The tree as MVEL's compiler gets it, with its own nodes; empty if the unit does not parse. */
    Optional<CompilationUnit> treeForMvel(String unit) {
        registerMvelVisitors();
        Parsed parsed = parse(unit);
        return parsed.errors() > 0 ? Optional.empty() : Optional.ofNullable(treeOf(parsed));
    }

    private CompilationUnit treeOf(Parsed parsed) {
        SourceNames.mark(parsed.tree(), new Positions(parsed.unit()));
        Node node = new Mvel3ToJavaParserVisitor(false).visit(parsed.tree());
        if (!(node instanceof CompilationUnit unit)) {
            return null;
        }
        // CompilationUnit.addType leaves only the last type attached: the names in the others would find nothing
        unit.getTypes().forEach(type -> type.setParentNode(unit));
        SourceNames.restore(unit);
        addImports(unit);
        return unit;
    }

    // ---- making the tree resolvable -------------------------------------------------------------

    private void addImports(CompilationUnit unit) {
        for (String fqcn : MVEL_IMPORTS) {
            unit.addImport(fqcn);
        }
        for (String fqcn : importedClasses) {
            if (fqcn.indexOf('.') > 0) {
                unit.addImport(fqcn);
            }
        }
    }

    /**
     * For its type, {@code a?.b} is {@code a.b}, and {@code a!.b}, which arrives as
     * {@code Objects.requireNonNull(a, "a").b}, is too. JavaParser's symbol solver knows how to
     * look around a field access and a method call, but not around MVEL's null-safe nodes, so
     * they are replaced by the plain ones.
     */
    private static void plainNavigation(CompilationUnit unit) {
        List<Node> nodes = unit.findAll(Node.class, node -> node instanceof NullSafeFieldAccessExpr
                || node instanceof NullSafeMethodCallExpr || isNonNullAssertion(node));
        Collections.reverse(nodes); // the innermost first
        for (Node node : nodes) {
            if (node instanceof NullSafeFieldAccessExpr access) {
                Expression scope = access.getScope();
                access.replace(new FieldAccessExpr(scope, access.getTypeArguments().orElse(null), access.getName()));
            } else if (node instanceof NullSafeMethodCallExpr call) {
                Expression scope = call.getScope().orElse(null);
                call.replace(new MethodCallExpr(scope, call.getTypeArguments().orElse(null), call.getName(), call.getArguments()));
            } else {
                node.replace(((MethodCallExpr) node).getArgument(0));
            }
        }
    }

    /**
     * A lambda that is void does something, so {@code each -> each.name} is no body for it, but
     * {@code each -> each.name()} is. Only with such a body does the symbol solver find
     * {@code forEach}, and with it the type of {@code each}.
     */
    private static void callInLambda(CompilationUnit unit) {
        for (FieldAccessExpr access : unit.findAll(FieldAccessExpr.class, field -> isMarker(field.getNameAsString()))) {
            if (access.getParentNode().orElse(null) instanceof ExpressionStmt body
                    && body.getParentNode().orElse(null) instanceof LambdaExpr) {
                access.replace(new MethodCallExpr(access.getScope(), access.getName(), new NodeList<>()));
            }
        }
    }

    private static boolean isNonNullAssertion(Node node) {
        return node instanceof MethodCallExpr call
                && call.getNameAsString().equals("requireNonNull")
                && call.getArguments().size() == 2
                && call.getScope().map(scope -> scope.toString().equals("java.util.Objects")).orElse(false);
    }

    /**
     * {@code var (a, b) = tuple;} arrives as a block that declares a temporary and then
     * {@code a} and {@code b}. MVEL's compiler inlines that block; until then the variables
     * would be out of scope for the statements that follow.
     */
    private static void flattenDestructuring(CompilationUnit unit) {
        for (BlockStmt block : unit.findAll(BlockStmt.class, VariableConverter::isInlineDestructuring)) {
            if (block.getParentNode().orElse(null) instanceof BlockStmt parent) {
                NodeList<Statement> statements = parent.getStatements();
                int index = statements.indexOf(block);
                List<Statement> inlined = new ArrayList<>(block.getStatements());
                statements.remove(index);
                for (int i = 0; i < inlined.size(); i++) {
                    statements.add(index + i, inlined.get(i));
                }
            }
        }
    }

    /** {@code (String, int)} is a {@code BaseTuple.Tuple2<String, Integer>}. */
    private static void lowerTupleTypes(CompilationUnit unit) {
        List<TupleType> tupleTypes = unit.findAll(TupleType.class);
        Collections.reverse(tupleTypes); // a tuple type inside another one first
        for (TupleType tupleType : tupleTypes) {
            NodeList<Type> arguments = new NodeList<>();
            for (Type element : tupleType.getElementTypes()) {
                arguments.add(element instanceof PrimitiveType primitive ? primitive.toBoxedType() : element.clone());
            }
            ClassOrInterfaceType lowered = StaticJavaParser.parseClassOrInterfaceType(TUPLE + arguments.size());
            lowered.setTypeArguments(arguments);
            tupleType.replace(lowered);
        }
    }

    /** {@code var[] doses = [5, 10]} declares an array of what the initializer holds. */
    private void lowerVarArrays(CompilationUnit unit) {
        for (VariableDeclarator declarator : unit.findAll(VariableDeclarator.class)) {
            if (declarator.getType() instanceof ArrayType array && array.getComponentType() instanceof VarType) {
                declarator.setType(new ArrayType(componentOf(declarator)));
            }
        }
    }

    private Type componentOf(VariableDeclarator declarator) {
        try {
            ResolvedType initializer = declarator.getInitializer().orElseThrow().calculateResolvedType();
            ResolvedType component = ResolvedTypes.elementType(initializer, typeSolver).orElseThrow();
            // MVEL makes 'var[] x = [1, 2, 3]' an int[]
            return StaticJavaParser.parseType(ResolvedTypes.unboxed(component).describe());
        } catch (RuntimeException e) {
            return StaticJavaParser.parseClassOrInterfaceType("Object");
        }
    }

    // ---- the marker and its scope ---------------------------------------------------------------

    private static Expression findScopeOfMarker(CompilationUnit unit) {
        Expression[] scope = {null};
        unit.walk(node -> {
            if (scope[0] != null) {
                return;
            }
            if (node instanceof FieldAccessExpr access && isMarker(access.getNameAsString())) {
                scope[0] = access.getScope();
            } else if (node instanceof MethodCallExpr call && isMarker(call.getNameAsString())) {
                scope[0] = call.getScope().orElse(null);
            }
        });
        return scope[0];
    }

    static boolean isMarker(String name) {
        return name.startsWith(MARKER);
    }

    Optional<Scope> resolve(Expression scope) {
        // 'Math.' and 'java.util.List.': a name that is no variable and that names a type.
        // A variable hides a type of the same name, so the variable is looked for first.
        String typeName = qualifiedName(scope);
        if (typeName != null && !startsWithAValue(scope)) {
            SymbolReference<ResolvedTypeDeclaration> type = JavaParserFactory.getContext(scope, typeSolver).solveType(typeName);
            if (type.isSolved() && type.getCorrespondingDeclaration() instanceof ResolvedReferenceTypeDeclaration declaration) {
                return Optional.of(new Scope(null, declaration));
            }
        }
        return Optional.of(new Scope(scope.calculateResolvedType(), null));
    }

    /** Whether the first name of {@code a.b.c} is a variable, a parameter or a field. */
    private boolean startsWithAValue(Expression expression) {
        Expression first = expression;
        while (first instanceof FieldAccessExpr access) {
            first = access.getScope();
        }
        try {
            return JavaParserFacade.get(typeSolver).solve((NameExpr) first).isSolved();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** {@code Math} or {@code java.util.List} as text, or null if the expression is not a plain name. */
    static String qualifiedName(Expression expression) {
        if (expression instanceof NameExpr name) {
            return name.getNameAsString();
        }
        if (expression instanceof FieldAccessExpr access) {
            String qualifier = qualifiedName(access.getScope());
            return qualifier == null ? null : qualifier + "." + access.getNameAsString();
        }
        return null;
    }
}
