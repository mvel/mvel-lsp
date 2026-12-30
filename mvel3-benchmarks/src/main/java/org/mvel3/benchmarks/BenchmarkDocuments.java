package org.mvel3.benchmarks;

import org.eclipse.lsp4j.Position;
import org.mvel3.completion.ProjectClasses;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public final class BenchmarkDocuments {

    private BenchmarkDocuments() {}

    public static String scriptOfSize(int lines) {
        StringBuilder sb = new StringBuilder();
        sb.append("import org.mvel3.domain.Person;\n");
        sb.append("import org.mvel3.domain.Address;\n");
        sb.append("import java.util.List;\n\n");
        sb.append("class Bench {\n");
        sb.append("    void run(Person patient, List<Person> waiting) {\n");
        int statementsNeeded = Math.max(1, (lines - 8) / 3);
        for (int i = 0; i < statementsNeeded; i++) {
            sb.append("        var city").append(i).append(" = patient.address.city;\n");
            sb.append("        if (city").append(i).append(" != null) { waiting.add(patient); }\n");
            sb.append("        patient.age = ").append(i).append(";\n");
        }
        sb.append("    }\n");
        sb.append("}\n");
        return sb.toString();
    }

    public static String compilationUnitOfSize(int lines) {
        return scriptOfSize(lines);
    }

    public static void workspaceOfSize(int fileCount, Path tempDir) {
        try {
            for (int i = 0; i < fileCount; i++) {
                Path dir = tempDir.resolve("pkg" + (i / 10));
                Files.createDirectories(dir);
                StringBuilder sb = new StringBuilder();
                if (i > 0) {
                    sb.append("import pkg").append((i - 1) / 10)
                      .append(".File").append(i - 1).append(";\n\n");
                }
                sb.append("class File").append(i).append(" {\n");
                sb.append("    String name = \"file").append(i).append("\";\n");
                sb.append("    int value = ").append(i).append(";\n");
                if (i > 0) {
                    sb.append("    File").append(i - 1)
                      .append(" prev = new File").append(i - 1).append("();\n");
                }
                sb.append("}\n");
                Files.writeString(dir.resolve("File" + i + ".mvel"), sb.toString());
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Path sourcesDir;

    public static ProjectClasses createProjectClasses() {
        if (sourcesDir == null) {
            sourcesDir = extractSources();
        }
        return new ProjectClasses(List.of(sourcesDir), List.of());
    }

    private static Path extractSources() {
        try {
            Path tempDir = Files.createTempDirectory("mvel-bench-sources");
            tempDir.toFile().deleteOnExit();
            String[] files = {
                "org/mvel3/domain/Person.java",
                "org/mvel3/domain/Address.java"
            };
            for (String file : files) {
                Path target = tempDir.resolve(file);
                Files.createDirectories(target.getParent());
                try (InputStream in = BenchmarkDocuments.class.getClassLoader()
                        .getResourceAsStream("benchmark-sources/" + file)) {
                    if (in != null) {
                        Files.copy(in, target);
                    }
                }
            }
            return tempDir;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static Position caretPositionInMiddle(String text) {
        String[] lines = text.split("\n");
        int midLine = lines.length / 2;
        int col = Math.min(8, lines[midLine].length());
        return new Position(midLine, col);
    }

    public static Position positionOf(String text, int offset) {
        int line = 0, lineStart = 0;
        for (int i = 0; i < offset; i++) {
            if (text.charAt(i) == '\n') { line++; lineStart = i + 1; }
        }
        return new Position(line, offset - lineStart);
    }


}
