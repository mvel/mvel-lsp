package org.mvel3.completion;

import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.CallableDeclaration;
import com.github.javaparser.ast.expr.ArrayAccessExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.FieldAccessExpr;
import com.github.javaparser.ast.expr.LiteralStringValueExpr;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.StringLiteralExpr;
import com.github.javaparser.ast.expr.TypePatternExpr;
import com.github.javaparser.resolution.TypeSolver;
import com.github.javaparser.resolution.UnsolvedSymbolException;
import com.github.javaparser.resolution.declarations.ResolvedReferenceTypeDeclaration;
import com.github.javaparser.resolution.model.SymbolReference;
import com.github.javaparser.resolution.model.typesystem.ReferenceTypeImpl;
import com.github.javaparser.resolution.types.ResolvedPrimitiveType;
import com.github.javaparser.resolution.types.ResolvedType;
import com.github.javaparser.symbolsolver.javaparsermodel.JavaParserFacade;
import org.mvel3.MvelTypeExtractor;
import org.mvel3.parser.ast.expr.BareSuffixExpr;
import org.mvel3.parser.ast.expr.EndPositionExpr;
import org.mvel3.parser.ast.expr.FromEndExpr;
import org.mvel3.parser.ast.expr.HashTagExpr;
import org.mvel3.parser.ast.expr.ListCreationLiteralExpression;
import org.mvel3.parser.ast.expr.MapCreationLiteralExpression;
import org.mvel3.parser.ast.expr.InfixOperatorExpr;
import org.mvel3.parser.ast.expr.RangeExpr;
import org.mvel3.parser.ast.expr.TupleExpr;
import org.mvel3.operator.OperatorDescriptor;
import org.mvel3.operator.OperatorRegistry;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Types of MVEL expressions, for completion.
 * <p>
 * MVEL's compiler rewrites tuples, ranges, slices and property access to Java before it asks
 * for types, so its own type extractor does not know them. Completion asks for the type of
 * what the user wrote, so this adds them:
 * <ul>
 *   <li>a tuple {@code (a, b)} is a {@code BaseTuple.Tuple2<A, B>};</li>
 *   <li>a range {@code a..b} is a {@code Range<T>}, with a step a {@code Progression<T>};</li>
 *   <li>a slice {@code list[a..b]} has the type of what is sliced, and {@code list[i]},
 *       {@code map[key]} and {@code string[i]} the type of the element;</li>
 *   <li>{@code a.name} has the type that {@code getName()} returns;</li>
 *   <li>{@code a ± b} is an {@code UncertainQuantity};</li>
 *   <li>{@code 10km} and {@code 100#EUR} have the type of the function {@code km} or {@code EUR},
 *       and are a {@code Quantity} if only the application knows it;</li>
 *   <li>the variable of a pattern, {@code x instanceof Person p}, has the type of the pattern.</li>
 * </ul>
 * Null-safe navigation ({@code a?.name}) does not come here: {@link SemanticAnalyzer} turns it
 * into plain navigation first.
 */
final class CompletionTypeExtractor extends MvelTypeExtractor {

    private static final String TUPLE = "org.mvel3.units.BaseTuple.Tuple";
    private static final int MAX_TUPLE_ARITY = 8;
    private static final String RANGE = "org.mvel3.units.Range";
    private static final String PROGRESSION = "org.mvel3.units.Progression";
    private static final String QUANTITY = "org.mvel3.units.Quantity";
    private static final String UNCERTAIN_QUANTITY = "org.mvel3.units.UncertainQuantity";

    CompletionTypeExtractor(TypeSolver typeSolver, JavaParserFacade facade) {
        super(typeSolver, facade);
    }

    @Override
    public <N extends Node> ResolvedType visitExtensionNode(N node, Boolean solveLambdas) {
        if (node instanceof TupleExpr tuple) {
            return tupleType(tuple, solveLambdas);
        }
        if (node instanceof RangeExpr range) {
            return rangeType(range, solveLambdas);
        }
        if (node instanceof FromEndExpr || node instanceof EndPositionExpr) {
            return ResolvedPrimitiveType.INT;
        }
        if (node instanceof BareSuffixExpr number) {
            return unitType(number.getUnitName().getIdentifier(), number, solveLambdas).orElseGet(this::quantity);
        }
        if (node instanceof HashTagExpr tagged && tagged.getQualifier() == null) {
            boolean number = tagged.getExpression() instanceof LiteralStringValueExpr;
            Optional<ResolvedType> type = unitType(tagged.getTag().getIdentifier(), tagged, solveLambdas);
            if (type.isPresent() || number) {
                return type.orElseGet(this::quantity);
            }
        }
        if (node instanceof InfixOperatorExpr infix) {
            return infixOperatorType(infix);
        }
        return super.visitExtensionNode(node, solveLambdas);
    }

    private ResolvedType infixOperatorType(InfixOperatorExpr infix) {
        String             name     = infix.getOperator().getIdentifier();
        OperatorRegistry   registry = KnownOperators.registry();
        OperatorDescriptor desc     = infix.isImperfect() ? registry.getImperfect(name) : registry.get(name);
        if (desc != null) {
            Class<?> returnType = desc.method().getReturnType();
            if (returnType == boolean.class) {
                return ResolvedPrimitiveType.BOOLEAN;
            }
            if (returnType == float.class) {
                return ResolvedPrimitiveType.FLOAT;
            }
            if (returnType == double.class) {
                return ResolvedPrimitiveType.DOUBLE;
            }
            if (returnType == int.class) {
                return ResolvedPrimitiveType.INT;
            }
        }
        return ResolvedPrimitiveType.BOOLEAN;
    }


    /**
     * MVEL makes the call {@code km("10")} of {@code 10km} and of {@code 10#km}, so the type is
     * what the function returns, if the document has it.
     */
    private Optional<ResolvedType> unitType(String unit, Node place, Boolean solveLambdas) {
        MethodCallExpr call = new MethodCallExpr(unit, new StringLiteralExpr("1"));
        place.getParentNode().ifPresent(call::setParentNode);
        try {
            return Optional.of(super.visit(call, solveLambdas));
        } catch (RuntimeException e) {
            return Optional.empty(); // the application supplies the function
        }
    }

    private ResolvedType quantity() {
        return new ReferenceTypeImpl(typeSolver.solveType(QUANTITY));
    }

    private ResolvedType tupleType(TupleExpr tuple, Boolean solveLambdas) {
        int arity = tuple.getElements().size();
        if (arity < 2 || arity > MAX_TUPLE_ARITY) {
            return ResolvedTypes.object(typeSolver);
        }
        List<ResolvedType> elementTypes = new ArrayList<>();
        for (Expression element : tuple.getElements()) {
            elementTypes.add(typeArgumentFor(element, solveLambdas));
        }
        return new ReferenceTypeImpl(typeSolver.solveType(TUPLE + arity), elementTypes);
    }

    private ResolvedType rangeType(RangeExpr range, Boolean solveLambdas) {
        Optional<Expression> bound = range.getLeft().or(range::getRight);
        ResolvedType boundType = bound.map(expression -> typeArgumentFor(expression, solveLambdas))
                .orElseGet(() -> ResolvedTypes.object(typeSolver));
        String name = range.getStep().isPresent() ? PROGRESSION : RANGE;
        return new ReferenceTypeImpl(typeSolver.solveType(name), List.of(boundType));
    }

    /** The type of an expression as a type argument; an expression that cannot be typed counts as an object. */
    private ResolvedType typeArgumentFor(Expression expression, Boolean solveLambdas) {
        try {
            return ResolvedTypes.boxed(expression.accept(this, solveLambdas), typeSolver);
        } catch (RuntimeException e) {
            return ResolvedTypes.object(typeSolver);
        }
    }

    @Override
    public ResolvedType visit(ListCreationLiteralExpression node, Boolean solveLambdas) {
        return ResolvedTypes.withBoxedArguments(super.visit(node, solveLambdas), typeSolver);
    }

    @Override
    public ResolvedType visit(MapCreationLiteralExpression node, Boolean solveLambdas) {
        return ResolvedTypes.withBoxedArguments(super.visit(node, solveLambdas), typeSolver);
    }

    /**
     * {@code a ± b} arrives as {@code UncertainQuantity.of(a, b)}. Its arguments become quantities
     * only later in MVEL's compiler, so until then no {@code of} takes them.
     */
    @Override
    public ResolvedType visit(MethodCallExpr node, Boolean solveLambdas) {
        try {
            return super.visit(node, solveLambdas);
        } catch (RuntimeException e) {
            boolean uncertain = node.getNameAsString().equals("of")
                    && node.getScope().map(scope -> scope.toString().equals("UncertainQuantity")).orElse(false);
            if (uncertain) {
                return new ReferenceTypeImpl(typeSolver.solveType(UNCERTAIN_QUANTITY));
            }
            throw e;
        }
    }

    /**
     * A name that the symbol solver does not find may be the variable of a pattern:
     * {@code if (x instanceof Person p) { p.name }}.
     */
    @Override
    public ResolvedType visit(NameExpr node, Boolean solveLambdas) {
        try {
            return super.visit(node, solveLambdas);
        } catch (UnsolvedSymbolException e) {
            Optional<TypePatternExpr> pattern = patternDeclaring(node);
            if (pattern.isPresent()) {
                return facade.convertToUsage(pattern.get().getType());
            }
            throw e;
        }
    }

    /**
     * The nearest pattern before the name, in the same method, that declares a variable of that
     * name. Where exactly such a variable is in scope depends on the flow of the code; a
     * variable that is out of scope where it is used would not compile anyway.
     */
    private static Optional<TypePatternExpr> patternDeclaring(NameExpr name) {
        Node body = name;
        while (body.getParentNode().isPresent() && !(body instanceof CallableDeclaration)) {
            body = body.getParentNode().get();
        }
        TypePatternExpr[] nearest = {null};
        boolean[] reached = {false};
        body.walk(node -> {
            if (node == name) {
                reached[0] = true;
            } else if (!reached[0] && node instanceof TypePatternExpr pattern
                    && pattern.getNameAsString().equals(name.getNameAsString())) {
                nearest[0] = pattern;
            }
        });
        return Optional.ofNullable(nearest[0]);
    }

    @Override
    public ResolvedType visit(ArrayAccessExpr node, Boolean solveLambdas) {
        ResolvedType target = node.getName().accept(this, solveLambdas);
        if (node.getIndex() instanceof RangeExpr) {
            return target; // a slice of a list is a list, of a string a string
        }
        if (target.isArray()) {
            return target.asArrayType().getComponentType();
        }
        Optional<ResolvedType> value = ResolvedTypes.typeArgument(target, ResolvedTypes.MAP, 1, typeSolver);
        if (value.isPresent()) {
            return value.get();
        }
        Optional<ResolvedType> element = ResolvedTypes.typeArgument(target, ResolvedTypes.LIST, 0, typeSolver);
        if (element.isPresent()) {
            return element.get();
        }
        if (target.isReferenceType() && target.asReferenceType().getQualifiedName().equals("java.lang.String")) {
            return ResolvedPrimitiveType.CHAR;
        }
        return super.visit(node, solveLambdas);
    }

    @Override
    public ResolvedType visit(FieldAccessExpr node, Boolean solveLambdas) {
        Optional<ResolvedType> property = propertyType(node.getScope(), node.getNameAsString(), solveLambdas);
        if (property.isPresent()) {
            return property.get();
        }
        try {
            return super.visit(node, solveLambdas);
        } catch (UnsolvedSymbolException e) {
            // java.time.LocalDate in java.time.LocalDate.now()
            String name = SemanticAnalyzer.qualifiedName(node);
            SymbolReference<ResolvedReferenceTypeDeclaration> type =
                    name == null ? SymbolReference.unsolved() : typeSolver.tryToSolveType(name);
            if (type.isSolved()) {
                return new ReferenceTypeImpl(type.getCorrespondingDeclaration());
            }
            throw e;
        }
    }

    /**
     * The type of a property that is read through its getter. Empty when the scope is not a
     * value (a package or a type name), or has no such property; then it is a field, if anything.
     */
    private Optional<ResolvedType> propertyType(Expression scope, String name, Boolean solveLambdas) {
        ResolvedType scopeType;
        try {
            scopeType = scope.accept(this, solveLambdas);
        } catch (RuntimeException e) {
            return Optional.empty();
        }
        return ResolvedTypes.propertyType(scopeType, name, typeSolver);
    }
}
