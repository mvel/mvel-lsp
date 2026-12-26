package org.mvel3.completion;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.ImportDeclaration;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.CompactConstructorDeclaration;
import com.github.javaparser.ast.body.ConstructorDeclaration;
import com.github.javaparser.ast.body.EnumConstantDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.body.RecordDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.AssignExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.FieldAccessExpr;
import com.github.javaparser.ast.expr.LambdaExpr;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.MethodReferenceExpr;
import com.github.javaparser.ast.expr.Name;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.ObjectCreationExpr;
import com.github.javaparser.ast.expr.SimpleName;
import com.github.javaparser.ast.expr.StringLiteralExpr;
import com.github.javaparser.ast.expr.SwitchExpr;
import com.github.javaparser.ast.expr.TypePatternExpr;
import com.github.javaparser.ast.stmt.ForEachStmt;
import com.github.javaparser.ast.stmt.SwitchEntry;
import com.github.javaparser.ast.stmt.SwitchStmt;
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import com.github.javaparser.ast.type.Type;
import com.github.javaparser.resolution.MethodUsage;
import com.github.javaparser.resolution.TypeSolver;
import com.github.javaparser.resolution.declarations.AssociableToAST;
import com.github.javaparser.resolution.declarations.ResolvedConstructorDeclaration;
import com.github.javaparser.resolution.declarations.ResolvedDeclaration;
import com.github.javaparser.resolution.declarations.ResolvedEnumConstantDeclaration;
import com.github.javaparser.resolution.declarations.ResolvedFieldDeclaration;
import com.github.javaparser.resolution.declarations.ResolvedMethodDeclaration;
import com.github.javaparser.resolution.declarations.ResolvedMethodLikeDeclaration;
import com.github.javaparser.resolution.declarations.ResolvedReferenceTypeDeclaration;
import com.github.javaparser.resolution.declarations.ResolvedTypeDeclaration;
import com.github.javaparser.resolution.declarations.ResolvedValueDeclaration;
import com.github.javaparser.resolution.model.SymbolReference;
import com.github.javaparser.resolution.model.typesystem.ReferenceTypeImpl;
import com.github.javaparser.resolution.types.ResolvedReferenceType;
import com.github.javaparser.resolution.types.ResolvedType;
import com.github.javaparser.symbolsolver.javaparsermodel.JavaParserFacade;
import com.github.javaparser.symbolsolver.javaparsermodel.JavaParserFactory;
import org.mvel3.parser.ast.expr.CompactWithExpression;
import org.mvel3.parser.ast.expr.ModifyStatement;
import org.mvel3.parser.ast.expr.WithStatement;

/** Works out what the names in the tree of a document stand for. */
final class Elements {

    private static final String OOPATH = "org.mvel3.oopath.OOPathRuntime";

    private final CompilationUnit unit;
    private final TypeSolver typeSolver;
    private final Documentation documentation;
    private final SemanticAnalyzer analyzer;
    /** What the variables hold, by the names that declare them. */
    private final Map<SimpleName, Optional<SemanticAnalyzer.Scope>> variables = new IdentityHashMap<>();

    Elements(CompilationUnit unit, SemanticAnalyzer analyzer, ProjectClasses project) {
        this.unit = unit;
        this.analyzer = analyzer;
        this.typeSolver = project.typeSolver();
        this.documentation = new Documentation(project);
    }

    /** @param name a node that {@link SourceNames} knows the place of */
    Optional<Element> of(Node name) {
        try {
            return find(name);
        } catch (RuntimeException | StackOverflowError e) {
            return Optional.empty(); // the code around it does not make sense yet
        }
    }

