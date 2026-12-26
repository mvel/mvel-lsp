package org.mvel3.completion;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import javax.tools.ToolProvider;

import org.eclipse.lsp4j.Position;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mvel3.completion.CompletionFixture.labelsAt;

/** Types that come from the project that a document belongs to: its sources, its classes and its libraries. */
class ProjectClassesTest {

    private static final String DOSE = """
            package org.pharmacy;

            import java.util.List;

            public class Dose {
                private String drug;
                public String getDrug() { return drug; }
                public List<Dose> split(int parts) { return null; }
                public static Dose none() { return null; }
            }
            """;

    private static final String DOCUMENT = """
            import org.pharmacy.Dose;

            class Clinic {
                void treat(Dose dose) {
                    %s
                }
            }
            """;

    @TempDir
    Path folder;
    private Path sources;

    @BeforeEach
    void writeSource() throws IOException {
        sources = folder.resolve("src/main/java");
        write(sources.resolve("org/pharmacy/Dose.java"), DOSE);
    }

    private static void write(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    private Path compiled() throws IOException {
        Path classes = Files.createDirectories(folder.resolve("target/classes"));
        int result = ToolProvider.getSystemJavaCompiler().run(null, null, null,
                "-d", classes.toString(), sources.resolve("org/pharmacy/Dose.java").toString());
        assertThat(result).isZero();
        return classes;
    }

    private static List<String> labels(ProjectClasses project, String statement) {
        return labelsAt(new Mvel3CompletionHelper(project), DOCUMENT.formatted(statement));
    }

    private static void assertDoseIsKnown(ProjectClasses project) {
        assertThat(labels(project, "dose.<caret>")).contains("drug", "getDrug", "split");
        assertThat(labels(project, "dose.split(2)[0].<caret>")).contains("drug", "split");
        assertThat(labels(project, "Dose.<caret>")).contains("none");
    }

    @Test
    void withoutTheProject_theTypeIsNotKnown() {
        assertThat(labels(ProjectClasses.NONE, "dose.<caret>")).doesNotContain("drug");
    }

    @Test
    void fromSources() {
        assertDoseIsKnown(new ProjectClasses(List.of(sources), List.of()));
    }

    @Test
    void fromAFolderOfClasses() throws IOException {
        assertDoseIsKnown(new ProjectClasses(List.of(), List.of(compiled())));
    }

    @Test
    void fromAJar() throws IOException {
        Path jar = folder.resolve("lib/pharmacy.jar");
        Files.createDirectories(jar.getParent());
        try (OutputStream file = Files.newOutputStream(jar); JarOutputStream out = new JarOutputStream(file)) {
            out.putNextEntry(new JarEntry("org/pharmacy/Dose.class"));
            Files.copy(compiled().resolve("org/pharmacy/Dose.class"), out);
            out.closeEntry();
        }
        assertDoseIsKnown(new ProjectClasses(List.of(), List.of(jar)));
    }

    /** On Windows a jar that is open cannot be deleted, so the project could not be built. Only Linux tells what is open. */
    @Test
    @EnabledOnOs(OS.LINUX)
    void noJarStaysOpen() throws IOException {
        Path jar = folder.resolve("pharmacy.jar");
        try (OutputStream file = Files.newOutputStream(jar); JarOutputStream out = new JarOutputStream(file)) {
            out.putNextEntry(new JarEntry("org/pharmacy/Dose.class"));
            Files.copy(compiled().resolve("org/pharmacy/Dose.class"), out);
            out.closeEntry();
        }
        ProjectClasses project = new ProjectClasses(List.of(), List.of(jar));
        String text = "import org.pharmacy.Dose;\nclass A { Dose dose; int i = dose; }";

        assertDoseIsKnown(project);
        Mvel3Document document = new Mvel3Document(text, project);
        assertThat(document.hover(new Position(1, 12))).isPresent();
        document.definition(new Position(1, 12), "file:///a.mvel");
        assertThat(TypeErrors.of(text, project)).hasSize(1);

        List<String> open = new ArrayList<>();
        try (DirectoryStream<Path> descriptors = Files.newDirectoryStream(Path.of("/proc/self/fd"))) {
            for (Path descriptor : descriptors) {
                if (Files.isSymbolicLink(descriptor)) {
                    open.add(Files.readSymbolicLink(descriptor).toString());
                }
            }
        }
        assertThat(open).isNotEmpty().doesNotContain(jar.toRealPath().toString());
    }

    @Test
    void fromClassesThatAreCompiledForANewerJava() throws IOException {
        Path classes = compiled();
        Path file = classes.resolve("org/pharmacy/Dose.class");
        byte[] bytes = Files.readAllBytes(file);
        bytes[7] = 99; // the version of the class file
        Files.write(file, bytes);

        assertDoseIsKnown(new ProjectClasses(List.of(), List.of(classes)));
    }

    @Test
    void aClassThatNeedsAMissingLibrary_stillHasItsOtherMembers() throws IOException {
        write(sources.resolve("org/pharmacy/Label.java"), "package org.pharmacy; public class Label { }");
        write(sources.resolve("org/pharmacy/Dose.java"), """
                package org.pharmacy;
                public class Dose { public Label label; public Label print(Label on) { return on; } public String getDrug() { return ""; } }
                """);
        Path classes = Files.createDirectories(folder.resolve("classes"));
        assertThat(ToolProvider.getSystemJavaCompiler().run(null, null, null, "-d", classes.toString(),
                sources.resolve("org/pharmacy/Label.java").toString(), sources.resolve("org/pharmacy/Dose.java").toString())).isZero();
        Files.delete(classes.resolve("org/pharmacy/Label.class"));

        assertThat(labels(new ProjectClasses(List.of(), List.of(classes)), "dose.<caret>")).contains("drug", "getDrug");
    }

    @Test
    void aNestedClass() throws IOException {
        write(sources.resolve("org/pharmacy/Dose.java"),
                "package org.pharmacy; public class Dose { public static class Unit { public String symbol; } public Unit unit; }");
        String document = "import org.pharmacy.Dose; class C { void m(Dose dose, Dose.Unit unit) { %s } }";
        for (ProjectClasses project : List.of(new ProjectClasses(List.of(), List.of(compiled())),
                new ProjectClasses(List.of(sources), List.of()))) {
            Mvel3CompletionHelper helper = new Mvel3CompletionHelper(project);
            assertThat(labelsAt(helper, document.formatted("unit.<caret>"))).contains("symbol");
            assertThat(labelsAt(helper, document.formatted("dose.unit.<caret>"))).contains("symbol");
        }
    }

    @Test
    void theSourceIsPreferredToTheClass() throws IOException {
        Path classes = compiled();
        write(sources.resolve("org/pharmacy/Dose.java"), DOSE.replace("getDrug", "getSubstance"));

        assertThat(labels(new ProjectClasses(List.of(sources), List.of(classes)), "dose.<caret>"))
                .contains("substance").doesNotContain("drug");
    }

    @Test
    void theClassesOfTheProjectArePreferredToThoseOfTheServer() throws IOException {
        // the server runs with a class of the same name, from another version of the library
        Path other = folder.resolve("other");
        write(other.resolve("org/mvel3/domain/Person.java"), "package org.mvel3.domain; public class Person { public int height; }");

        assertThat(labelsAt(new Mvel3CompletionHelper(new ProjectClasses(List.of(other), List.of())),
                "import org.mvel3.domain.Person; class C { void m(Person p) { p.<caret> } }"))
                .contains("height").doesNotContain("address");
    }

    @Test
    void importOnDemand() {
        String document = DOCUMENT.replace("org.pharmacy.Dose", "org.pharmacy.*").formatted("dose.<caret>");
        assertThat(labelsAt(new Mvel3CompletionHelper(new ProjectClasses(List.of(sources), List.of())), document)).contains("drug");
    }

    @Test
    void samePackage() {
        String document = DOCUMENT.replace("import org.pharmacy.Dose;", "package org.pharmacy;").formatted("dose.<caret>");
        assertThat(labelsAt(new Mvel3CompletionHelper(new ProjectClasses(List.of(sources), List.of())), document)).contains("drug");
    }

    @Test
    void pathsThatDoNotExist_areIgnored() {
        ProjectClasses project = new ProjectClasses(List.of(folder.resolve("no/sources"), sources), List.of(folder.resolve("no.jar")));
        assertDoseIsKnown(project);
    }

    @Test
    void theTypesOfMvelAndOfTheJdkAreStillKnown() {
        ProjectClasses project = new ProjectClasses(List.of(sources), List.of());
        assertThat(labels(project, "var pair = (dose, 1); pair.a.<caret>")).contains("drug");
        assertThat(labels(project, "java.time.LocalDate.now().<caret>")).contains("plusDays");
    }
}
