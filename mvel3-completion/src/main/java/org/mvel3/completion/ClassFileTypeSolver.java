package org.mvel3.completion;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.github.javaparser.resolution.TypeSolver;
import com.github.javaparser.resolution.declarations.ResolvedReferenceTypeDeclaration;
import com.github.javaparser.resolution.model.SymbolReference;
import com.github.javaparser.symbolsolver.javassistmodel.JavassistFactory;
import javassist.ClassPath;
import javassist.ClassPool;
import javassist.CtClass;
import javassist.NotFoundException;

/**
 * Finds types in jars and in folders of classes, by reading the class files.
 * <p>
 * The classes are not loaded into this program: a project may be compiled for a newer Java than the
 * one that runs here, and one class that is missing in its class path would make the others unusable.
 */
final class ClassFileTypeSolver implements TypeSolver {

    private final ClassPool classes = new ClassPool();
    private final Map<Path, ClassPath> ofProject = new LinkedHashMap<>();
    private TypeSolver parent;

    ClassFileTypeSolver(List<Path> classPath) {
        for (Path path : classPath) {
            try {
                ofProject.put(path, Files.isDirectory(path) ? classes.appendClassPath(path.toString())
                        : classes.appendClassPath(new JarClasses(path)));
            } catch (NotFoundException | IOException e) {
                throw new IllegalArgumentException("Not usable in a class path: " + path, e);
            }
        }
        // for what the classes of the project extend
        classes.appendSystemPath();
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
    public SymbolReference<ResolvedReferenceTypeDeclaration> tryToSolveType(String name) {
        // a.b.Outer.Inner is the file a/b/Outer$Inner.class
        for (String binaryName = name; ; ) {
            CtClass found = isInClassPath(binaryName) ? classes.getOrNull(binaryName) : null;
            if (found != null) {
                return SymbolReference.solved(JavassistFactory.toTypeDeclaration(found, getRoot()));
            }
            int dot = binaryName.lastIndexOf('.');
            if (dot < 0) {
                return SymbolReference.unsolved();
            }
            binaryName = binaryName.substring(0, dot) + '$' + binaryName.substring(dot + 1);
        }
    }

    @Override
    public SymbolReference<ResolvedReferenceTypeDeclaration> tryToSolveTypeInModule(String qualifiedModuleName, String simpleTypeName) {
        return SymbolReference.unsolved(); // the JDK and the sources answer "import module"
    }

    /** The classes of the JDK are left to the solver that knows them as they are loaded here. */
    private boolean isInClassPath(String binaryName) {
        return ofProject.values().stream().anyMatch(path -> path.find(binaryName) != null);
    }

    /** The jar that has a top-level type, or null if it is in none of the class path. */
    Path jarOf(String name) {
        return ofProject.entrySet().stream().filter(entry -> entry.getValue().find(name) != null)
                .map(Map.Entry::getKey).filter(Files::isRegularFile).findFirst().orElse(null);
    }
}