    private Optional<Element> find(Node name) {
        Node parent = name.getParentNode().orElse(null);
        if (name instanceof StringLiteralExpr step) {
            return ooPathStep(step);
        }
        if (name instanceof MethodReferenceExpr reference) {
            return scope(reference.getScope()).flatMap(scope -> methodNamed(scope, reference.getIdentifier(), List.of()));
        }
        if (name instanceof Name qualified) {
            return qualifiedName(qualified);
        }
        if (!(name instanceof SimpleName simple)) {
            return Optional.empty();
        }
        if (parent instanceof VariableDeclarator declarator) {
            return declarator.getParentNode().orElse(null) instanceof FieldDeclaration
                    ? Optional.of(field(typeAround(declarator), declarator.getType(), simple)) : Optional.of(variable(simple, () -> typeOf(declarator)));
        }
        if (parent instanceof Parameter parameter) {
            return Optional.of(parameter.getParentNode().orElse(null) instanceof RecordDeclaration
                    ? field(typeAround(parameter), parameter.getType(), simple) : variable(simple, () -> typeOf(parameter)));
        }
        if (parent instanceof TypePatternExpr pattern) {
            return Optional.of(variable(simple, () -> pattern.getType().asString()));
        }
        if (parent instanceof MethodDeclaration method) {
            return Optional.of(method(method.resolve(), null, null));
        }
        if (parent instanceof ConstructorDeclaration constructor) {
            return Optional.of(constructor(constructor.resolve()));
        }
        if (parent instanceof CompactConstructorDeclaration) {
            return Renaming.typeAround(parent).map(type -> type(type.resolve()));
        }
        if (parent instanceof EnumConstantDeclaration constant) {
            String type = typeAround(constant);
            return Optional.of(new Element(Element.Kind.FIELD, constant.getNameAsString(), () -> signature(type, type, constant.getNameAsString()), simple, null));
        }
        if (parent instanceof TypeDeclaration<?> type) {
            return Optional.of(type(type.resolve()));
        }
        if (parent instanceof ClassOrInterfaceType type) {
            return type(type);
        }
        if (parent instanceof NameExpr expression) {
            return name(expression);
        }
        if (parent instanceof FieldAccessExpr access) {
            return (startsWithVariable(access) ? Optional.<SemanticAnalyzer.Scope>empty() : scope(access)).filter(SemanticAnalyzer.Scope::isType).map(scope -> type(scope.type()))
                    .or(() -> scope(access.getScope()).flatMap(scope -> member(scope, access.getNameAsString(), isAssigned(access))));
        }
        if (parent instanceof MethodCallExpr call) {
            return call(call);
        }
        return Optional.empty();
    }

    // ---- names ----------------------------------------------------------------------------------

    private Optional<Element> name(NameExpr expression) {
        String name = expression.getNameAsString();
        Optional<Expression> target = targetAround(expression);
        if (target.isPresent()) {
            Optional<Element> property = scope(target.get()).flatMap(scope -> member(scope, name, isAssigned(expression)));
            if (property.isPresent()) {
                return property;
            }
        }
        if (expression.getParentNode().orElse(null) instanceof SwitchEntry entry && entry.getLabels().contains(expression)) {
            // the constant of an enum has no qualifier there
            Node choice = entry.getParentNode().orElse(null);
            Optional<Element> constant = Optional.ofNullable(choice instanceof SwitchStmt statement ? statement.getSelector()
                            : choice instanceof SwitchExpr value ? value.getSelector() : null)
                    .flatMap(this::scope).flatMap(scope -> member(scope, name, false)).filter(element -> element.kind() == Element.Kind.FIELD);
            if (constant.isPresent()) {
                return constant;
            }
        }
        Optional<NamesInScope.Found> found = NamesInScope.find(expression.getName(), name, typeSolver);
        if (found.isPresent()) {
            return found.map(this::declared);
        }
        return scope(expression).filter(SemanticAnalyzer.Scope::isType).map(scope -> type(scope.type()));
    }

    private Element declared(NamesInScope.Found found) {
        Supplier<String> type = () -> found.type() == null ? "?" : found.type();
        if (found.inherited() != null) {
            return new Element(Element.Kind.FIELD, found.name(), () -> signature(type.get(), found.inherited().type(), found.name()), null, found.inherited());
        }
        return switch (found.kind()) {
            case Field, EnumMember -> new Element(Element.Kind.FIELD, found.name(),
                    () -> signature(type.get(), typeAround(found.declaration()), found.name()), found.declaration(), null);
            default -> variable(found.declaration(), type);
        };
    }

    private static Element variable(SimpleName name, Supplier<String> typeText) {
        return new Element(Element.Kind.VARIABLE, name.getIdentifier(), () -> {
            String type;
            try {
                type = typeText.get();
            } catch (RuntimeException | StackOverflowError e) {
                type = null; // its value cannot be understood
            }
            return (type == null ? "" : MemberItems.withoutPackages(type) + " ") + name.getIdentifier();
        }, name, null);
    }

    private static Element field(String owner, Type type, SimpleName name) {
        return new Element(Element.Kind.FIELD, name.getIdentifier(),
                () -> signature(MemberItems.withoutPackages(type.asString()), owner, name.getIdentifier()), name, null);
    }

