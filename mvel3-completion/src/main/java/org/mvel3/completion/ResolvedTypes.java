package org.mvel3.completion;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.github.javaparser.ast.AccessSpecifier;
import com.github.javaparser.ast.Node;
import com.github.javaparser.resolution.TypeSolver;
import com.github.javaparser.resolution.declarations.AssociableToAST;
import com.github.javaparser.resolution.declarations.ResolvedFieldDeclaration;
import com.github.javaparser.resolution.declarations.ResolvedMethodDeclaration;
import com.github.javaparser.resolution.declarations.ResolvedTypeParameterDeclaration;
import com.github.javaparser.resolution.model.typesystem.ReferenceTypeImpl;
import com.github.javaparser.resolution.types.ResolvedPrimitiveType;
import com.github.javaparser.resolution.types.ResolvedReferenceType;
import com.github.javaparser.resolution.types.ResolvedType;
import com.github.javaparser.resolution.types.ResolvedWildcard;

/**
 * Questions about resolved types that completion asks in several places: which type a
 * property has, what a collection holds, what a wildcard stands for.
 */
final class ResolvedTypes {

    static final String ITERABLE = "java.lang.Iterable";
    static final String LIST = "java.util.List";
    static final String MAP = "java.util.Map";

    private ResolvedTypes() {
    }

    static ResolvedType object(TypeSolver typeSolver) {
        return new ReferenceTypeImpl(typeSolver.getSolvedJavaLangObject());
    }

    /** The type as a type argument: a primitive is boxed, {@code null} becomes {@code Object}. */
    static ResolvedType boxed(ResolvedType type, TypeSolver typeSolver) {
        if (type.isPrimitive()) {
            return new ReferenceTypeImpl(typeSolver.solveType(type.asPrimitive().getBoxTypeQName()));
        }
        if (type.isNull() || type.isVoid()) {
            return object(typeSolver);
        }
        return type;
    }

    /** {@code Integer} as {@code int}; any other type as it is. */
    static ResolvedType unboxed(ResolvedType type) {
        if (type.isReferenceType()) {
            String name = type.asReferenceType().getQualifiedName();
            for (ResolvedPrimitiveType primitive : ResolvedPrimitiveType.values()) {
                if (primitive.getBoxTypeQName().equals(name)) {
                    return primitive;
                }
            }
        }
        return type;
    }

    /** {@code List<int>}, which only a literal's first element can suggest, as {@code List<Integer>}. */
    static ResolvedType withBoxedArguments(ResolvedType type, TypeSolver typeSolver) {
        if (!type.isReferenceType()) {
            return type;
        }
        ResolvedReferenceType reference = type.asReferenceType();
        List<ResolvedType> arguments = reference.typeParametersValues();
        if (arguments.stream().noneMatch(argument -> argument.isPrimitive() || argument.isNull())) {
            return type;
        }
        List<ResolvedType> boxed = arguments.stream().map(argument -> boxed(argument, typeSolver)).toList();
        return reference.getTypeDeclaration()
                .<ResolvedType>map(declaration -> new ReferenceTypeImpl(declaration, boxed))
                .orElse(type);
    }

    /**
     * The type whose members a value of the given type has: the bound of a wildcard, of a type
     * variable or of a lambda parameter, and the type itself otherwise.
     */
    static ResolvedType valueType(ResolvedType type, TypeSolver typeSolver) {
        if (type.isConstraint()) {
            // the parameter of a lambda: what the functional interface asks of it
            return valueType(type.asConstraintType().getBound(), typeSolver);
        }
        if (type.isWildcard()) {
            ResolvedWildcard wildcard = type.asWildcard();
            return wildcard.isBounded() ? valueType(wildcard.getBoundedType(), typeSolver) : object(typeSolver);
        }
        if (type.isTypeVariable()) {
            ResolvedTypeParameterDeclaration parameter = type.asTypeParameter();
            for (ResolvedTypeParameterDeclaration.Bound bound : parameter.getBounds()) {
                if (bound.isExtends()) {
                    return valueType(bound.getType(), typeSolver);
                }
            }
            return object(typeSolver);
        }
        return type;
    }

    /** The methods that can be called on a value of the type: the accessible ones, and of an interface also when not marked so. */
    static List<ResolvedMethodDeclaration> accessibleMethods(ResolvedReferenceType type, TypeSolver typeSolver) {
        List<ResolvedMethodDeclaration> methods = new ArrayList<>();
        for (ResolvedMethodDeclaration method : type.getAllMethods()) {
            if (isAccessible(method)) {
                methods.add(method);
            }
        }
        // an interface does not list what it has from Object
        for (ResolvedMethodDeclaration method : typeSolver.getSolvedJavaLangObject().getDeclaredMethods()) {
            if (isAccessible(method)) {
                methods.add(method);
            }
        }
        return methods;
    }

