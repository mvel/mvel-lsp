package org.mvel3.lsp.server;

import java.io.IOException;
import java.net.URI;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystemNotFoundException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import org.mvel3.completion.ProjectClasses;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Knows which project a document belongs to, and where the classes of that project are.
 * <p>
 * The project is the nearest folder around the document that has a Maven or Gradle build file. Its
 * sources and compiled classes, and those of the other modules of the same build, are found where the
 * build tool puts them by convention. The libraries are found by asking the build tool, once, in the
 * background. What the user configures comes on top of that.
 */
final class Projects {

    private static final Logger logger = LoggerFactory.getLogger(Projects.class);

    private static final List<String> BUILD_FILES = List.of("pom.xml", "build.gradle", "build.gradle.kts");
    private static final Set<String> NOT_SEARCHED = Set.of("node_modules", "target", "build", "out", "bin", "src");
    private static final int MAX_MODULE_DEPTH = 6;

    /** Folders of sources in a module, and folders whose subfolders are such. */
    private static final List<String> SOURCE_FOLDERS = List.of("src/main/java", "src/test/java");
    private static final List<String> PARENTS_OF_SOURCE_FOLDERS = List.of("target/generated-sources", "target/generated-test-sources");
    private static final String GRADLE_GENERATED_SOURCES = "build/generated/sources"; // <generator>/java/<source set>
    private static final List<String> CLASS_FOLDERS = List.of("target/classes", "target/test-classes",
            "build/classes/java/main", "build/classes/java/test", "build/classes/kotlin/main", "build/classes/groovy/main");

    /**
     * What the user configures.
     *
     * @param classPath  jars and folders of classes; {@code folder/*} is all jars in a folder
     * @param sourcePath folders of sources
     * @param detect     whether Maven or Gradle may be run to find the libraries
     */
    record Settings(List<String> classPath, List<String> sourcePath, boolean detect) {
        static final Settings DEFAULT = new Settings(List.of(), List.of(), false);
    }