    private String typeOf(VariableDeclarator declarator) {
        if (!declarator.getType().isVarType()) {
            return declarator.getType().asString();
        }
        ResolvedType type = null;
        if (declarator.getInitializer().isPresent()) {
            type = valueType(declarator.getInitializer().get());
        } else if (declarator.getParentNode().flatMap(Node::getParentNode).orElse(null) instanceof ForEachStmt forEach) {
            type = ResolvedTypes.elementType(valueType(forEach.getIterable()), typeSolver).orElse(null);
        }
        return type == null ? null : MemberItems.describe(ResolvedTypes.valueType(type, typeSolver));
    }

    private String typeOf(Parameter parameter) {
        if (parameter.getType().isUnknownType() || parameter.getType().isVarType()) {
            if (parameter.getParentNode().orElse(null) instanceof LambdaExpr lambda) {
                // as a name in the body sees it
                return NamesInScope.find(lambda.getBody(), parameter.getNameAsString(), typeSolver)
                        .map(NamesInScope.Found::type).orElse(null);
            }
            return null;
        }
        return parameter.getType().asString() + (parameter.isVarArgs() ? "..." : "");
    }

    /** A name in an import, a package or an annotation. */
    private Optional<Element> qualifiedName(Name name) {
        Node top = name;
        while (top.getParentNode().orElse(null) instanceof Name qualified) {
            top = qualified;
        }
        String text = name.asString();
        if (top.getParentNode().orElse(null) instanceof ImportDeclaration imported) {
            if (imported.isStatic() && !imported.isAsterisk() && name == top && name.getQualifier().isPresent()) {
                return solved(name.getQualifier().get().asString())
                        .map(type -> new SemanticAnalyzer.Scope(null, type))
                        .flatMap(scope -> member(scope, name.getIdentifier(), false)
                                .or(() -> methodNamed(scope, name.getIdentifier(), List.of())));
            }
            return solved(text).map(this::type);
        }
        SymbolReference<ResolvedTypeDeclaration> type = JavaParserFactory.getContext(name, typeSolver).solveType(text);
        return type.isSolved() && type.getCorrespondingDeclaration() instanceof ResolvedReferenceTypeDeclaration declaration
                ? Optional.of(type(declaration)) : Optional.empty();
    }

    private Optional<ResolvedReferenceTypeDeclaration> solved(String qualifiedName) {
        SymbolReference<ResolvedReferenceTypeDeclaration> type = typeSolver.tryToSolveType(qualifiedName);
        return type.isSolved() ? Optional.of(type.getCorrespondingDeclaration()) : Optional.empty();
    }

    // ---- types ----------------------------------------------------------------------------------

    private Optional<Element> type(ClassOrInterfaceType type) {
        ResolvedType resolved = type.resolve();
        if (!resolved.isReferenceType()) {
            return Optional.empty(); // a type variable
        }
        if (type.getParentNode().orElse(null) instanceof ObjectCreationExpr creation && creation.getType() == type) {
            try {
                return Optional.of(constructor(creation.resolve()));
            } catch (RuntimeException e) {
                // no constructor takes these arguments: at least the type is known
            }
        }
        return resolved.asReferenceType().getTypeDeclaration().map(this::type);
    }

    private Element type(ResolvedReferenceTypeDeclaration type) {
        String kind = type.isInterface() ? "interface " : type.isEnum() ? "enum " : type.isRecord() ? "record " : "class ";
        List<String> parameters = type.getTypeParameters().stream().map(parameter -> parameter.getName()).toList();
        String signature = kind + type.getQualifiedName() + (parameters.isEmpty() ? "" : "<" + String.join(", ", parameters) + ">");
        SimpleName declaration = declarationOf(type);
        return new Element(Element.Kind.TYPE, type.getName(), () -> signature, declaration, declaration == null ? Member.of(type) : null);
    }

    // ---- members --------------------------------------------------------------------------------

