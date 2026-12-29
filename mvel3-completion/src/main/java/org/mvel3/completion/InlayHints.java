package org.mvel3.completion;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.LambdaExpr;
import com.github.javaparser.ast.stmt.ForEachStmt;
import com.github.javaparser.resolution.TypeSolver;
import com.github.javaparser.resolution.types.ResolvedType;
import org.eclipse.lsp4j.InlayHint;
import org.eclipse.lsp4j.InlayHintKind;
import org.eclipse.lsp4j.Position;
import org.eclipse.lsp4j.Range;

/**
 * Inlay hints that show inferred types: the type of a {@code var} declaration, and the
 * type of a lambda parameter whose type is not written.
 */
final class InlayHints {

    private InlayHints() {
    }

    static List<InlayHint> of(CompilationUnit unit, Positions positions, TypeSolver typeSolver, Range range) {
        List<InlayHint> hints = new ArrayList<>();
        int startOffset = positions.offsetOf(range.getStart());
        int endOffset = positions.offsetOf(range.getEnd());

        for (VariableDeclarator var : unit.findAll(VariableDeclarator.class)) {
            if (!var.getType().isVarType()) {
                continue;
            }
            Integer nameStart = SourceNames.offsetOf(var.getName());
            if (nameStart == null) {
                continue;
            }
            int nameEnd = nameStart + var.getNameAsString().length();
            if (nameEnd < startOffset || nameEnd > endOffset) {
                continue;
            }
            String type = resolveVarType(var, typeSolver);
            if (type != null) {
                InlayHint hint = new InlayHint(positions.positionOf(nameEnd), jsonLeft(": " + type));
                hint.setKind(InlayHintKind.Type);
                hint.setPaddingLeft(false);
                hint.setPaddingRight(true);
                hints.add(hint);
            }
        }

        for (Parameter param : unit.findAll(Parameter.class)) {
            if (!param.getType().isUnknownType() && !param.getType().isVarType()) {
                continue;
            }
            if (!(param.getParentNode().orElse(null) instanceof LambdaExpr lambda)) {
                continue;
            }
            Integer nameOffset = SourceNames.offsetOf(param.getName());
            if (nameOffset == null || nameOffset < startOffset || nameOffset > endOffset) {
                continue;
            }
            String type = NamesInScope.find(lambda.getBody(), param.getNameAsString(), typeSolver)
                    .map(NamesInScope.Found::type).orElse(null);
            if (type != null) {
                InlayHint hint = new InlayHint(positions.positionOf(nameOffset), jsonLeft(type + " "));
                hint.setKind(InlayHintKind.Type);
                hint.setPaddingLeft(false);
                hint.setPaddingRight(false);
                hints.add(hint);
            }
        }

        return hints;
    }

    private static String resolveVarType(VariableDeclarator var, TypeSolver typeSolver) {
        try {
            ResolvedType type = null;
            if (var.getInitializer().isPresent()) {
                type = SemanticAnalyzer.exclusively(() -> {
                    SemanticAnalyzer.registerMvelVisitors();
                    return var.getInitializer().get().calculateResolvedType();
                });
            } else if (var.getParentNode().flatMap(Node::getParentNode).orElse(null) instanceof ForEachStmt forEach) {
                type = SemanticAnalyzer.exclusively(() -> {
                    SemanticAnalyzer.registerMvelVisitors();
                    ResolvedType iterableType = forEach.getIterable().calculateResolvedType();
                    return ResolvedTypes.elementType(iterableType, typeSolver).orElse(null);
                });
            }
            return type == null ? null : MemberItems.describe(ResolvedTypes.valueType(type, typeSolver));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static org.eclipse.lsp4j.jsonrpc.messages.Either<String, List<org.eclipse.lsp4j.InlayHintLabelPart>> jsonLeft(String label) {
        return org.eclipse.lsp4j.jsonrpc.messages.Either.forLeft(label);
    }
}
