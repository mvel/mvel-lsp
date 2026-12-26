package org.mvel3.completion;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import com.github.javaparser.ast.AccessSpecifier;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.NodeList;
import com.github.javaparser.ast.body.BodyDeclaration;
import com.github.javaparser.ast.body.CallableDeclaration;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.EnumConstantDeclaration;
import com.github.javaparser.ast.body.EnumDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.InitializerDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.body.RecordDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.BinaryExpr;
import com.github.javaparser.ast.expr.ConditionalExpr;
import com.github.javaparser.ast.expr.EnclosedExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.InstanceOfExpr;
import com.github.javaparser.ast.expr.LambdaExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.ObjectCreationExpr;
import com.github.javaparser.ast.expr.PatternExpr;
import com.github.javaparser.ast.expr.SimpleName;
import com.github.javaparser.ast.expr.TypePatternExpr;
import com.github.javaparser.ast.expr.UnaryExpr;
import com.github.javaparser.ast.expr.VariableDeclarationExpr;
import com.github.javaparser.ast.nodeTypes.NodeWithStatements;
import com.github.javaparser.ast.stmt.BlockStmt;
import com.github.javaparser.ast.stmt.BreakStmt;
import com.github.javaparser.ast.stmt.CatchClause;
import com.github.javaparser.ast.stmt.ContinueStmt;
import com.github.javaparser.ast.stmt.ExpressionStmt;
import com.github.javaparser.ast.stmt.ForEachStmt;
import com.github.javaparser.ast.stmt.ForStmt;
import com.github.javaparser.ast.stmt.IfStmt;
import com.github.javaparser.ast.stmt.ReturnStmt;
import com.github.javaparser.ast.stmt.Statement;
import com.github.javaparser.ast.stmt.SwitchEntry;
import com.github.javaparser.ast.stmt.ThrowStmt;
import com.github.javaparser.ast.stmt.TryStmt;
import com.github.javaparser.ast.stmt.WhileStmt;
import com.github.javaparser.ast.type.Type;
import com.github.javaparser.resolution.TypeSolver;
import com.github.javaparser.resolution.declarations.ResolvedFieldDeclaration;
import com.github.javaparser.resolution.declarations.ResolvedMethodDeclaration;
import com.github.javaparser.resolution.types.ResolvedReferenceType;
import org.eclipse.lsp4j.CompletionItem;
import org.eclipse.lsp4j.CompletionItemKind;

/**
 * The names that can be used at a place without a qualifier: variables, parameters, patterns, and
 * the fields and methods of the types around the place.
 * <p>
 * They are collected from the inside out, so the nearest comes first, and a name that is declared
 * again hides the one further out.
 */
final class NamesInScope {

    /**
     * For how many variables a type is worked out that is not written down. Each takes the longer
     * the more statements there are; the nearest variables are the ones that are looked at.
     */
    private static final int MAX_INFERRED_TYPES = 20;

    private final TypeSolver typeSolver;
    private final Node place;
    /** The one name that is looked for, or null for all. */
    private final String wanted;
    private final Map<String, Found> byName = new LinkedHashMap<>();
    /** Whether something static is between the place and the type that is being looked at. */
    private boolean staticContext;
    private int inferredTypes;

    /**
     * A name and what declares it.
     *
     * @param typeText    the type of a variable or a field, the parameters and the result of a method; may be null
     * @param declaration the name where it is declared in the document, or null if it is inherited
     * @param inherited   the member that is inherited, or null
     */
    record Found(String name, CompletionItemKind kind, Supplier<String> typeText, SimpleName declaration, Member inherited) {

        /** That can take a while: the type of a {@code var} is worked out from its value. */
        String type() {
            return typeText.get();
        }
    }

    private NamesInScope(Node place, String wanted, TypeSolver typeSolver) {
        this.place = place;
        this.wanted = wanted;
        this.typeSolver = typeSolver;
    }