    /** A property, a field or an enum constant: what follows a dot and has no parentheses. */
    private Optional<Element> member(SemanticAnalyzer.Scope scope, String name, boolean assigned) {
        ResolvedReferenceType owner = ownerOf(scope);
        if (owner == null) {
            return scope.valueType() != null && scope.valueType().isArray() && name.equals("length")
                    ? Optional.of(new Element(Element.Kind.FIELD, name, () -> "int length", null, null)) : Optional.empty();
        }
        ResolvedReferenceTypeDeclaration type = owner.getTypeDeclaration().orElseThrow();
        if (type.isEnum()) {
            for (ResolvedEnumConstantDeclaration constant : type.asEnum().getEnumConstants()) {
                if (constant.getName().equals(name)) {
                    SimpleName declaration = nameIn(constant);
                    return Optional.of(new Element(Element.Kind.FIELD, name, () -> signature(type.getName(), type.getQualifiedName(), name),
                            declaration, declaration == null ? new Member(type.getQualifiedName(), name, null) : null));
                }
            }
        }
        if (type.toAst().orElse(null) instanceof RecordDeclaration declaration && isInDocument(declaration)) {
            for (Parameter component : declaration.getParameters()) {
                if (component.getNameAsString().equals(name)) {
                    return Optional.of(field(type.getName(), component.getType(), component.getName()));
                }
            }
        }
        Optional<ResolvedFieldDeclaration> field = type.getAllFields().stream().filter(candidate -> candidate.getName().equals(name)).findFirst();
        if (field.isPresent() && nameIn(field.get()) != null) {
            return Optional.of(field(owner, field.get()));
        }
        if (!scope.isType()) {
            List<ResolvedMethodDeclaration> accessors = ResolvedTypes.accessibleMethods(owner, typeSolver).stream()
                    .filter(method -> name.equals(ResolvedTypes.propertyOf(method)))
                    // a setter for a property that is assigned, a getter for one that is read
                    .sorted(Comparator.comparing(method -> (method.getNumberOfParams() == 1) != assigned)).toList();
            if (!accessors.isEmpty()) {
                return Optional.of(method(accessors.get(0), owner, null));
            }
        }
        return field.map(found -> field(owner, found));
    }

    private Element field(ResolvedReferenceType owner, ResolvedFieldDeclaration field) {
        SimpleName declaration = nameIn(field);
        return new Element(Element.Kind.FIELD, field.getName(),
                () -> signature(MemberItems.describe(owner, field), field.declaringType().getQualifiedName(), field.getName()),
                declaration, declaration == null ? Member.of(field) : null);
    }

    private Optional<Element> call(MethodCallExpr call) {
        Optional<Expression> target = call.getScope().isPresent() ? Optional.empty() : targetAround(call);
        if (target.isPresent()) {
            Optional<Element> method = scope(target.get()).flatMap(scope -> methodNamed(scope, call.getNameAsString(), call.getArguments()));
            if (method.isPresent()) {
                return method;
            }
        }
        try {
            MethodUsage usage = JavaParserFacade.get(typeSolver).solveMethodAsUsage(call);
            return Optional.of(method(usage.getDeclaration(), null, usage));
        } catch (RuntimeException e) {
            // an argument is not known, or MVEL converts it: a method of that name is the next best answer
            Optional<Expression> scope = call.getScope();
            return scope.isPresent() ? scope(scope.get()).flatMap(found -> methodNamed(found, call.getNameAsString(), call.getArguments()))
                    : overloads(call).stream().findFirst().map(method -> method(method, null, null));
        }
    }

    private Optional<Element> methodNamed(SemanticAnalyzer.Scope scope, String name, List<? extends Node> arguments) {
        ResolvedReferenceType owner = ownerOf(scope);
        return owner == null ? Optional.empty() : methodsOf(owner, name).stream()
                .min(Comparator.comparing(method -> Math.abs(method.getNumberOfParams() - arguments.size())))
                .map(method -> method(method, owner, null));
    }

    private List<ResolvedMethodDeclaration> methodsOf(ResolvedReferenceType owner, String name) {
        List<ResolvedMethodDeclaration> methods = new ArrayList<>();
        for (ResolvedMethodDeclaration method : owner.getAllMethods()) {
            if (method.getName().equals(name)) {
                methods.add(method);
            }
        }
        return methods;
    }

    /** The methods that a call can mean by its name: all with that name, those of a superclass that are overridden once. */
    List<ResolvedMethodDeclaration> overloads(MethodCallExpr call) {
        Optional<SemanticAnalyzer.Scope> scope = call.getScope().isPresent()
                ? scope(call.getScope().get()) : targetAround(call).flatMap(this::scope);
        List<ResolvedMethodDeclaration> methods = new ArrayList<>();
        if (scope.isPresent() && ownerOf(scope.get()) != null) {
            methods.addAll(methodsOf(ownerOf(scope.get()), call.getNameAsString()));
            if (scope.get().isType()) {
                methods.removeIf(method -> !method.isStatic());
            }
        }
        if (methods.isEmpty() && call.getScope().isEmpty()) {
            for (Node node = call; node != null && methods.isEmpty(); node = node.getParentNode().orElse(null)) {
                if (node instanceof TypeDeclaration<?> type) {
                    methods.addAll(methodsOf(new ReferenceTypeImpl(type.resolve()), call.getNameAsString()));
                }
            }
        }
        return methods;
    }

