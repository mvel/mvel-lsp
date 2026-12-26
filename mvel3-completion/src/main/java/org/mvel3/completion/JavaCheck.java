package org.mvel3.completion;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.NestingKind;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.StandardLocation;
import javax.tools.ToolProvider;

import com.sun.source.util.JavacTask;

/** Asks the Java compiler what is wrong with a source, without making classes of it. */
final class JavaCheck {

    /** @param code what the compiler calls the error, without {@code compiler.err.} */
    record Problem(String code, String message, int start, int position, int end) {
    }

    private static final String ERROR = "compiler.err.";

    private JavaCheck() {
    }

    /** A Java runtime that is no JDK has no compiler. */
    static boolean isPossible() {
        return ToolProvider.getSystemJavaCompiler() != null;
    }

    static List<Problem> problemsOf(String source, ProjectClasses project) {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        JavaFileObject file = new Source(source);
        try (StandardJavaFileManager files = compiler.getStandardFileManager(diagnostics, Locale.ENGLISH, StandardCharsets.UTF_8)) {
            files.setLocation(StandardLocation.CLASS_PATH, classPath(project));
            // or else javac looks for plugins in the class path: it would run code of the project's
            // libraries, and keep their jars open
            files.setLocation(StandardLocation.ANNOTATION_PROCESSOR_PATH, List.of());
            List<File> sourceRoots = existing(project.sourceRoots());
            if (!sourceRoots.isEmpty()) {
                files.setLocation(StandardLocation.SOURCE_PATH, sourceRoots);
            }
            JavacTask task = (JavacTask) compiler.getTask(null, files, diagnostics,
                    List.of("-proc:none", "-Xlint:none", "-implicit:none", "-Xmaxerrs", "1000"), null, List.of(file));
            task.analyze();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return diagnostics.getDiagnostics().stream()
                .filter(diagnostic -> diagnostic.getKind() == Diagnostic.Kind.ERROR && diagnostic.getCode().startsWith(ERROR)
                        && isIn(file, diagnostic.getSource()) && diagnostic.getStartPosition() != Diagnostic.NOPOS)
                .map(diagnostic -> new Problem(diagnostic.getCode().substring(ERROR.length()), diagnostic.getMessage(Locale.ENGLISH),
                        (int) diagnostic.getStartPosition(), (int) diagnostic.getPosition(), (int) diagnostic.getEndPosition()))
                .toList();
    }

    /** The compiler wraps the files that it is given. */
    private static boolean isIn(JavaFileObject file, JavaFileObject source) {
        return source != null && source.toUri().equals(file.toUri());
    }

    /** The project first; then what this program runs with, which has the classes of MVEL. */
    private static List<File> classPath(ProjectClasses project) {
        List<File> classPath = new ArrayList<>(existing(project.classPath()));
        for (String entry : System.getProperty("java.class.path", "").split(File.pathSeparator)) {
            if (!entry.isEmpty()) {
                classPath.add(new File(entry));
            }
        }
        return classPath;
    }

    private static List<File> existing(List<Path> paths) {
        return paths.stream().filter(Files::exists).map(Path::toFile).toList();
    }

    private static final class Source extends SimpleJavaFileObject {

        private final String text;

        Source(String text) {
            super(URI.create("mvel:///Document.java"), Kind.SOURCE);
            this.text = text;
        }

        @Override
        public CharSequence getCharContent(boolean ignoreEncodingErrors) {
            return text;
        }

        /** The document may be called what it likes. */
        @Override
        public boolean isNameCompatible(String simpleName, Kind kind) {
            return true;
        }

        @Override
        public NestingKind getNestingKind() {
            return null;
        }

        @Override
        public Modifier getAccessLevel() {
            return null;
        }
    }
}
