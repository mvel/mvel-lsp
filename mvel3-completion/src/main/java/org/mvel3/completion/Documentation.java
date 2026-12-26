package org.mvel3.completion;

import java.util.List;
import java.util.Optional;

import com.github.javaparser.ast.Node;
import com.github.javaparser.resolution.TypeSolver;
import com.github.javaparser.resolution.declarations.ResolvedReferenceTypeDeclaration;
import com.github.javaparser.resolution.types.ResolvedReferenceType;

/** The source and the Javadoc of the types and members that a document uses. */
final class Documentation {

    private final Sources sources;
    private final TypeSolver typeSolver;

    Documentation(ProjectClasses project) {
        this.sources = project.sources();
        this.typeSolver = project.typeSolver();
    }

    /** Where a type or a member is declared. */
    Optional<Sources.Declared<? extends Node>> declarationOf(Member member) {
        if (member.name() == null) {
            return sources.type(member.type()).map(found -> found);
        }
        return member.parameterTypes() == null
                ? sources.field(member.type(), member.name()).map(found -> found)
                : sources.callable(member.type(), member.name(), member.parameterTypes()).map(found -> found);
    }

    /** The text of the Javadoc comment; a method without one has that of the method that it overrides. */
    Optional<String> commentOf(Member member) {
        Optional<String> own = declarationOf(member).flatMap(found -> Sources.commentOf(found.node()));
        if (own.isPresent() || member.parameterTypes() == null) {
            return own;
        }
        try {
            ResolvedReferenceTypeDeclaration type = typeSolver.solveType(member.type());
            for (ResolvedReferenceType ancestor : type.getAllAncestors()) {
                Optional<String> inherited = declarationOf(new Member(ancestor.getQualifiedName(), member.name(), member.parameterTypes()))
                        .flatMap(found -> Sources.commentOf(found.node()));
                if (inherited.isPresent()) {
                    return inherited;
                }
            }
        } catch (RuntimeException e) {
            // an ancestor that is not known
        }
        return Optional.empty();
    }

    Optional<String> markdownOf(Member member) {
        return commentOf(member).map(JavadocMarkdown::of).filter(text -> !text.isEmpty());
    }

    /** The names of the parameters of a method, or an empty list if the source is not there. */
    List<String> parameterNamesOf(Member member) {
        return member.parameterTypes() == null ? List.of()
                : sources.callable(member.type(), member.name(), member.parameterTypes())
                        .map(found -> found.node().getParameters().stream().map(parameter -> parameter.getNameAsString()).toList())
                        .orElseGet(List::of);
    }
}
