package org.mvel3.completion;

import java.io.IOException;
import java.lang.module.ModuleDescriptor;
import java.lang.module.ModuleFinder;
import java.net.URI;
import java.nio.file.FileSystems;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import java.util.zip.ZipFile;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The names of all types that a document could import: those of the project, of its libraries, and
 * of the packages of the JDK that are meant for everybody. Only names are read, no classes; whether
 * a type is public has to be asked for the few that are of interest.
 */
final class TypeIndex {

    private static final Logger logger = LoggerFactory.getLogger(TypeIndex.class);

    /** The names in a jar do not change until the jar does. They are shared by all projects. */
    private static final Map<Path, Jar> JARS = new ConcurrentHashMap<>();

    private record Jar(long modified, List<String> names) {
    }

    /** Loaded when it is needed first. */
    private static final class Jdk {
        private static final List<String> NAMES = namesInJdk();
    }

    /** The types of the project, and the others by their qualified names. */
    private final Set<String> ofProject = new LinkedHashSet<>();
    private final Set<String> names = new LinkedHashSet<>();

    TypeIndex(List<Path> sourceRoots, List<Path> classPath) {
        for (Path root : sourceRoots) {
            ofProject.addAll(namesInFolder(root, ".java"));
        }
        for (Path path : classPath) {
            if (Files.isDirectory(path)) {
                ofProject.addAll(namesInFolder(path, ".class"));
            } else if (Files.isRegularFile(path)) {
                names.addAll(namesInJar(path));
            }
        }
        names.addAll(ofProject);
        names.addAll(Jdk.NAMES);
    }

    /**
     * The types whose simple name starts with a prefix, whatever its case after the first letter, or whose capitals do:
     * {@code LoDa} is {@code LocalDate}. The most likely ones come first.
     */
    List<String> startingWith(String prefix) {
        List<String> found = new ArrayList<>();
        for (String name : names) {
            if (matches(simpleName(name), prefix)) {
                found.add(name);
            }
        }
        found.sort(Comparator.comparing((String name) -> !simpleName(name).startsWith(prefix))
                .thenComparing(this::rank).thenComparing(name -> simpleName(name).length()).thenComparing(name -> name));
        return found;
    }

    boolean contains(String qualifiedName) {
        return names.contains(qualifiedName);
    }

    /** The types with a simple name, the most likely first. */
    List<String> named(String simpleName) {
        return names.stream().filter(name -> simpleName(name).equals(simpleName))
                .sorted(Comparator.comparing(this::rank).thenComparing(name -> name)).toList();
    }

    /** How far away a type is: 0 in the project, then the JDK's everyday packages, then the rest. */
    int rank(String name) {
        if (ofProject.contains(name)) {
            return 0;
        }
        return name.matches("java\\.(lang|util|time|math|io|text)\\.[A-Z].*") ? 1 : name.startsWith("java.") ? 3 : 2;
    }

    /** What can follow a package name and a dot: packages, which have the value false, and types. */
    Map<String, Boolean> childrenOf(String packageName) {
        String prefix = packageName.isEmpty() ? "" : packageName + ".";
        Map<String, Boolean> children = new TreeMap<>();
        for (String name : names) {
            if (name.startsWith(prefix)) {
                int dot = name.indexOf('.', prefix.length());
                children.merge(dot < 0 ? name.substring(prefix.length()) : name.substring(prefix.length(), dot), dot < 0, Boolean::logicalOr);
            }
        }
        return children;
    }

    static String simpleName(String qualifiedName) {
        return qualifiedName.substring(qualifiedName.lastIndexOf('.') + 1);
    }

    private static boolean matches(String name, String prefix) {
        if (prefix.isEmpty() || name.charAt(0) != prefix.charAt(0)) {
            return false; // a small letter starts a variable, not a type
        }
        if (name.regionMatches(true, 0, prefix, 0, prefix.length())) {
            return true;
        }
        // LoDa, CHM: each part that starts with a capital is the start of a part of the name
        int position = 0;
        for (int start = 0; start < prefix.length(); ) {
            int end = start + 1;
            while (end < prefix.length() && !Character.isUpperCase(prefix.charAt(end))) {
                end++;
            }
            String part = prefix.substring(start, end);
            position = start == 0 ? (name.startsWith(part) ? 0 : -1) : name.indexOf(part, position);
            if (position < 0 || !Character.isUpperCase(part.charAt(0))) {
                return false;
            }
            position += part.length();
            start = end;
        }
        return true;
    }

    // ---- reading names --------------------------------------------------------------------------

    private static List<String> namesInFolder(Path root, String extension) {
        List<String> names = new ArrayList<>();
        if (Files.isDirectory(root)) {
            try {
                Files.walkFileTree(root, new SimpleFileVisitor<>() {
                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                        add(names, root.relativize(file).toString().replace('\\', '/'), extension);
                        return FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult visitFileFailed(Path file, IOException e) {
                        return FileVisitResult.CONTINUE;
                    }
                });
            } catch (IOException e) {
                logger.warn("Cannot read {}", root, e);
            }
        }
        return names;
    }

    private static List<String> namesInJar(Path jar) {
        try {
            long modified = Files.getLastModifiedTime(jar).toMillis();
            Jar known = JARS.get(jar);
            if (known == null || known.modified() != modified) {
                List<String> names = new ArrayList<>();
                try (ZipFile zip = new ZipFile(jar.toFile())) {
                    zip.stream().forEach(entry -> add(names, entry.getName(), ".class"));
                }
                known = new Jar(modified, List.copyOf(names));
                JARS.put(jar, known);
            }
            return known.names();
        } catch (IOException e) {
            logger.warn("Cannot read {}", jar, e);
            return List.of();
        }
    }

    /** The types in the packages that {@code java.} modules export to everybody. */
    private static List<String> namesInJdk() {
        List<String> names = new ArrayList<>();
        Path modules = FileSystems.getFileSystem(URI.create("jrt:/")).getPath("/modules");
        ModuleFinder.ofSystem().findAll().stream().map(module -> module.descriptor())
                .filter(module -> module.name().startsWith("java.")).sorted(Comparator.comparing(ModuleDescriptor::name))
                .forEach(module -> new TreeSet<>(module.exports()).stream().filter(exported -> !exported.isQualified()).forEach(exported -> {
                    String folder = exported.source().replace('.', '/');
                    try (Stream<Path> files = Files.list(modules.resolve(module.name()).resolve(folder))) {
                        files.sorted().forEach(file -> add(names, folder + "/" + file.getFileName(), ".class"));
                    } catch (IOException e) {
                        logger.warn("Cannot read {} of the JDK", folder, e);
                    }
                }));
        return names;
    }

    private static void add(Collection<String> names, String path, String extension) {
        if (path.endsWith(extension) && path.indexOf('$') < 0 && !path.endsWith("-info" + extension)
                && !path.startsWith("META-INF/") && path.indexOf('/') > 0) {
            names.add(path.substring(0, path.length() - extension.length()).replace('/', '.'));
        }
    }
}
