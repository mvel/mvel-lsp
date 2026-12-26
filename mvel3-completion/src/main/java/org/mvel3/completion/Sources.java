package org.mvel3.completion;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.NodeList;
import com.github.javaparser.ast.body.BodyDeclaration;
import com.github.javaparser.ast.body.CallableDeclaration;
import com.github.javaparser.ast.body.EnumDeclaration;
import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.nodeTypes.NodeWithJavadoc;
import com.github.javaparser.ast.expr.SimpleName;
import org.eclipse.lsp4j.Location;
import org.eclipse.lsp4j.Position;
import org.eclipse.lsp4j.Range;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Finds the Java source of a type: in the source folders of the project, in the
 * {@code -sources.jar} of a library, or in the {@code src.zip} of the JDK.
 */
final class Sources {

    private static final Logger logger = LoggerFactory.getLogger(Sources.class);

    /** How many files are kept read; asking again for the same type is what happens while typing. */
    private static final int MAX_CACHED = 50;

    /** Holds the files that were copied out of archives, until the program ends. */
    private static Path copies;

    /** A source file. The entry is null for one that is not inside an archive. */
    record Source(Path file, String entry, String text, CompilationUnit unit) {
    }

    /** A declaration in a source file. */
    record Declared<N extends Node>(Source source, N node) {
    }