    private static boolean isAccessible(ResolvedMethodDeclaration method) {
        try {
            return method.declaringType().isInterface() || isAccessible(method.accessSpecifier(), method);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * What is public, and in the document itself what is not private either. Private members are
     * shared by all types in one outer type, which is certain if there is only one.
     */
    private static boolean isAccessible(AccessSpecifier access, AssociableToAST declaration) {
        if (access == AccessSpecifier.PUBLIC) {
            return true;
        }
        return declaration.toAst().flatMap(node -> SourceNames.documentOf((Node) node))
                .filter(unit -> access != AccessSpecifier.PRIVATE || unit.getTypes().size() == 1).isPresent();
    }

    /** The accessible fields of the type and of the types it extends. */
    static List<ResolvedFieldDeclaration> accessibleFields(ResolvedReferenceType type) {
        List<ResolvedFieldDeclaration> fields = new ArrayList<>();
        type.getTypeDeclaration().ifPresent(declaration -> {
            for (ResolvedFieldDeclaration field : declaration.getAllFields()) {
                if (isAccessible(field.accessSpecifier(), field)) {
                    fields.add(field);
                }
            }
        });
        return fields;
    }

    /** The name of the property that a method reads or writes, or null if the method is not an accessor. */
    static String propertyOf(ResolvedMethodDeclaration method) {
        if (method.isStatic()) {
            return null;
        }
        String name = method.getName();
        int parameters = method.getNumberOfParams();
        if (parameters == 0 && name.length() > 3 && name.startsWith("get") && !name.equals("getClass")) {
            return decapitalize(name.substring(3));
        }
        if (parameters == 0 && name.length() > 2 && name.startsWith("is") && isBoolean(method)) {
            return decapitalize(name.substring(2));
        }
        if (parameters == 1 && name.length() > 3 && name.startsWith("set")) {
            return decapitalize(name.substring(3));
        }
        return null;
    }

    private static boolean isBoolean(ResolvedMethodDeclaration method) {
        try {
            ResolvedType type = method.getReturnType();
            return type.equals(ResolvedPrimitiveType.BOOLEAN)
                    || (type.isReferenceType() && type.asReferenceType().getQualifiedName().equals("java.lang.Boolean"));
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** As JavaBeans does: {@code Name} is {@code name}, but {@code URL} stays {@code URL}. */
    private static String decapitalize(String name) {
        if (!Character.isUpperCase(name.charAt(0))) {
            return null; // getaway() is not the getter of a property
        }
        if (name.length() > 1 && Character.isUpperCase(name.charAt(1))) {
            return name;
        }
        return Character.toLowerCase(name.charAt(0)) + name.substring(1);
    }

    /**
     * The type of a property of a value: what its getter returns, or else the type of the
     * field of that name.
     */
    static Optional<ResolvedType> propertyType(ResolvedType owner, String property, TypeSolver typeSolver) {
        ResolvedType value = valueType(owner, typeSolver);
        if (!value.isReferenceType()) {
            return Optional.empty();
        }
        ResolvedReferenceType type = value.asReferenceType();
        for (ResolvedMethodDeclaration method : accessibleMethods(type, typeSolver)) {
            if (method.getNumberOfParams() == 0 && property.equals(propertyOf(method))) {
                return Optional.of(type.useThisTypeParametersOnTheGivenType(method.getReturnType()));
            }
        }
        for (ResolvedFieldDeclaration field : accessibleFields(type)) {
            if (!field.isStatic() && field.getName().equals(property)) {
                return Optional.of(type.useThisTypeParametersOnTheGivenType(field.getType()));
            }
        }
        return Optional.empty();
    }

    /** The type argument that the type gives to one of the types it extends or implements. */
    static Optional<ResolvedType> typeArgument(ResolvedType type, String ancestorName, int index, TypeSolver typeSolver) {
        ResolvedType value = valueType(type, typeSolver);
        if (!value.isReferenceType()) {
            return Optional.empty();
        }
        ResolvedReferenceType reference = value.asReferenceType();
        List<ResolvedReferenceType> candidates = new ArrayList<>();
        candidates.add(reference);
        candidates.addAll(reference.getAllAncestors());
        for (ResolvedReferenceType candidate : candidates) {
            if (candidate.getQualifiedName().equals(ancestorName)) {
                List<ResolvedType> arguments = candidate.typeParametersValues();
                return index < arguments.size() ? Optional.of(arguments.get(index)) : Optional.empty();
            }
        }
        return Optional.empty();
    }

    /** What a value holds when it is walked through: the component of an array, the element of an {@code Iterable}. */
    static Optional<ResolvedType> elementType(ResolvedType type, TypeSolver typeSolver) {
        if (type.isArray()) {
            return Optional.of(type.asArrayType().getComponentType());
        }
        return typeArgument(type, ITERABLE, 0, typeSolver);
    }
}
