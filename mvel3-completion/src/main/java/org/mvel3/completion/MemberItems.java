package org.mvel3.completion;

import com.github.javaparser.resolution.TypeSolver;
import com.github.javaparser.resolution.declarations.ResolvedFieldDeclaration;
import com.github.javaparser.resolution.declarations.ResolvedMethodDeclaration;
import com.github.javaparser.resolution.declarations.ResolvedReferenceTypeDeclaration;
import com.github.javaparser.resolution.model.typesystem.ReferenceTypeImpl;
import com.github.javaparser.resolution.types.ResolvedReferenceType;
import com.github.javaparser.resolution.types.ResolvedType;
import org.eclipse.lsp4j.CompletionItem;
import org.eclipse.lsp4j.CompletionItemKind;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The completion items for the members of a type, as MVEL sees them: fields and methods as
 * in Java, a property for every getter or setter ({@code person.name} for {@code getName()}),
 * and the collection methods that MVEL gives to arrays.
 */
final class MemberItems {

    /** Methods that MVEL lets be called on an array of primitives, as on a stream of them. */
    private static final List<String> PRIMITIVE_ARRAY_METHODS = List.of(
            "filter", "map", "sorted", "distinct", "sum", "count", "reduce", "min", "max", "average",
            "anyMatch", "allMatch", "noneMatch", "forEach");

    /** Methods that MVEL lets be called on an array of objects. */
    private static final List<String> OBJECT_ARRAY_METHODS = List.of(
            "filter", "sorted", "distinct", "count", "reduce", "min", "max",
            "anyMatch", "allMatch", "noneMatch", "forEach");

    /** What every object has. It is seldom looked for, so it comes last. */
    private static final Set<String> OF_EVERY_OBJECT = Set.of("class", "getClass", "equals", "hashCode", "toString",
            "notify", "notifyAll", "wait", "clone", "finalize");

    private final TypeSolver typeSolver;

    MemberItems(TypeSolver typeSolver) {
        this.typeSolver = typeSolver;
    }

    /** What can follow {@code value.}, {@code value?.} or {@code value!.}. */
    List<CompletionItem> ofValue(ResolvedType type) {
        ResolvedType value = ResolvedTypes.valueType(type, typeSolver);
        Items items = new Items();
        if (value.isArray()) {
            items.add("length", CompletionItemKind.Property, "int", null);
            boolean primitives = value.asArrayType().getComponentType().isPrimitive();
            for (String method : primitives ? PRIMITIVE_ARRAY_METHODS : OBJECT_ARRAY_METHODS) {
                items.add(method, CompletionItemKind.Method, null, null);
            }
        } else if (value.isReferenceType()) {
            ResolvedReferenceType reference = value.asReferenceType();
            addProperties(items, reference);
            for (ResolvedFieldDeclaration field : ResolvedTypes.accessibleFields(reference)) {
                if (!field.isStatic()) {
                    items.add(field.getName(), CompletionItemKind.Field, describe(reference, field), Member.of(field));
                }
            }
            for (ResolvedMethodDeclaration method : ResolvedTypes.accessibleMethods(reference, typeSolver)) {
                if (!method.isStatic()) {
                    items.add(method.getName(), CompletionItemKind.Method, describe(reference, method), Member.of(method));
                }
            }
        }
        return items.list();
    }

    /** What can follow {@code TypeName.}: the static members and nested types. */
    List<CompletionItem> ofType(ResolvedReferenceTypeDeclaration declaration) {
        ResolvedReferenceType reference = new ReferenceTypeImpl(declaration);
        Items items = new Items();
        for (ResolvedFieldDeclaration field : ResolvedTypes.accessibleFields(reference)) {
            if (field.isStatic()) {
                items.add(field.getName(), CompletionItemKind.Field, describe(reference, field), Member.of(field));
            }
        }
        for (ResolvedMethodDeclaration method : ResolvedTypes.accessibleMethods(reference, typeSolver)) {
            if (method.isStatic()) {
                items.add(method.getName(), CompletionItemKind.Method, describe(reference, method), Member.of(method));
            }
        }
        try {
            for (ResolvedReferenceTypeDeclaration inner : declaration.internalTypes()) {
                CompletionItemKind kind = inner.isInterface() ? CompletionItemKind.Interface
                        : inner.isEnum() ? CompletionItemKind.Enum : CompletionItemKind.Class;
                items.add(inner.getName(), kind, withoutPackages(inner.getQualifiedName()), null);
            }
        } catch (UnsupportedOperationException e) {
            // not all type declarations support internalTypes()
        }
        return items.list();
    }