    /** What the methods of a call are called on, to know what its type variables stand for; may be null. */
    ResolvedReferenceType ownerOf(MethodCallExpr call) {
        return call.getScope().flatMap(this::scope).map(this::ownerOf).orElse(null);
    }

    private ResolvedReferenceType ownerOf(SemanticAnalyzer.Scope scope) {
        if (scope.isType()) {
            return new ReferenceTypeImpl(scope.type());
        }
        ResolvedType value = ResolvedTypes.valueType(scope.valueType(), typeSolver);
        return value.isReferenceType() ? value.asReferenceType() : null;
    }

    private Element method(ResolvedMethodDeclaration method, ResolvedReferenceType owner, MethodUsage usage) {
        String name = method.getName();
        Supplier<String> signature = () -> {
            String result = usage != null ? MemberItems.describe(usage.returnType()) : describe(owner, method.getReturnType());
            return signature(result, method.declaringType().getQualifiedName(), name)
                    + "(" + String.join(", ", parameters(method, owner, usage)) + ")";
        };
        SimpleName declaration = nameIn(method);
        return new Element(Element.Kind.METHOD, name, signature, declaration, declaration == null ? Member.of(method) : null);
    }

    private Element constructor(ResolvedConstructorDeclaration constructor) {
        SimpleName declaration = nameIn(constructor);
        if (declaration == null) {
            declaration = declarationOf(constructor.declaringType()); // the constructor that nobody wrote
        }
        return new Element(Element.Kind.CONSTRUCTOR, constructor.getName(),
                () -> constructor.getName() + "(" + String.join(", ", parameters(constructor, null, null)) + ")",
                declaration, declaration == null ? Member.of(constructor) : null);
    }

    /** The parameters with their types, and with their names if those are known. */
    List<String> parameters(ResolvedMethodLikeDeclaration method, ResolvedReferenceType owner, MethodUsage usage) {
        Member member = Member.of(method);
        List<String> names = member == null || nameIn(method) != null ? List.of() : documentation.parameterNamesOf(member);
        List<String> parameters = new ArrayList<>();
        for (int i = 0; i < method.getNumberOfParams(); i++) {
            // the type is not in the interface that a parameter of a method has for itself
            ResolvedType declared = ((ResolvedValueDeclaration) method.getParam(i)).getType();
            String type = usage != null ? MemberItems.describe(usage.getParamType(i)) : describe(owner, declared);
            if (method.getParam(i).isVariadic() && type != null && type.endsWith("[]")) {
                type = type.substring(0, type.length() - 2) + "...";
            }
            String name = i < names.size() ? names.get(i) : method.getParam(i).getName();
            // a class file without the names of the parameters has arg0, arg1
            parameters.add(name == null || name.isEmpty() || (names.isEmpty() && name.matches("arg\\d+|p\\d+")) ? type : type + " " + name);
        }
        return parameters;
    }

    static String describe(ResolvedReferenceType owner, ResolvedType type) {
        return MemberItems.describe(owner == null ? type : owner.useThisTypeParametersOnTheGivenType(type));
    }

    // ---- OOPath ---------------------------------------------------------------------------------

    /** {@code root./address/city} arrives as {@code OOPathRuntime.navigate(OOPathRuntime.navigate(root, "address"), "city")}. */
    private Optional<Element> ooPathStep(StringLiteralExpr step) {
        if (step.getParentNode().orElse(null) instanceof MethodCallExpr call && isOOPathStep(call) && call.getArgument(1) == step) {
            return member(new SemanticAnalyzer.Scope(reachedBy(call.getArgument(0)), null), step.getValue(), false);
        }
        return Optional.empty();
    }

    private ResolvedType reachedBy(Expression expression) {
        ResolvedType type = expression instanceof MethodCallExpr call && isOOPathStep(call)
                ? ResolvedTypes.propertyType(reachedBy(call.getArgument(0)), call.getArgument(1).asStringLiteralExpr().getValue(), typeSolver).orElseThrow()
                : valueType(expression);
        return ResolvedTypes.elementType(type, typeSolver).orElse(type);
    }

    private static boolean isOOPathStep(MethodCallExpr call) {
        return call.getArguments().size() > 1 && call.getArgument(1) instanceof StringLiteralExpr
                && call.getScope().map(scope -> scope instanceof NameExpr name && name.getNameAsString().equals(OOPATH)).orElse(false);
    }