    /** @param place a node in a tree that JavaParser's symbol solver can work on */
    static List<CompletionItem> at(Node place, TypeSolver typeSolver) {
        List<CompletionItem> items = new ArrayList<>();
        for (Found found : new NamesInScope(place, null, typeSolver).collect()) {
            CompletionItem item = Mvel3CompletionHelper.createCompletionItem(found.name(), found.kind());
            item.setDetail(found.type());
            // the nearest first, and all of them before keywords and types
            item.setSortText("!1%05d".formatted(items.size()));
            if (found.inherited() != null) {
                found.inherited().describe(item);
            }
            items.add(item);
        }
        return items;
    }

    /** The variable or the field that a name stands for at a place. */
    static Optional<Found> find(Node place, String name, TypeSolver typeSolver) {
        return new NamesInScope(place, name, typeSolver).collect().stream().findFirst();
    }

    private Collection<Found> collect() {
        Node child = place;
        for (Node node = place.getParentNode().orElse(null); node != null; node = node.getParentNode().orElse(null)) {
            declaredBy(node, child);
            child = node;
        }
        return byName.values();
    }

    /** Adds what a node declares for one of its children, the one that the place is in. */
    private void declaredBy(Node node, Node child) {
        if (node instanceof NodeWithStatements<?> block) {
            precedingStatements(block.getStatements(), child);
        }
        if (node instanceof VariableDeclarationExpr declaration) {
            declarators(declaration.getVariables(), child);
        } else if (node instanceof BinaryExpr binary && child == binary.getRight()) {
            if (binary.getOperator() == BinaryExpr.Operator.AND) {
                patterns(binary.getLeft(), true);
            } else if (binary.getOperator() == BinaryExpr.Operator.OR) {
                patterns(binary.getLeft(), false);
            }
        } else if (node instanceof ConditionalExpr conditional && child != conditional.getCondition()) {
            patterns(conditional.getCondition(), child == conditional.getThenExpr());
        } else if (node instanceof IfStmt ifStatement && child != ifStatement.getCondition()) {
            patterns(ifStatement.getCondition(), child == ifStatement.getThenStmt());
        } else if (node instanceof WhileStmt whileStatement && child == whileStatement.getBody()) {
            patterns(whileStatement.getCondition(), true);
        } else if (node instanceof ForStmt forStatement) {
            forStatement.getInitialization().stream().filter(expression -> expression != child).forEach(this::declaration);
        } else if (node instanceof ForEachStmt forEach && child == forEach.getBody()) {
            declaration(forEach.getVariable());
        } else if (node instanceof TryStmt tryStatement) {
            if (child == tryStatement.getTryBlock() || tryStatement.getResources().contains(child)) {
                for (Expression resource : tryStatement.getResources()) {
                    if (resource == child) {
                        break;
                    }
                    declaration(resource);
                }
            }
        } else if (node instanceof CatchClause catchClause) {
            parameters(new NodeList<>(), catchClause.getParameter());
        } else if (node instanceof SwitchEntry entry) {
            entry.getLabels().stream().filter(label -> label != child).forEach(this::patternVariables);
        } else if (node instanceof LambdaExpr lambda) {
            parameters(lambda.getParameters(), null);
        } else if (node instanceof CallableDeclaration<?> callable) {
            parameters(callable.getParameters(), null);
            staticContext |= callable.isStatic();
        } else if (node instanceof InitializerDeclaration initializer) {
            staticContext |= initializer.isStatic();
        } else if (node instanceof FieldDeclaration field) {
            staticContext |= field.isStatic();
        } else if (node instanceof ObjectCreationExpr creation) {
            creation.getAnonymousClassBody().filter(body -> body.contains(child)).ifPresent(this::members);
        } else if (node instanceof TypeDeclaration<?> type) {
            type(type);
        }
    }

    // ---- variables ------------------------------------------------------------------------------

    private void precedingStatements(NodeList<Statement> statements, Node child) {
        int end = indexOf(statements, child);
        for (int i = end - 1; i >= 0; i--) {
            Statement statement = statements.get(i);
            if (statement instanceof ExpressionStmt expression) {
                declaration(expression.getExpression());
            } else if (statement instanceof IfStmt guard && !guard.hasElseBranch() && endsAbruptly(guard.getThenStmt())) {
                patterns(guard.getCondition(), false); // if (!(a instanceof B b)) return;
            }
        }
    }

