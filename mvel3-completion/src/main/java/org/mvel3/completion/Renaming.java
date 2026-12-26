package org.mvel3.completion;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.ConstructorDeclaration;
import com.github.javaparser.ast.body.EnumConstantDeclaration;
import com.github.javaparser.ast.body.EnumDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.body.RecordDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.LambdaExpr;
import com.github.javaparser.ast.expr.SimpleName;
import com.github.javaparser.ast.expr.TypePatternExpr;
import com.github.javaparser.ast.stmt.BlockStmt;
import com.github.javaparser.ast.stmt.CatchClause;
import com.github.javaparser.ast.stmt.ForEachStmt;
import com.github.javaparser.ast.stmt.ForStmt;
import com.github.javaparser.resolution.TypeSolver;
import com.github.javaparser.resolution.declarations.ResolvedMethodDeclaration;
import com.github.javaparser.resolution.types.ResolvedReferenceType;
import org.antlr.v4.runtime.Token;

/** Whether what a document declares can have another name. */
final class Renaming {

    private Renaming() {
    }

    static boolean isName(String text) {
        List<? extends Token> tokens = new CaretContext(text, text.length()).tokenStream().getTokens();
        return !tokens.isEmpty() && Tokens.isName(tokens.get(0).getType()) && tokens.get(0).getText().equals(text);
    }

    /** Whether a name is taken where something is declared. */
    static boolean isTaken(String name, SimpleName declaration, Element.Kind kind, CompilationUnit unit, TypeSolver typeSolver) {
        return switch (kind) {
            case VARIABLE -> isVariable(name, declaration, typeSolver);
            case FIELD -> typeAround(declaration).map(type -> fieldsOf(type).contains(name)).orElse(false);
            case METHOD -> declaration.getParentNode().orElse(null) instanceof MethodDeclaration method
                    && typeAround(declaration).map(type -> type.getMethodsByName(name).stream()
                            .anyMatch(other -> other.getParameters().size() == method.getParameters().size())).orElse(false);
            case TYPE, CONSTRUCTOR -> unit.findFirst(TypeDeclaration.class, type -> type.getNameAsString().equals(name)).isPresent()
                    || unit.getImports().stream().anyMatch(imported -> !imported.isAsterisk() && imported.getName().getIdentifier().equals(name));
        };
    }

    private static boolean isVariable(String name, SimpleName declaration, TypeSolver typeSolver) {
        Optional<NamesInScope.Found> visible = NamesInScope.find(declaration, name, typeSolver);
        if (visible.isPresent() && visible.get().declaration() != null && isVariable(visible.get().declaration())) {
            return true;
        }
        // one that is declared further down, while this one is still there
        Node scope = declaration;
        while (scope.getParentNode().isPresent() && !(scope instanceof BlockStmt || scope instanceof LambdaExpr || scope instanceof MethodDeclaration
                || scope instanceof ConstructorDeclaration || scope instanceof ForStmt || scope instanceof ForEachStmt || scope instanceof CatchClause)) {
            scope = scope.getParentNode().get();
        }
        return scope.findFirst(SimpleName.class, other -> other.getIdentifier().equals(name) && isVariable(other)).isPresent();
    }

    private static boolean isVariable(SimpleName name) {
        Node parent = name.getParentNode().orElse(null);
        return parent instanceof VariableDeclarator declarator && !(declarator.getParentNode().orElse(null) instanceof FieldDeclaration)
                || parent instanceof Parameter parameter && !(parameter.getParentNode().orElse(null) instanceof RecordDeclaration)
                || parent instanceof TypePatternExpr;
    }

    private static List<String> fieldsOf(TypeDeclaration<?> type) {
        List<String> names = new ArrayList<>();
        type.getFields().forEach(field -> field.getVariables().forEach(variable -> names.add(variable.getNameAsString())));
        if (type instanceof EnumDeclaration enumeration) {
            enumeration.getEntries().forEach(entry -> names.add(entry.getNameAsString()));
        }
        if (type instanceof RecordDeclaration declaration) {
            declaration.getParameters().forEach(parameter -> names.add(parameter.getNameAsString()));
        }
        return names;
    }

    static Optional<TypeDeclaration<?>> typeAround(Node node) {
        for (Node parent = node.getParentNode().orElse(null); parent != null; parent = parent.getParentNode().orElse(null)) {
            if (parent instanceof TypeDeclaration<?> type) {
                return Optional.of(type);
            }
            if (parent instanceof EnumConstantDeclaration constant && constant.getName() != node) {
                return Optional.empty(); // the body of a constant is a type without a name
            }
        }
        return Optional.empty();
    }

    /** Adds the methods that override one of the methods, or that are overridden by it. */
    static void addOverriding(Set<Node> declarations, CompilationUnit unit) {
        boolean more = true;
        while (more) {
            more = false;
            for (MethodDeclaration candidate : unit.findAll(MethodDeclaration.class)) {
                for (Node declaration : List.copyOf(declarations)) {
                    if (!declarations.contains(candidate.getName()) && declaration.getParentNode().orElse(null) instanceof MethodDeclaration method
                            && overrides(method, candidate)) {
                        more |= declarations.add(candidate.getName());
                    }
                }
            }
        }
    }

    private static boolean overrides(MethodDeclaration method, MethodDeclaration other) {
        if (!method.getNameAsString().equals(other.getNameAsString()) || method.getParameters().size() != other.getParameters().size()) {
            return false;
        }
        Optional<TypeDeclaration<?>> type = typeAround(method);
        Optional<TypeDeclaration<?>> otherType = typeAround(other);
        return type.isPresent() && otherType.isPresent() && type.get() != otherType.get()
                && (isAncestor(type.get(), otherType.get()) || isAncestor(otherType.get(), type.get()));
    }

    private static boolean isAncestor(TypeDeclaration<?> ancestor, TypeDeclaration<?> type) {
        String name = ancestor.resolve().getQualifiedName();
        return type.resolve().getAllAncestors().stream().anyMatch(found -> found.getQualifiedName().equals(name));
    }

    /** The type outside of the document whose method a method overrides. */
    static Optional<String> overriddenElsewhere(MethodDeclaration method, CompilationUnit unit) {
        Optional<TypeDeclaration<?>> type = typeAround(method);
        if (type.isEmpty() || method.isStatic()) {
            return Optional.empty();
        }
        Set<String> declared = new HashSet<>();
        unit.findAll(TypeDeclaration.class).forEach(found -> declared.add(((TypeDeclaration<?>) found).resolve().getQualifiedName()));
        for (ResolvedReferenceType ancestor : type.get().resolve().getAllAncestors()) {
            if (declared.contains(ancestor.getQualifiedName())) {
                continue;
            }
            for (ResolvedMethodDeclaration inherited : ancestor.getTypeDeclaration().orElseThrow().getDeclaredMethods()) {
                if (inherited.getName().equals(method.getNameAsString()) && inherited.getNumberOfParams() == method.getParameters().size()) {
                    return Optional.of(TypeIndex.simpleName(ancestor.getQualifiedName()));
                }
            }
        }
        return Optional.empty();
    }
}