    // ---- around a name --------------------------------------------------------------------------

    private Optional<SemanticAnalyzer.Scope> scope(Expression expression) {
        if (expression instanceof NameExpr name) {
            // a variable has the same type wherever it is used, and to find it again takes long in a long method
            SimpleName declaration = NamesInScope.find(name, name.getNameAsString(), typeSolver)
                    .map(NamesInScope.Found::declaration).orElse(null);
            if (declaration != null) {
                Optional<SemanticAnalyzer.Scope> known = variables.get(declaration);
                if (known == null) {
                    known = resolve(expression);
                    variables.put(declaration, known);
                }
                return known;
            }
        }
        return resolve(expression);
    }

    private boolean startsWithVariable(FieldAccessExpr access) {
        Expression first = access;
        while (first instanceof FieldAccessExpr part) {
            first = part.getScope();
        }
        return !(first instanceof NameExpr name) || NamesInScope.find(name, name.getNameAsString(), typeSolver).isPresent();
    }

    private Optional<SemanticAnalyzer.Scope> resolve(Expression expression) {
        try {
            return analyzer.resolve(expression);
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    private ResolvedType valueType(Expression expression) {
        return ResolvedTypes.valueType(expression.calculateResolvedType(), typeSolver);
    }

    /** The target of the nearest {@code with}, {@code modify} or {@code target{ }} whose block a node is in. */
    private static Optional<Expression> targetAround(Node node) {
        Node child = node;
        for (Node parent = node.getParentNode().orElse(null); parent != null; parent = parent.getParentNode().orElse(null)) {
            Expression target = parent instanceof ModifyStatement modify ? modify.getTarget()
                    : parent instanceof WithStatement with ? with.getTarget()
                    : parent instanceof CompactWithExpression compact ? compact.getTarget() : null;
            if (target != null && target != child) {
                return Optional.of(target);
            }
            child = parent;
        }
        return Optional.empty();
    }

    private static boolean isAssigned(Expression expression) {
        return expression.getParentNode().orElse(null) instanceof AssignExpr assignment && assignment.getTarget() == expression;
    }

    private static String typeAround(Node node) {
        for (Node parent = node.getParentNode().orElse(null); parent != null; parent = parent.getParentNode().orElse(null)) {
            if (parent instanceof TypeDeclaration<?> type) {
                return type.getNameAsString();
            }
        }
        return "";
    }

    /** {@code String Person.name}; the class that is put around a script is left out. */
    private static String signature(String type, String owner, String name) {
        String simpleOwner = owner.substring(owner.lastIndexOf('.') + 1);
        return (type == null ? "" : type + " ") + (simpleOwner.isEmpty() || simpleOwner.startsWith("__") ? "" : simpleOwner + ".") + name;
    }

    // ---- declarations in this document ----------------------------------------------------------

    private SimpleName declarationOf(ResolvedReferenceTypeDeclaration type) {
        return type.toAst().filter(this::isInDocument).map(node -> node instanceof TypeDeclaration<?> declaration ? declaration.getName() : null).orElse(null);
    }

    /** The name in this document that declares something, or null if it is declared somewhere else. */
    private SimpleName nameIn(Object declaration) {
        if (!(declaration instanceof AssociableToAST associable)) {
            return null;
        }
        Node node = associable.toAst().map(found -> (Node) found).filter(this::isInDocument).orElse(null);
        if (node instanceof RecordDeclaration type && declaration instanceof ResolvedDeclaration accessor) {
            // the method that a record has for each component
            return type.getParameters().stream().filter(component -> component.getNameAsString().equals(accessor.getName()))
                    .map(Parameter::getName).findFirst().orElse(null);
        }
        if (node instanceof FieldDeclaration field && declaration instanceof ResolvedValueDeclaration value) {
            return field.getVariables().stream().filter(variable -> variable.getNameAsString().equals(value.getName()))
                    .map(VariableDeclarator::getName).findFirst().orElse(null);
        }
        return node instanceof MethodDeclaration method ? method.getName()
                : node instanceof ConstructorDeclaration constructor ? constructor.getName()
                : node instanceof EnumConstantDeclaration constant ? constant.getName()
                : node instanceof VariableDeclarator variable ? variable.getName()
                : node instanceof Parameter parameter ? parameter.getName() : null;
    }

    private boolean isInDocument(Node node) {
        return node.findCompilationUnit().map(found -> found == unit).orElse(false);
    }
}
