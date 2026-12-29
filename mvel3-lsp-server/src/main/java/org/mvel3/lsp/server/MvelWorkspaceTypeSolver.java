package org.mvel3.lsp.server;

import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.EnumDeclaration;
import com.github.javaparser.ast.body.RecordDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.resolution.TypeSolver;
import com.github.javaparser.resolution.declarations.ResolvedReferenceTypeDeclaration;
import com.github.javaparser.resolution.model.SymbolReference;
import com.github.javaparser.symbolsolver.javaparsermodel.declarations.JavaParserClassDeclaration;
import com.github.javaparser.symbolsolver.javaparsermodel.declarations.JavaParserEnumDeclaration;
import com.github.javaparser.symbolsolver.javaparsermodel.declarations.JavaParserInterfaceDeclaration;
import com.github.javaparser.symbolsolver.javaparsermodel.declarations.JavaParserRecordDeclaration;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class MvelWorkspaceTypeSolver implements TypeSolver {

    private final Map<String, TypeDeclaration<?>> types = new ConcurrentHashMap<>();
    private TypeSolver parent;

    void register(String fqn, TypeDeclaration<?> declaration) {
        types.put(fqn, declaration);
    }

    void remove(String fqn) {
        types.remove(fqn);
    }

    void clear() {
        types.clear();
    }

    @Override
    public TypeSolver getParent() {
        return parent;
    }

    @Override
    public void setParent(TypeSolver parent) {
        this.parent = parent;
    }

    @Override
    public SymbolReference<ResolvedReferenceTypeDeclaration> tryToSolveTypeInModule(
            String qualifiedModuleName, String simpleTypeName) {
        return SymbolReference.unsolved();
    }

    @Override
    public SymbolReference<ResolvedReferenceTypeDeclaration> tryToSolveType(String name) {
        TypeDeclaration<?> decl = types.get(name);
        if (decl == null) {
            return SymbolReference.unsolved();
        }
        TypeSolver solver = parent != null ? parent : this;
        if (decl instanceof EnumDeclaration ed) {
            return SymbolReference.solved(new JavaParserEnumDeclaration(ed, solver));
        }
        if (decl instanceof ClassOrInterfaceDeclaration cid) {
            ResolvedReferenceTypeDeclaration resolved = cid.isInterface()
                    ? new JavaParserInterfaceDeclaration(cid, solver)
                    : new JavaParserClassDeclaration(cid, solver);
            return SymbolReference.solved(resolved);
        }
        if (decl instanceof RecordDeclaration rd) {
            return SymbolReference.solved(new JavaParserRecordDeclaration(rd, solver));
        }
        return SymbolReference.unsolved();
    }
}
