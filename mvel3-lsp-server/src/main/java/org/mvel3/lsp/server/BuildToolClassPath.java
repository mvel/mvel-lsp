package org.mvel3.lsp.server;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Runs Maven or Gradle and has it write the class path of a project to a file. The wrapper of the
 * project is used if there is one.
 * <p>
 * This runs the build scripts of the project, so it must only be done for projects that the user
 * trusts. VS Code does not start the extension for others.
 */
final class BuildToolClassPath implements ClassPathLookup {

    private static final boolean WINDOWS = System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win");
    private static final long TIMEOUT_MINUTES = 5;
    private static final int MAX_OUTPUT = 1000;

    @Override
    public List<Path> of(Path buildFile) throws IOException, InterruptedException {
        Path work = Files.createTempDirectory("mvel3-class-path");
        try {
            Path answer = work.resolve("class-path.txt");
            run(command(buildFile, work, answer), buildFile.getParent(), work.resolve("output.txt"));
            return Files.exists(answer) ? paths(Files.readString(answer)) : List.of();
        } finally {
            delete(work);
        }
    }

    private static List<String> command(Path buildFile, Path work, Path answer) throws IOException {
        List<String> command = new ArrayList<>();
        if (WINDOWS) {
            command.addAll(List.of("cmd.exe", "/c")); // mvn and gradle are .cmd and .bat files
        }
        Path project = buildFile.getParent();
        if (buildFile.getFileName().toString().equals("pom.xml")) {
            command.add(tool(project, WINDOWS ? "mvnw.cmd" : "mvnw", "mvn"));
            command.addAll(List.of("--batch-mode", "--quiet", "--non-recursive", "--file", buildFile.toString(),
                    "dependency:build-classpath", "-DincludeScope=test", "-Dmdep.outputFile=" + answer));
        } else {
            Path script = work.resolve("class-path.gradle");
            try (InputStream in = BuildToolClassPath.class.getResourceAsStream("/class-path.gradle")) {
                Files.copy(in, script, StandardCopyOption.REPLACE_EXISTING);
            }
            command.add(tool(project, WINDOWS ? "gradlew.bat" : "gradlew", "gradle"));
            // the task writes where it is told, which the configuration cache would not notice
            command.addAll(List.of("--quiet", "--init-script", script.toString(), "-Dorg.gradle.configuration-cache=false",
                    "-Pmvel3.projectDir=" + project, "-Pmvel3.classPathFile=" + answer, "mvel3ClassPath"));
        }
        return command;
    }

    /** The wrapper in the folder of the project or in one above it, or else the tool that is installed. */
    private static String tool(Path project, String wrapper, String installed) {
        for (Path folder = project; folder != null; folder = folder.getParent()) {
            Path candidate = folder.resolve(wrapper);
            if (Files.isExecutable(candidate)) {
                return candidate.toString();
            }
        }
        return installed;
    }

    private static void run(List<String> command, Path folder, Path output) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(command).directory(folder.toFile())
                .redirectErrorStream(true).redirectOutput(output.toFile());
        // the Java of this program, if the user has not chosen one
        builder.environment().putIfAbsent("JAVA_HOME", System.getProperty("java.home"));
        Process process = builder.start();
        try {
            process.getOutputStream().close();
            if (!process.waitFor(TIMEOUT_MINUTES, TimeUnit.MINUTES)) {
                throw new IOException(name(command) + " did not answer within " + TIMEOUT_MINUTES + " minutes");
            }
        } finally {
            process.descendants().forEach(ProcessHandle::destroy);
            process.destroy();
        }
        if (process.exitValue() != 0) {
            String text = Files.readString(output, Charset.defaultCharset().equals(StandardCharsets.UTF_8)
                    ? StandardCharsets.ISO_8859_1 : Charset.defaultCharset()).strip();
            throw new IOException(name(command) + " failed: "
                    + (text.length() > MAX_OUTPUT ? text.substring(0, MAX_OUTPUT) + "…" : text));
        }
    }

    private static String name(List<String> command) {
        return Path.of(command.get(WINDOWS ? 2 : 0)).getFileName().toString();
    }

    private static List<Path> paths(String classPath) {
        return Pattern.compile(Pattern.quote(File.pathSeparator)).splitAsStream(classPath.strip())
                .filter(path -> !path.isBlank()).map(Path::of).toList();
    }

    private static void delete(Path folder) throws IOException {
        try (Stream<Path> files = Files.walk(folder)) {
            for (Path file : files.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(file);
            }
        }
    }
}