    private final ClassPathLookup buildTool;
    private final Consumer<String> log;
    private final com.github.javaparser.resolution.TypeSolver mvelTypes;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "mvel-class-path");
        thread.setDaemon(true);
        return thread;
    });

    private volatile Runnable listener = () -> { };
    private List<Path> workspaceFolders = List.of();
    private Settings settings = Settings.DEFAULT;
    /** By build file: what the build tool said, or nothing if it failed. */
    private final Map<Path, CompletableFuture<Optional<List<Path>>>> libraries = new HashMap<>();
    /** By build file, or by {@code null} for documents outside of any project. */
    private final Map<Path, ProjectClasses> projects = new HashMap<>();

    /**
     * @param log receives what the user may want to know about the search for classes
     */
    Projects(ClassPathLookup buildTool, Consumer<String> log) {
        this(buildTool, log, null);
    }

    Projects(ClassPathLookup buildTool, Consumer<String> log, com.github.javaparser.resolution.TypeSolver mvelTypes) {
        this.buildTool = buildTool;
        this.log = log;
        this.mvelTypes = mvelTypes;
    }

    /** @param listener is told when the classes of a document may be others than before */
    void onChange(Runnable listener) {
        this.listener = listener;
    }

    synchronized void setWorkspaceFolders(List<Path> folders) {
        workspaceFolders = List.copyOf(folders);
        projects.clear();
        listener.run();
    }

    synchronized List<Path> workspaceFolders() {
        return workspaceFolders;
    }

    synchronized void setSettings(Settings newSettings) {
        if (!newSettings.equals(settings)) {
            settings = newSettings;
            projects.clear();
            listener.run();
        }
    }

    /** Has to be told about every build file, source, class file and jar that changes in the workspace. */
    synchronized void fileChanged(String uri) {
        String name = uri.substring(uri.lastIndexOf('/') + 1);
        if (name.equals("pom.xml") || name.endsWith(".gradle") || name.endsWith(".gradle.kts")) {
            libraries.clear(); // of all modules: they inherit from each other
        }
        projects.clear();
        listener.run();
    }

    /** The classes for a document, when the build tool has answered. */
    CompletableFuture<ProjectClasses> of(String uri) {
        return librariesOf(uri).thenApply(ignored -> now(uri));
    }

    /** The classes for a document as far as they are known yet. This does not wait for the build tool. */
    synchronized ProjectClasses now(String uri) {
        Path buildFile = buildFileOf(uri).orElse(null);
        CompletableFuture<Optional<List<Path>>> found = librariesOf(uri);
        if (!found.isDone()) {
            return classes(buildFile, Optional.empty());
        }
        return projects.computeIfAbsent(buildFile, key -> classes(buildFile, found.join()));
    }

    private synchronized CompletableFuture<Optional<List<Path>>> librariesOf(String uri) {
        Optional<Path> buildFile = settings.detect() ? buildFileOf(uri) : Optional.empty();
        return buildFile.map(file -> libraries.computeIfAbsent(file, this::askBuildTool))
                .orElseGet(() -> CompletableFuture.completedFuture(Optional.empty()));
    }

    private CompletableFuture<Optional<List<Path>>> askBuildTool(Path buildFile) {
        CompletableFuture<Optional<List<Path>>> answer = CompletableFuture.supplyAsync(() -> {
            try {
                log.accept("Looking for the class path of " + buildFile);
                List<Path> found = buildTool.of(buildFile);
                log.accept("The class path of " + buildFile + " has " + found.size() + " entries");
                return Optional.of(found);
            } catch (IOException | RuntimeException e) {
                logger.warn("No class path for {}", buildFile, e);
                log.accept("The libraries of " + buildFile + " are not known, only its sources and classes. " + e.getMessage());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return Optional.empty();
        }, executor);
        answer.thenRun(() -> listener.run());
        return answer;
    }

    // ---- where things are ----------------------------------------------------------------------

    /** @param libraries what the build tool found, if it has been asked and has answered */
    private ProjectClasses classes(Path buildFile, Optional<List<Path>> libraries) {
        Set<Path> sources = new LinkedHashSet<>();
        Set<Path> classPath = new LinkedHashSet<>();
        settings.sourcePath().forEach(path -> sources.addAll(resolve(path)));
        settings.classPath().forEach(path -> classPath.addAll(resolve(path)));
        if (buildFile != null) {
            for (Path module : modulesAround(buildFile)) {
                sources.addAll(sourceFoldersOf(module));
                CLASS_FOLDERS.stream().map(module::resolve).filter(Files::isDirectory).forEach(classPath::add);
            }
        }
        libraries.ifPresent(classPath::addAll);
        return new ProjectClasses(List.copyOf(sources), List.copyOf(classPath), libraries.isPresent(), mvelTypes);
    }

    /** The paths that an entry of the settings stands for, in the workspace folder that has it. */
    private List<Path> resolve(String entry) {
        boolean allJars = entry.endsWith("/*") || entry.endsWith("\\*");
        String path = allJars ? entry.substring(0, entry.length() - 2) : entry;
        List<Path> candidates = new ArrayList<>();
        try {
            if (Path.of(path).isAbsolute()) {
                candidates.add(Path.of(path));
            } else {
                workspaceFolders.forEach(folder -> candidates.add(folder.resolve(path).normalize()));
            }
        } catch (IllegalArgumentException e) {
            log.accept("Not a path: " + entry);
        }
        List<Path> existing = candidates.stream().filter(Files::exists).toList();
        if (existing.isEmpty()) {
            log.accept("Not found: " + entry);
        }
        return allJars ? existing.stream().flatMap(folder -> list(folder, "*.jar").stream()).toList() : existing;
    }

    private static List<Path> sourceFoldersOf(Path module) {
        List<Path> folders = new ArrayList<>();
        SOURCE_FOLDERS.forEach(path -> folders.add(module.resolve(path)));
        PARENTS_OF_SOURCE_FOLDERS.forEach(path -> folders.addAll(list(module.resolve(path), "*")));
        for (Path generator : list(module.resolve(GRADLE_GENERATED_SOURCES), "*")) {
            folders.addAll(list(generator.resolve("java"), "*"));
        }
        return folders.stream().filter(Files::isDirectory).toList();
    }

    private Optional<Path> buildFileOf(String uri) {
        Path document = toPath(uri);
        if (document == null) {
            return Optional.empty();
        }
        Path limit = workspaceFolderOf(document);
        for (Path folder = document.getParent(); folder != null; folder = folder.getParent()) {
            Optional<Path> buildFile = buildFileIn(folder);
            if (buildFile.isPresent() || folder.equals(limit)) {
                return buildFile;
            }
        }
        return Optional.empty();
    }

    /** The module of a build file, and after it the other modules of the build that it is part of. */
    private Set<Path> modulesAround(Path buildFile) {
        Path module = buildFile.getParent();
        Path limit = workspaceFolderOf(buildFile);
        Path root = module;
        for (Path folder = module.getParent(); folder != null && !module.equals(limit); folder = folder.getParent()) {
            if (buildFileIn(folder).isPresent()) {
                root = folder;
            } else if (limit == null) {
                break; // outside of the workspace, only as far as one build file is above the other
            }
            if (folder.equals(limit)) {
                break;
            }
        }
        Set<Path> modules = new LinkedHashSet<>(List.of(module));
        try {
            Path start = root;
            Files.walkFileTree(root, Set.of(), MAX_MODULE_DEPTH, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path folder, BasicFileAttributes attributes) {
                    String name = String.valueOf(folder.getFileName());
                    if (!folder.equals(start) && (NOT_SEARCHED.contains(name) || name.startsWith("."))) {
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    if (buildFileIn(folder).isPresent()) {
                        modules.add(folder);
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException e) {
                    return FileVisitResult.CONTINUE; // not readable: nothing for us
                }
            });
        } catch (IOException e) {
            logger.warn("Looking for modules in {} failed", root, e);
        }
        return modules;
    }

    private Path workspaceFolderOf(Path path) {
        return workspaceFolders.stream().filter(path::startsWith).findFirst().orElse(null);
    }

    private static Optional<Path> buildFileIn(Path folder) {
        return BUILD_FILES.stream().map(folder::resolve).filter(Files::isRegularFile).findFirst();
    }

    private static List<Path> list(Path folder, String pattern) {
        List<Path> entries = new ArrayList<>();
        if (Files.isDirectory(folder)) {
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder, pattern)) {
                stream.forEach(entries::add);
            } catch (IOException e) {
                logger.warn("Reading {} failed", folder, e);
            }
        }
        entries.sort(null); // the order of a file system is not the same everywhere
        return entries;
    }

    /** The file of a document, or {@code null} if it is none, like a new document that is not saved. */
    static Path toPath(String uri) {
        try {
            URI parsed = URI.create(uri);
            return "file".equals(parsed.getScheme()) ? Path.of(parsed) : null;
        } catch (IllegalArgumentException | FileSystemNotFoundException e) {
            return null;
        }
    }
}