    /**
     * The properties of a value, and nothing else: what can be named in a {@code with} or
     * {@code modify} block, or as a step of an OOPath.
     */
    List<CompletionItem> propertiesOf(ResolvedType type) {
        ResolvedType value = ResolvedTypes.valueType(type, typeSolver);
        Items items = new Items();
        if (value.isReferenceType()) {
            ResolvedReferenceType reference = value.asReferenceType();
            addProperties(items, reference);
            for (ResolvedFieldDeclaration field : ResolvedTypes.accessibleFields(reference)) {
                if (!field.isStatic()) {
                    items.add(field.getName(), CompletionItemKind.Property, describe(reference, field), Member.of(field));
                }
            }
        }
        return items.list();
    }

    /**
     * The type that an OOPath reaches from a root through the given steps. Each step names a
     * property; a step through a collection goes on from its elements.
     */
    Optional<ResolvedType> reachedBy(ResolvedType root, List<String> steps) {
        ResolvedType current = elementOrSelf(root);
        for (String step : steps) {
            Optional<ResolvedType> next = ResolvedTypes.propertyType(current, step, typeSolver);
            if (next.isEmpty()) {
                return Optional.empty();
            }
            current = elementOrSelf(next.get());
        }
        return Optional.of(current);
    }

    private ResolvedType elementOrSelf(ResolvedType type) {
        return ResolvedTypes.elementType(type, typeSolver).orElse(type);
    }

    private void addProperties(Items items, ResolvedReferenceType reference) {
        for (ResolvedMethodDeclaration method : ResolvedTypes.accessibleMethods(reference, typeSolver)) {
            String property = ResolvedTypes.propertyOf(method);
            if (property != null) {
                String type = ResolvedTypes.propertyType(reference, property, typeSolver)
                        .map(MemberItems::describe).orElse(null);
                items.add(property, CompletionItemKind.Property, type, Member.of(method));
            }
        }
    }

    static String describe(ResolvedReferenceType owner, ResolvedFieldDeclaration field) {
        try {
            return describe(owner.useThisTypeParametersOnTheGivenType(field.getType()));
        } catch (RuntimeException e) {
            return null;
        }
    }

    static String describe(ResolvedReferenceType owner, ResolvedMethodDeclaration method) {
        try {
            List<String> parameters = new ArrayList<>();
            for (int i = 0; i < method.getNumberOfParams(); i++) {
                parameters.add(describe(owner.useThisTypeParametersOnTheGivenType(method.getParam(i).getType())));
            }
            String returned = describe(owner.useThisTypeParametersOnTheGivenType(method.getReturnType()));
            return "(" + String.join(", ", parameters) + ") : " + returned;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** A type as a reader wants it: {@code List<Person>}, not {@code java.util.List<org.mvel3.domain.Person>}. */
    static String describe(ResolvedType type) {
        try {
            return withoutPackages(type.describe());
        } catch (RuntimeException e) {
            return null;
        }
    }

    static String withoutPackages(String type) {
        return type.replaceAll("\\b(?:[a-z_][a-zA-Z0-9_]*\\.)+(?=[A-Z])", "");
    }

    /** Items in the order they were added; the first item with a label wins. */
    private static final class Items {

        private final Map<String, CompletionItem> byLabel = new LinkedHashMap<>();

        void add(String label, CompletionItemKind kind, String detail, Member member) {
            if (label.contains("$") || byLabel.containsKey(label)) {
                return; // a synthetic member, or an overload of a method that is already there
            }
            CompletionItem item = Mvel3CompletionHelper.createCompletionItem(label, kind);
            item.setDetail(detail);
            String group = OF_EVERY_OBJECT.contains(label) ? "3" : kind == CompletionItemKind.Method ? "2" : "1";
            item.setSortText(group + label);
            if (member != null) {
                member.describe(item);
            }
            byLabel.put(label, item);
        }

        List<CompletionItem> list() {
            return new ArrayList<>(byLabel.values());
        }
    }
}
