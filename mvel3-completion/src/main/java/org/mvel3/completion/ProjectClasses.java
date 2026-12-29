package org.mvel3.completion;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.resolution.TypeSolver;
import com.github.javaparser.symbolsolver.resolution.typesolvers.ClassLoaderTypeSolver;
import com.github.javaparser.symbolsolver.resolution.typesolvers.CombinedTypeSolver;
import com.github.javaparser.symbolsolver.resolution.typesolvers.JavaParserTypeSolver;

/**
 * The classes that a document can use because of the project it belongs to.
 * <p>
 * A type is looked for in the sources first, because they are newer than what was compiled from
 * them, then in the class path of the project, and last among the classes that this program runs
 * with, which are those of the JDK and of MVEL. What was found is remembered: when sources or
 * classes change, make a new instance.
 */
public final class ProjectClasses {

    /** No project: the JDK and MVEL. */
    public static final ProjectClasses NONE = new ProjectClasses(List.of(), List.of(), false);

    private final List<Path> sourceRoots;
    private final List<Path> classPath;
    private final boolean complete;
    private final TypeSolver mvelTypes;
    private TypeSolver typeSolver;
    private Sources sources;
    private TypeIndex typeIndex;

    /**
     * @param sourceRoots folders with Java sources, in the folders of their packages
     * @param classPath   folders with classes, and jars
     */
    public ProjectClasses(List<Path> sourceRoots, List<Path> classPath) {
        this(sourceRoots, classPath, true);
    }

    /**
     * @param complete whether these are all; if not, a type that is not found may still exist
     */
    public ProjectClasses(List<Path> sourceRoots, List<Path> classPath, boolean complete) {
        this(sourceRoots, classPath, complete, null);
    }

    public ProjectClasses(List<Path> sourceRoots, List<Path> classPath, boolean complete, TypeSolver mvelTypes) {
        this.complete = complete;
        this.sourceRoots = List.copyOf(sourceRoots);
        this.classPath = List.copyOf(classPath);
        this.mvelTypes = mvelTypes;
    }

    public List<Path> sourceRoots() {
        return sourceRoots;
    }

    public List<Path> classPath() {
        return classPath;
    }

    public boolean isComplete() {
        return complete;
    }

    synchronized TypeSolver typeSolver() {
        if (typeSolver == null) {
            typeSolver = createTypeSolver();
        }
        return typeSolver;
    }

    /** Where the declarations of the types are written, as far as that is known. */
    synchronized Sources sources() {
        typeSolver();
        return sources;
    }

    /** The names of the types that can be imported. */
    synchronized TypeIndex typeIndex() {
        if (typeIndex == null) {
            typeIndex = new TypeIndex(sourceRoots, classPath);
        }
        return typeIndex;
    }

    private TypeSolver createTypeSolver() {
        CombinedTypeSolver combined = new CombinedTypeSolver();
        ParserConfiguration configuration = new ParserConfiguration()
                .setLanguageLevel(ParserConfiguration.LanguageLevel.BLEEDING_EDGE);
        for (Path root : sourceRoots) {
            if (Files.isDirectory(root)) {
                combined.add(new JavaParserTypeSolver(root, configuration));
            }
        }
        if (mvelTypes != null) {
            combined.add(mvelTypes);
        }
        List<Path> existing = classPath.stream().filter(Files::exists).toList();
        ClassFileTypeSolver classFiles = existing.isEmpty() ? null : new ClassFileTypeSolver(existing);
        if (classFiles != null) {
            combined.add(classFiles);
        }
        sources = new Sources(sourceRoots, classFiles);
        combined.add(new ClassLoaderTypeSolver(ProjectClasses.class.getClassLoader()));
        return combined;
    }
}
