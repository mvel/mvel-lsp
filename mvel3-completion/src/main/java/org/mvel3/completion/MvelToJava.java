package org.mvel3.completion;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.ImportDeclaration;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.BodyDeclaration;
import com.github.javaparser.ast.body.CallableDeclaration;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.type.VarType;
import com.github.javaparser.ast.stmt.CatchClause;
import com.github.javaparser.ast.expr.TypePatternExpr;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.ArrayAccessExpr;
import com.github.javaparser.ast.expr.AssignExpr;
import com.github.javaparser.ast.expr.BinaryExpr;
import com.github.javaparser.ast.expr.CastExpr;
import com.github.javaparser.ast.expr.ClassExpr;
import com.github.javaparser.ast.expr.ConditionalExpr;
import com.github.javaparser.ast.expr.EnclosedExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.FieldAccessExpr;
import com.github.javaparser.ast.expr.InstanceOfExpr;
import com.github.javaparser.ast.expr.LambdaExpr;
import com.github.javaparser.ast.expr.LiteralExpr;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.ThisExpr;
import com.github.javaparser.ast.expr.UnaryExpr;
import com.github.javaparser.ast.expr.VariableDeclarationExpr;
import com.github.javaparser.ast.stmt.BlockStmt;
import com.github.javaparser.ast.stmt.EmptyStmt;
import com.github.javaparser.ast.stmt.ExpressionStmt;
import com.github.javaparser.ast.stmt.Statement;
import com.github.javaparser.ast.type.Type;
import com.github.javaparser.resolution.MethodUsage;
import com.github.javaparser.resolution.TypeSolver;
import com.github.javaparser.resolution.declarations.ResolvedMethodDeclaration;
import com.github.javaparser.symbolsolver.JavaSymbolSolver;
import org.mvel3.ClassManager;
import org.mvel3.CompilerParameters;
import org.mvel3.ContentType;
import org.mvel3.ContextType;
import org.mvel3.MVELBuilder;
import org.mvel3.MVELCompilationException;
import org.mvel3.parser.MvelParser;
import org.mvel3.parser.ast.expr.DrlNameExpr;
import org.mvel3.parser.ast.expr.BareSuffixExpr;
import org.mvel3.parser.ast.expr.HashTagExpr;
import org.mvel3.transpiler.MVELToJavaRewriter;
import org.mvel3.transpiler.context.Declaration;
import org.mvel3.transpiler.context.TranspilerContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Makes Java of a document with the rewriter of MVEL's compiler.
 * <p>
 * The rewriter gives up at the first thing that it cannot make sense of, and what it could not make
 * sense of may be fine: an operator that the application registers. So each statement of a method
 * is rewritten by itself, and one that cannot be is left out. The names that such a statement
 * declares are remembered, because it is not a mistake that they are missing then.
 */
final class MvelToJava {

    private static final Logger logger = LoggerFactory.getLogger(MvelToJava.class);

    /** The rewriter names these where the document has a {@code 1.5B} or a {@code 10I}. */
    private static final List<String> TYPES_OF_LITERALS =
            List.of("java.math.BigDecimal", "java.math.BigInteger", "java.math.MathContext");

    /**
     * To find out what a name is, JavaParser goes through the statements before it, so a very long
     * method takes very long. After this time the rest of it is left out.
     */
    private static final long MAX_NANOS = TimeUnit.SECONDS.toNanos(3);

    private final CompilationUnit unit;
    /** The unit before it was rewritten. */
    private CompilationUnit original;
    private final Positions positions;
    private final BooleanSupplier wanted;
    private final TranspilerContext<?, ?, ?> context;
    /** Where the rewriter looks for a method that is called without a scope; it knows only of static imports. */
    private final Map<String, Set<ResolvedMethodDeclaration>> methodsWithoutScope;
    private final Map<String, Set<ResolvedMethodDeclaration>> staticMethods;