    /** Not {@code List.indexOf}, which finds an equal statement: the same one may be there twice. */
    private static int indexOf(NodeList<? extends Node> nodes, Node node) {
        for (int i = 0; i < nodes.size(); i++) {
            if (nodes.get(i) == node) {
                return i;
            }
        }
        return 0;
    }

    private static boolean endsAbruptly(Statement statement) {
        if (statement instanceof BlockStmt block) {
            return block.getStatements().getLast().map(NamesInScope::endsAbruptly).orElse(false);
        }
        return statement instanceof ReturnStmt || statement instanceof ThrowStmt
                || statement instanceof BreakStmt || statement instanceof ContinueStmt;
    }

    private void declaration(Expression expression) {
        if (expression instanceof VariableDeclarationExpr declaration) {
            declarators(declaration.getVariables(), null);
        }
    }

    /** The variables of one declaration, up to the one that the place is in. */
    private void declarators(NodeList<VariableDeclarator> declarators, Node child) {
        int end = child == null ? declarators.size() : indexOf(declarators, child);
        for (int i = end - 1; i >= 0; i--) {
            variable(declarators.get(i).getName(), declarators.get(i).getType());
        }
    }

    private void parameters(NodeList<Parameter> parameters, Parameter single) {
        parameters.forEach(parameter -> variable(parameter.getName(), parameter.getType()));
        if (single != null) {
            variable(single.getName(), single.getType());
        }
    }

    private void variable(SimpleName name, Type type) {
        String text = name.getIdentifier();
        add(text, CompletionItemKind.Variable, () -> typeOf(text, type), name, null);
    }

    /** Whether a name is one that the document has and that can be used: {@code _} cannot. */
    private static boolean isWritten(String name) {
        return !name.equals("_") && !name.startsWith("__") && !SemanticAnalyzer.isMarker(name);
    }

    /** The type as it is declared, or as it follows from the value for {@code var} and in a lambda. */
    private String typeOf(String name, Type declared) {
        if (!declared.isVarType() && !declared.isUnknownType()) {
            return MemberItems.withoutPackages(declared.asString());
        }
        if (++inferredTypes > MAX_INFERRED_TYPES) {
            return null;
        }
        try {
            NameExpr expression = new NameExpr(name);
            Node parent = place;
            while (parent.getParentNode().isPresent() && (parent instanceof SimpleName || parent instanceof NameExpr || parent == place)) {
                parent = parent.getParentNode().get();
            }
            expression.setParentNode(parent);
            return MemberItems.describe(ResolvedTypes.valueType(expression.calculateResolvedType(), typeSolver));
        } catch (RuntimeException | StackOverflowError e) {
            return null; // the name is there, whatever its type is
        }
    }

    // ---- patterns -------------------------------------------------------------------------------

    /** The pattern variables that are bound when a condition is true, or when it is false. */
    private void patterns(Expression condition, boolean whenTrue) {
        if (condition instanceof EnclosedExpr enclosed) {
            patterns(enclosed.getInner(), whenTrue);
        } else if (condition instanceof UnaryExpr unary && unary.getOperator() == UnaryExpr.Operator.LOGICAL_COMPLEMENT) {
            patterns(unary.getExpression(), !whenTrue);
        } else if (condition instanceof BinaryExpr binary
                && binary.getOperator() == (whenTrue ? BinaryExpr.Operator.AND : BinaryExpr.Operator.OR)) {
            patterns(binary.getLeft(), whenTrue);
            patterns(binary.getRight(), whenTrue);
        } else if (condition instanceof InstanceOfExpr instanceOf && whenTrue) {
            instanceOf.getPattern().ifPresent(this::patternVariables);
        }
    }

    private void patternVariables(Expression pattern) {
        if (pattern instanceof PatternExpr) {
            pattern.findAll(TypePatternExpr.class).forEach(type -> variable(type.getName(), type.getType()));
        }
    }