    private final List<Path> roots;
    private final ClassFileTypeSolver classFiles;
    private final Map<String, Optional<Source>> byPlace = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Optional<Source>> eldest) {
            return size() > MAX_CACHED;
        }
    };

    /** @param classFiles knows which jar a type of a library comes from; may be null */
    Sources(List<Path> roots, ClassFileTypeSolver classFiles) {
        this.roots = roots;
        this.classFiles = classFiles;
    }

    /** The declaration of a type, by its name as it is written in Java: {@code java.util.Map.Entry}. */
    Optional<Declared<TypeDeclaration<?>>> type(String qualifiedName) {
        // which part of the name is the package is not said: a.b.C, or a type C in a type b
        String[] names = qualifiedName.split("\\.");
        for (int nested = 0; nested < names.length; nested++) {
            int topLevel = names.length - nested - 1;
            String path = String.join("/", List.of(names).subList(0, topLevel + 1)) + ".java";
            Optional<Source> source = source(path, String.join(".", List.of(names).subList(0, topLevel + 1)));
            if (source.isPresent()) {
                return declaration(source.get(), List.of(names).subList(topLevel, names.length));
            }
        }
        return Optional.empty();
    }

    private static Optional<Declared<TypeDeclaration<?>>> declaration(Source source, List<String> names) {
        NodeList<? extends Node> candidates = source.unit().getTypes();
        TypeDeclaration<?> found = null;
        for (String name : names) {
            found = null;
            for (Node candidate : candidates) {
                if (candidate instanceof TypeDeclaration<?> type && type.getNameAsString().equals(name)) {
                    found = type;
                }
            }
            if (found == null) {
                return Optional.empty();
            }
            candidates = found.getMembers();
        }
        return Optional.of(new Declared<>(source, found));
    }

    /**
     * The declaration of a method or a constructor.
     *
     * @param parameterTypes the simple names of the types, without type arguments
     */
    Optional<Declared<CallableDeclaration<?>>> callable(String typeName, String name, List<String> parameterTypes) {
        return type(typeName).flatMap(type -> {
            List<CallableDeclaration<?>> candidates = new ArrayList<>();
            for (BodyDeclaration<?> member : type.node().getMembers()) {
                if (member instanceof CallableDeclaration<?> callable && callable.getNameAsString().equals(name)
                        && callable.getParameters().size() == parameterTypes.size()) {
                    candidates.add(callable);
                }
            }
            return candidates.stream().filter(candidate -> typesOf(candidate).equals(parameterTypes)).findFirst()
                    // a type variable is erased in a class file
                    .or(() -> candidates.size() == 1 ? Optional.of(candidates.get(0)) : Optional.empty())
                    .map(callable -> new Declared<>(type.source(), callable));
        });
    }

    private static List<String> typesOf(CallableDeclaration<?> callable) {
        return callable.getParameters().stream()
                .map((Parameter parameter) -> simpleName(parameter.getType().asString()) + (parameter.isVarArgs() ? "[]" : "")).toList();
    }

    /** {@code List} for {@code java.util.List<String>}. */
    static String simpleName(String type) {
        String erased = type.replaceAll("<.*>", "").replace("...", "[]").replaceAll("@\\S+\\s+", "");
        return erased.substring(erased.lastIndexOf('.') + 1).strip();
    }

    /** The declaration of a field or of an enum constant. */
    Optional<Declared<BodyDeclaration<?>>> field(String typeName, String name) {
        return type(typeName).flatMap(type -> {
            Optional<BodyDeclaration<?>> field = type.node().getFieldByName(name).map(found -> found);
            if (field.isEmpty() && type.node() instanceof EnumDeclaration enumeration) {
                field = enumeration.getEntries().stream().filter(entry -> entry.getNameAsString().equals(name))
                        .<BodyDeclaration<?>>map(entry -> entry).findFirst();
            }
            return field.map(node -> new Declared<>(type.source(), node));
        });
    }

    /** The text of the Javadoc comment of a declaration, without its stars. */
    static Optional<String> commentOf(Node declaration) {
        if (declaration instanceof NodeWithJavadoc<?> documented) {
            return documented.getJavadocComment().map(comment -> comment.getContent()
                    .replaceAll("(?m)^[ \\t]*\\*+ ?", "").replace("\r", "").strip()).filter(text -> !text.isEmpty());
        }
        return Optional.empty();
    }

    /**
     * Where the name of a declaration is. For a source that is inside an archive, that is in a copy
     * of it, because an editor cannot open the one in the archive.
     */
    static Optional<Location> locationOf(Declared<? extends Node> declared, String name) {
        Node node = declared.node();
        Optional<com.github.javaparser.Range> place = node.findFirst(SimpleName.class, found -> found.getIdentifier().equals(name))
                .flatMap(Node::getRange).or(node::getRange);
        try {
            Path file = fileOf(declared.source());
            return place.map(range -> new Location(file.toUri().toString(), new Range(
                    new Position(range.begin.line - 1, range.begin.column - 1), new Position(range.end.line - 1, range.end.column))));
        } catch (IOException e) {
            logger.warn("Cannot copy {} out of {}", declared.source().entry(), declared.source().file(), e);
            return Optional.empty();
        }
    }

    private static Path fileOf(Source source) throws IOException {
        if (source.entry() == null) {
            return source.file();
        }
        Path archive = copies().resolve(source.file().getFileName() + "-" + Integer.toHexString(source.file().hashCode())).normalize();
        Path copy = archive.resolve(source.entry()).normalize();
        if (!copy.startsWith(archive)) {
            throw new IOException("Not a name of a file: " + source.entry());
        }
        if (!Files.exists(copy)) {
            Files.createDirectories(copy.getParent());
            Files.writeString(copy, source.text());
            copy.toFile().setReadOnly(); // nothing would come of changing it
        }
        return copy;
    }

    private static synchronized Path copies() throws IOException {
        if (copies == null) {
            Path folder = Files.createTempDirectory("mvel3-sources");
            Runtime.getRuntime().addShutdownHook(new Thread(() -> delete(folder)));
            copies = folder;
        }
        return copies;
    }

    private static void delete(Path folder) {
        try (Stream<Path> files = Files.walk(folder)) {
            files.sorted(Comparator.reverseOrder()).forEach(file -> {
                file.toFile().setWritable(true); // Windows deletes no file that is read-only
                file.toFile().delete();
            });
        } catch (IOException e) {
            logger.debug("Cannot delete {}", folder, e);
        }
    }

    // ---- files ----------------------------------------------------------------------------------

    private Optional<Source> source(String path, String typeName) {
        for (Path root : roots) {
            Path file = root.resolve(path);
            if (Files.isRegularFile(file)) {
                return byPlace.computeIfAbsent(file.toString(), key -> read(file));
            }
        }
        Path jar = classFiles == null ? null : classFiles.jarOf(typeName);
        if (jar != null) {
            return sourcesOf(jar).flatMap(archive -> byPlace.computeIfAbsent(archive + "!" + path, key -> read(archive, path)));
        }
        return moduleOfJdk(typeName).flatMap(module -> {
            Path archive = Path.of(System.getProperty("java.home"), "lib", "src.zip");
            String entry = module + "/" + path;
            return byPlace.computeIfAbsent(archive + "!" + entry, key -> read(archive, entry));
        });
    }

    private static Optional<String> moduleOfJdk(String typeName) {
        try {
            return Optional.ofNullable(Class.forName(typeName, false, ClassLoader.getPlatformClassLoader()).getModule().getName());
        } catch (ClassNotFoundException | LinkageError e) {
            return Optional.empty();
        }
    }

    /** {@code a-1.0-sources.jar}: next to {@code a-1.0.jar} as Maven has it, or in a folder beside it as Gradle has it. */
    private static Optional<Path> sourcesOf(Path jar) {
        String name = jar.getFileName().toString().replaceFirst("\\.jar$", "-sources.jar");
        Path sibling = jar.resolveSibling(name);
        if (Files.isRegularFile(sibling)) {
            return Optional.of(sibling);
        }
        Path version = jar.toAbsolutePath().getParent().getParent();
        if (version != null && jar.toString().contains("files-2.1")) {
            try (DirectoryStream<Path> hashes = Files.newDirectoryStream(version)) {
                for (Path hash : hashes) {
                    if (Files.isRegularFile(hash.resolve(name))) {
                        return Optional.of(hash.resolve(name));
                    }
                }
            } catch (IOException e) {
                logger.debug("No sources beside {}", jar, e);
            }
        }
        return Optional.empty();
    }

    private static Optional<Source> read(Path file) {
        try {
            return parse(file, null, Files.readString(file));
        } catch (IOException e) {
            logger.debug("Cannot read {}", file, e);
            return Optional.empty();
        }
    }

    private static Optional<Source> read(Path archive, String entry) {
        if (!Files.isRegularFile(archive)) {
            return Optional.empty();
        }
        try (ZipFile zip = new ZipFile(archive.toFile())) {
            ZipEntry found = zip.getEntry(entry);
            if (found == null) {
                return Optional.empty();
            }
            try (InputStream in = zip.getInputStream(found)) {
                return parse(archive, entry, new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            logger.debug("Cannot read {} in {}", entry, archive, e);
            return Optional.empty();
        }
    }

    private static Optional<Source> parse(Path file, String entry, String text) {
        ParserConfiguration configuration = new ParserConfiguration()
                .setLanguageLevel(ParserConfiguration.LanguageLevel.BLEEDING_EDGE);
        return new JavaParser(configuration).parse(text).getResult().map(unit -> new Source(file, entry, text, unit));
    }
}