    /** The statements of all bodies by number; a statement can become several. */
    private final List<List<Statement>> statements = new ArrayList<>();
    private final List<Set<String>> namesDeclaredIn = new ArrayList<>();
    private final Set<Integer> leftOut = new HashSet<>();
    /** Names that may be declared by a statement that was left out. */
    private final Set<String> namesOfWhatIsLeftOut = new HashSet<>();
    /** Where a unit ({@code 10km}) or a tag ({@code 5#EUR}) stands; the application says what they are. */
    private final Set<Integer> namesFromTheApplication = new HashSet<>();
    private final Map<Integer, String> unknownMethods = new HashMap<>();
    private final List<int[]> valuesOnTheirOwn = new ArrayList<>();
    private final long start = System.nanoTime();
    private boolean fieldLeftOut;
    /** Whether something inside a statement was left out, because MVEL refuses it. */
    private boolean partLeftOut;
    private final List<Refused> refused = new ArrayList<>();

    /** Something that MVEL refuses, by its place. */
    record Refused(int start, int end, String message) {
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    MvelToJava(CompilationUnit unit, Positions positions, TypeSolver typeSolver, BooleanSupplier wanted) {
        this.unit = unit;
        this.positions = positions;
        this.wanted = wanted;

        JavaSymbolSolver symbolSolver = new JavaSymbolSolver(typeSolver);
        MvelParser parser = MvelParser.Factory.get(new ParserConfiguration().setSymbolResolver(symbolSolver));
        // no root object: a name is a variable, and not a property of something
        CompilerParameters parameters = new CompilerParameters(ContextType.MAP, MvelToJava.class.getClassLoader(),
                new ClassManager(), Set.of(), staticImportsOf(unit, typeSolver), org.mvel3.Type.OBJECT, Declaration.of("__context", Map.class),
                List.of(), MVELBuilder.VOID_DECLARATION, ContentType.BLOCK, "", "Generated__", "eval", null, null,
                Set.of(), KnownOperators.registry(), null, null);
        context = new TranspilerContext(parser, typeSolver, parameters);
        context.setUnit(unit);
        // it is only asked for its supertypes, and what they have is added for each class
        context.setClassDeclaration(new ClassOrInterfaceDeclaration());
        KnownOperators.classNames().forEach(unit::addImport);
        TYPES_OF_LITERALS.forEach(unit::addImport);
        symbolSolver.inject(unit);
        methodsWithoutScope = context.getResolvedStaticMethods();
        staticMethods = Map.copyOf(methodsWithoutScope);
    }

    /** What the rewriter looks for a method without a scope in. It gives up if one of them is not found. */
    private static Set<String> staticImportsOf(CompilationUnit unit, TypeSolver typeSolver) {
        Set<String> imports = new LinkedHashSet<>();
        for (ImportDeclaration imported : unit.getImports()) {
            String name = imported.getNameAsString();
            String type = imported.isAsterisk() ? name : name.substring(0, Math.max(0, name.lastIndexOf('.')));
            if (imported.isStatic() && typeSolver.tryToSolveType(type).isSolved()) {
                imports.add(imported.isAsterisk() ? name + ".*" : name);
            }
        }
        return imports;
    }