    // ---- members --------------------------------------------------------------------------------

    private void type(TypeDeclaration<?> type) {
        if (type instanceof RecordDeclaration record && !staticContext) {
            record.getParameters().forEach(component -> add(component.getNameAsString(), CompletionItemKind.Field,
                    () -> MemberItems.withoutPackages(component.getType().asString()), component.getName(), null));
        }
        if (type instanceof EnumDeclaration enumeration) {
            for (EnumConstantDeclaration constant : enumeration.getEntries()) {
                add(constant.getNameAsString(), CompletionItemKind.EnumMember, enumeration::getNameAsString, constant.getName(), null);
            }
        }
        members(type.getMembers());
        if (type instanceof ClassOrInterfaceDeclaration) {
            inheritedMembers(type);
        }
        // what is around a static type is not around an instance of it
        staticContext |= type.isStatic() || type instanceof RecordDeclaration || type instanceof EnumDeclaration
                || (type instanceof ClassOrInterfaceDeclaration declaration && declaration.isInterface());
    }

    private void members(NodeList<BodyDeclaration<?>> members) {
        for (BodyDeclaration<?> member : members) {
            if (member instanceof FieldDeclaration field && (field.isStatic() || !staticContext)) {
                for (VariableDeclarator declarator : field.getVariables()) {
                    if (!declarator.isAncestorOf(place)) {
                        add(declarator.getNameAsString(), CompletionItemKind.Field,
                                () -> MemberItems.withoutPackages(declarator.getType().asString()), declarator.getName(), null);
                    }
                }
            } else if (member instanceof MethodDeclaration method && (method.isStatic() || !staticContext)) {
                add(method.getNameAsString(), CompletionItemKind.Method, () -> method.getParameters().stream()
                        .map(parameter -> MemberItems.withoutPackages(parameter.getType().asString()))
                        .collect(Collectors.joining(", ", "(", ") : "))
                        + MemberItems.withoutPackages(method.getType().asString()), method.getName(), null);
            }
        }
    }

    private void inheritedMembers(TypeDeclaration<?> type) {
        List<ResolvedReferenceType> ancestors;
        try {
            ancestors = type.resolve().getAllAncestors();
        } catch (RuntimeException e) {
            return; // it extends something that is not known here
        }
        for (ResolvedReferenceType ancestor : ancestors) {
            if (ancestor.isJavaLangObject()) {
                continue; // in every class, and hardly ever called without a value
            }
            try {
                for (ResolvedFieldDeclaration field : ancestor.getDeclaredFields()) {
                    if (isInherited(field.accessSpecifier()) && (field.isStatic() || !staticContext)) {
                        add(field.getName(), CompletionItemKind.Field, () -> MemberItems.describe(ancestor, field), null, Member.of(field));
                    }
                }
                for (ResolvedMethodDeclaration method : ancestor.getDeclaredMethods().stream().map(used -> used.getDeclaration()).toList()) {
                    if ((isInherited(method.accessSpecifier()) || method.declaringType().isInterface())
                            && (method.isStatic() || !staticContext)) {
                        add(method.getName(), CompletionItemKind.Method, () -> MemberItems.describe(ancestor, method), null, Member.of(method));
                    }
                }
            } catch (RuntimeException e) {
                // a member of a type that is not known; the other ancestors can still be listed
            }
        }
    }

    private static boolean isInherited(AccessSpecifier access) {
        return access == AccessSpecifier.PUBLIC || access == AccessSpecifier.PROTECTED;
    }

    // ---- what is found --------------------------------------------------------------------------

    private void add(String name, CompletionItemKind kind, Supplier<String> type, SimpleName declaration, Member inherited) {
        if (!isWritten(name) || name.contains("$") || byName.containsKey(name) || (wanted != null && (!wanted.equals(name) || kind == CompletionItemKind.Method))) {
            return;
        }
        byName.put(name, new Found(name, kind, type, declaration, inherited));
    }
}