    /** Rewrites everything; false if the result is not wanted anymore. */
    boolean rewrite() {
        unit.walk(node -> {
            if (node instanceof BareSuffixExpr suffix) {
                fromTheApplication(suffix.getUnitName());
            } else if (node instanceof HashTagExpr tag) {
                fromTheApplication(tag.getTag());
            }
        });
        numberStatements();
        original = unit.clone();
        original.getTypes().forEach(type -> type.setParentNode(original));

        for (TypeDeclaration<?> type : typesOf(unit)) {
            showMethodsAround(type);
            for (BodyDeclaration<?> member : type.getMembers()) {
                if (!wanted.getAsBoolean()) {
                    return false;
                }
                if (member instanceof FieldDeclaration field) {
                    rewriteField(field);
                } else {
                    BlockStmt body = bodyOf(member);
                    if (body != null && !rewriteBody(member, body)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private void numberStatements() {
        for (TypeDeclaration<?> type : typesOf(unit)) {
            for (BodyDeclaration<?> member : type.getMembers()) {
                BlockStmt body = bodyOf(member);
                if (body != null) {
                    for (Statement statement : body.getStatements()) {
                        statement.setData(MarkedJava.STATEMENT, statements.size());
                        statements.add(List.of(statement));
                        namesDeclaredIn.add(namesDeclaredBy(statement));
                    }
                }
            }
        }
    }

    private void showMethodsAround(TypeDeclaration<?> type) {
        methodsWithoutScope.clear();
        staticMethods.forEach((name, methods) -> methodsWithoutScope.put(name, new HashSet<>(methods)));
        for (Node outer = type; outer != null; outer = outer.getParentNode().orElse(null)) {
            if (outer instanceof TypeDeclaration<?> around) {
                try {
                    around.resolve().getAllMethods().stream().map(MethodUsage::getDeclaration).forEach(method ->
                            methodsWithoutScope.computeIfAbsent(method.getName(), name -> new HashSet<>()).add(method));
                } catch (RuntimeException e) {
                    logger.debug("A supertype is not known", e);
                }
            }
        }
    }

    private void fromTheApplication(Node name) {
        Integer offset = SourceNames.offsetOf(name);
        if (offset != null) {
            namesFromTheApplication.add(offset);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static List<TypeDeclaration<?>> typesOf(CompilationUnit unit) {
        return (List) unit.findAll(TypeDeclaration.class);
    }

    private static BlockStmt bodyOf(BodyDeclaration<?> member) {
        if (member instanceof MethodDeclaration method) {
            return method.getBody().orElse(null);
        }
        if (member instanceof com.github.javaparser.ast.body.ConstructorDeclaration constructor) {
            return constructor.getBody();
        }
        if (member instanceof com.github.javaparser.ast.body.CompactConstructorDeclaration constructor) {
            return constructor.getBody();
        }
        if (member instanceof com.github.javaparser.ast.body.InitializerDeclaration initializer) {
            return initializer.getBody();
        }
        return null;
    }

    private void rewriteField(FieldDeclaration field) {
        FieldDeclaration written = field.clone();
        try {
            new MVELToJavaRewriter(context).rewriteChildren(new Only(field));
        } catch (RuntimeException | StackOverflowError e) {
            logger.debug("A field is not checked", e);
            if (e instanceof MVELCompilationException refusal) {
                written.setParentNode(field.getParentNode().orElse(null));
                refuse(written, refusal);
            }
            fieldLeftOut = true;
            field.getVariables().forEach(variable -> {
                namesOfWhatIsLeftOut.add(variable.getNameAsString());
                variable.removeInitializer();
            });
        }
    }

    private boolean rewriteBody(BodyDeclaration<?> member, BlockStmt body) {
        MVELToJavaRewriter rewriter = new MVELToJavaRewriter(context);
        declareWhatIsAround(member, rewriter);

        int index = 0;
        for (Statement statement : new ArrayList<>(body.getStatements())) {
            if (!wanted.getAsBoolean()) {
                return false;
            }
            int number = statement.getData(MarkedJava.STATEMENT);
            if (System.nanoTime() - start > MAX_NANOS) {
                leaveOut(number);
                index++;
                continue;
            }
            int before = body.getStatements().size();
            boolean rewritten = rewrite(statement, number, body, index, rewriter);
            // it can have been replaced, by one statement or by several
            int after = index + 1 + body.getStatements().size() - before;
            List<Statement> parts = new ArrayList<>(body.getStatements().subList(index, after));
            parts.forEach(part -> part.setData(MarkedJava.STATEMENT, number));
            statements.set(number, parts);
            if (!rewritten) {
                leaveOut(number);
            }
            index = after;
        }
        body.findAll(ExpressionStmt.class).forEach(this::giveAValueAName);
        return true;
    }

    /**
     * Rewrites a statement of a body. What MVEL refuses in it is reported and left out, so that the
     * rest of the statement, which can be a long block, is still checked.
     */
    private boolean rewrite(Statement statement, int number, BlockStmt body, int index, MVELToJavaRewriter rewriter) {
        Set<String> declared = new HashSet<>(rewriter.getDeclaredVars());
        int size = body.getStatements().size();
        Throwable failure = rewrite(statement, rewriter);
        Statement written = null;
        while (failure instanceof MVELCompilationException refusal) {
            if (written == null) {
                written = original.findFirst(Statement.class, node -> node.containsData(MarkedJava.STATEMENT)
                        && node.getData(MarkedJava.STATEMENT) == number).orElseThrow().clone();
            }
            // the rewriter may have put a declaration before it
            while (body.getStatements().size() > size) {
                body.getStatements().remove(index);
            }
            body.getStatements().set(index, written);
            rewriter.getDeclaredVars().retainAll(declared);
            Statement part = refuse(written, refusal);
            if (part == null || System.nanoTime() - start > MAX_NANOS || !wanted.getAsBoolean()) {
                return false;
            }
            namesOfWhatIsLeftOut.addAll(namesDeclaredBy(part));
            part.replace(new EmptyStmt());
            partLeftOut = true;

            Statement again = written.clone();
            body.getStatements().set(index, again);
            failure = rewrite(again, rewriter);
        }
        if (failure != null) {
            unknownMethodOf(body.getStatement(index + body.getStatements().size() - size), failure);
        }
        return failure == null;
    }

    /**
     * Remembers what MVEL refuses.
     *
     * @param written a statement or a field that is not rewritten, at its place in the unit
     * @return the statement in it that can be left out so that MVEL gets further, or null
     */
    private Statement refuse(Node written, MVELCompilationException refusal) {
        Refusals.Refusal found = Refusals.find(written, refusal).orElse(null);
        int[] place = found == null ? null : MarkedJava.rangeOfAllIn(found.expression(), positions);
        if (place == null) {
            return null;
        }
        refused.add(new Refused(place[0], place[1], found.message()));
        Statement part = Refusals.statementToLeaveOut(found.expression());
        return part == written || part != null && !written.isAncestorOf(part) ? null : part;
    }

    /** Gives what the rewriter failed with, or null. */
    private Throwable rewrite(Statement statement, MVELToJavaRewriter rewriter) {
        // the rewriter does not see all declarations, and would declare such a variable again where it is assigned
        Set<String> onlyInside = namesInside(statement);
        onlyInside.removeAll(rewriter.getDeclaredVars());
        onlyInside.forEach(name -> declare(new VarType(), name, rewriter));
        try {
            rewriter.rewriteChildren(new Only(statement));
            return null;
        } catch (RuntimeException | StackOverflowError e) {
            logger.debug("A statement is not checked", e);
            return e;
        } finally {
            rewriter.getDeclaredVars().removeAll(onlyInside);
            if (statement instanceof ExpressionStmt expression && expression.getExpression() instanceof VariableDeclarationExpr declaration) {
                declaration.getVariables().forEach(variable -> declare(variable.getType(), variable.getNameAsString(), rewriter));
            }
        }
    }

    /** The variables that a statement declares for something in it: in the head of a loop, in a pattern, in a {@code catch}. */
    private static Set<String> namesInside(Statement statement) {
        Set<String> names = new HashSet<>();
        statement.walk(node -> {
            if (node instanceof CatchClause clause) {
                names.add(clause.getParameter().getNameAsString());
            } else if (node instanceof TypePatternExpr pattern) {
                names.add(pattern.getNameAsString());
            } else if (node instanceof VariableDeclarationExpr declaration
                    && !(declaration.getParentNode().orElse(null) instanceof ExpressionStmt)) {
                declaration.getVariables().forEach(variable -> names.add(variable.getNameAsString()));
            }
        });
        return names;
    }

    /**
     * An assignment to a name that the rewriter has not seen declares it. It sees the statements, so
     * it is shown the parameters and the fields.
     */
    private static void declareWhatIsAround(BodyDeclaration<?> member, MVELToJavaRewriter rewriter) {
        for (Node outer = member.getParentNode().orElse(null); outer != null; outer = outer.getParentNode().orElse(null)) {
            if (outer instanceof TypeDeclaration<?> type) {
                type.getFields().forEach(field -> field.getVariables()
                        .forEach(variable -> declare(variable.getType(), variable.getNameAsString(), rewriter)));
            }
        }
        if (member instanceof CallableDeclaration<?> callable) {
            for (Parameter parameter : callable.getParameters()) {
                declare(parameter.getType(), parameter.getNameAsString(), rewriter);
            }
        }
    }

    private static void declare(Type type, String name, MVELToJavaRewriter rewriter) {
        rewriter.rewriteChildren(new Only(new VariableDeclarationExpr(type.clone(), name)));
    }

    private static Set<String> namesDeclaredBy(Statement statement) {
        Set<String> names = new HashSet<>();
        statement.walk(node -> {
            if (node instanceof VariableDeclarator variable) {
                names.add(variable.getNameAsString());
            } else if (node instanceof AssignExpr assignment && assignment.getTarget() instanceof NameExpr target) {
                names.add(target.getNameAsString());
            }
        });
        return names;
    }

    /** The rewriter stops at a call without a scope if there is no such method. */
    private void unknownMethodOf(Statement statement, Throwable e) {
        String message = String.valueOf(e.getMessage());
        if (!message.startsWith("No method candidates were found")) {
            return;
        }
        for (MethodCallExpr call : statement.findAll(MethodCallExpr.class)) {
            Integer offset = SourceNames.offsetOf(call.getName());
            if (offset != null && call.getScope().isEmpty() && !namesFromTheApplication.contains(offset)
                    && original.findFirst(MethodDeclaration.class, method -> method.getName().equals(call.getName())).isEmpty()
                    && message.contains("'" + call.getNameAsString() + "'")) {
                unknownMethods.put(offset, call.getNameAsString());
                return;
            }
        }
    }

    /**
     * Java has no {@code patient.address;} and says no more than that about it. As the value of a
     * variable it is checked like any other.
     */
    private void giveAValueAName(ExpressionStmt statement) {
        if (!(statement.getParentNode().orElse(null) instanceof BlockStmt) || !isValue(statement.getExpression())) {
            return;
        }
        Expression value = statement.getExpression();
        int[] range = MarkedJava.rangeOf(value, positions);
        if (range != null) {
            valuesOnTheirOwn.add(range);
        }
        VariableDeclarator variable = new VariableDeclarator(
                new com.github.javaparser.ast.type.ClassOrInterfaceType(null, "Object"), "__value" + valuesOnTheirOwn.size(), value);
        statement.setExpression(new VariableDeclarationExpr(variable));
    }

    private static boolean isValue(Expression expression) {
        if (expression instanceof UnaryExpr unary) {
            return switch (unary.getOperator()) {
                case PREFIX_INCREMENT, PREFIX_DECREMENT, POSTFIX_INCREMENT, POSTFIX_DECREMENT -> false;
                default -> true;
            };
        }
        return expression instanceof NameExpr || expression instanceof FieldAccessExpr || expression instanceof BinaryExpr
                || expression instanceof LiteralExpr || expression instanceof EnclosedExpr || expression instanceof ArrayAccessExpr
                || expression instanceof ConditionalExpr || expression instanceof CastExpr || expression instanceof InstanceOfExpr
                || expression instanceof ThisExpr || expression instanceof ClassExpr;
    }

    /** Takes a statement out of the generated Java. */
    void leaveOut(int number) {
        if (leftOut.add(number)) {
            namesOfWhatIsLeftOut.addAll(namesDeclaredIn.get(number));
            statements.get(number).forEach(part -> part.replace(new EmptyStmt()));
        }
    }

    /** Takes the statements out of the untouched document that only MVEL has, and gives their places. */
    List<int[]> leaveOutWhatOnlyMvelHas() {
        List<int[]> places = new ArrayList<>();
        for (Statement statement : original.findAll(Statement.class)) {
            boolean onlyMvel = statement.findFirst(Node.class, node -> isOnlyInMvel(node)
                    && innermostStatementOf(node) == statement).isPresent();
            if (onlyMvel) {
                int[] place = MarkedJava.rangeOfAllIn(statement, positions);
                if (place != null) {
                    places.add(place);
                }
                statement.replace(new EmptyStmt());
            }
        }
        return places;
    }

    /** A lambda with a block, by its place, and the start of the statement that it is in. */
    record LambdaPlace(int start, int end, int startOfStatement) {
    }

    List<LambdaPlace> lambdasWithABlock() {
        List<LambdaPlace> places = new ArrayList<>();
        for (LambdaExpr lambda : original.findAll(LambdaExpr.class, lambda -> lambda.getBody() instanceof BlockStmt)) {
            Node statement = innermostStatementOf(lambda);
            int[] outer = statement == null ? null : MarkedJava.rangeOf(statement, positions);
            int[] place = MarkedJava.rangeOf(lambda, positions);
            if (outer != null && place != null) {
                places.add(new LambdaPlace(place[0], place[1], outer[0]));
            }
        }
        return places;
    }

    /** MVEL also has a node of its own for a plain name. */
    private static boolean isOnlyInMvel(Node node) {
        return node.getClass().getName().startsWith("org.mvel3.") && !(node instanceof DrlNameExpr);
    }

    private static Node innermostStatementOf(Node node) {
        Node statement = node;
        while (statement != null && !(statement instanceof Statement)) {
            statement = statement.getParentNode().orElse(null);
        }
        return statement;
    }

    /** The document as Java, with nothing rewritten; a statement in it that is no Java can be left out by its number. */
    MarkedJava printOriginal(Set<Integer> without) {
        for (Statement statement : original.findAll(Statement.class)) {
            if (statement.containsData(MarkedJava.STATEMENT) && without.contains(statement.getData(MarkedJava.STATEMENT))) {
                statement.replace(new EmptyStmt());
            }
        }
        return MarkedJava.of(original, positions);
    }

    /** The text that the unit was made from. */
    String text() {
        return positions.text();
    }

    /** Whether a class of the document can have members that are not known, from a supertype that is not found. */
    boolean isASupertypeUnknown() {
        return unit.findAll(ClassOrInterfaceDeclaration.class).stream().anyMatch(type -> {
            try {
                type.resolve().getAllAncestors();
                return false;
            } catch (RuntimeException e) {
                return true;
            }
        });
    }

    boolean isInAPackage() {
        return unit.getPackageDeclaration().isPresent();
    }

    MarkedJava print() {
        return MarkedJava.of(unit, positions);
    }

    boolean isAnythingLeftOut() {
        return fieldLeftOut || partLeftOut || !leftOut.isEmpty();
    }

    Set<String> namesOfWhatIsLeftOut() {
        return namesOfWhatIsLeftOut;
    }

    boolean isFromTheApplication(int offset) {
        return namesFromTheApplication.contains(offset);
    }

    /** What MVEL refuses. */
    List<Refused> refused() {
        return refused;
    }

    /** Names of methods that do not exist, by their place. */
    Map<Integer, String> unknownMethods() {
        return unknownMethods;
    }

    /** Where a value stands as a statement. */
    List<int[]> valuesOnTheirOwn() {
        return valuesOnTheirOwn;
    }

    /** The rewriter can only be asked to rewrite the children of a node; this is one with the child to rewrite. */
    private static final class Only extends BlockStmt {

        private final Node child;

        Only(Node child) {
            this.child = child;
        }

        @Override
        public List<Node> getChildNodes() {
            return child == null ? super.getChildNodes() : List.of(child);
        }
    }
}
