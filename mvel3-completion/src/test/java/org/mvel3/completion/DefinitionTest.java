package org.mvel3.completion;

import org.eclipse.lsp4j.Location;
import org.eclipse.lsp4j.Range;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assumptions.assumeThat;
import static org.mvel3.completion.CompletionFixture.CARET;
import static org.mvel3.completion.CompletionFixture.positionOf;

/** Where a name is declared, and where else it is used. */
class DefinitionTest {

    private static final String URI_OF_DOCUMENT = "file:///clinic.mvel";

    @TempDir
    Path folder;

    private static Location definitionAt(ProjectClasses project, String textWithCaret) {
        String text = textWithCaret.replace(CARET, "");
        return new Mvel3Document(text, project)
                .definition(positionOf(text, textWithCaret.indexOf(CARET)), URI_OF_DOCUMENT).orElse(null);
    }

    /** In the text, [] is around the declaration that is expected. */
    @ParameterizedTest
    @ValueSource(strings = {
            "var [total] = 1; to<caret>tal + 1;",
            "var [to<caret>tal] = 1; total + 1;",
            "var (who, [age]) = (1, 2); a<caret>ge;",
            "for (var [each] : [1, 2]) { ea<caret>ch; }",
            "[1, 2].forEach([one] -> on<caret>e + 1);",
            "class C { int [f]; void m() { f<caret>++; } }",
            "class C { int [f]; void m() { this.f<caret>++; } }",
            "class C { int [f]; void m(C other) { other.f<caret>++; } }",
            "class C { void [m]() { m<caret>(); } }",
            "class C { void m(String s) { } void [m](int i) { m<caret>(1); } }",
            "class [C] { C<caret> other; }",
            "class [C] { Object o = new C<caret>(); }",
            "class C { [C](int i) { } Object o = new C<caret>(1); }",
            "class C { enum Level { [HIGH] } Object o = Level.HI<caret>GH; }",
            "class C { int f; void m(int [f]) { f<caret>++; } }",
            "class C { record Dose(int [amount]) { } int m(Dose d) { return d.amou<caret>nt; } }",
            "class C { record Dose(int [amount]) { } int m(Dose d) { return d.amou<caret>nt(); } }",
    })
    void inTheDocument(String marked) {
        // the brackets of a list have a digit behind them
        String withCaret = marked.replaceAll("\\[(?=[A-Za-z])", "<<").replaceAll("(?<=[A-Za-z])]", ">>");
        String withoutCaret = withCaret.replace(CARET, "");
        int start = withoutCaret.indexOf("<<");
        int end = withoutCaret.indexOf(">>") - 2;
        String text = withCaret.replace("<<", "").replace(">>", "");

        Location location = definitionAt(ProjectClasses.NONE, text);
        assertThat(location).isNotNull();
        assertThat(location.getUri()).isEqualTo(URI_OF_DOCUMENT);
        assertThat(location.getRange()).isEqualTo(new Positions(text.replace(CARET, "")).range(start, end));
    }
// ---- type definition: navigates to the TYPE of a variable, not its declaration ----------------

    @ParameterizedTest
    @ValueSource(strings = {
            "class [C] { void m() { C<caret> other; } }",
    })
    void typeDefinition_onType_goesToTypeDeclaration(String marked) {
        String withCaret    = marked.replaceAll("\\[(?=[A-Za-z])", "<<").replaceAll("(?<=[A-Za-z])]", ">>");
        String withoutCaret = withCaret.replace(CARET, "");
        int    start        = withoutCaret.indexOf("<<");
        int    end          = withoutCaret.indexOf(">>") - 2;
        String text         = withCaret.replace("<<", "").replace(">>", "");

        String clean = text.replace(CARET, "");
        Location location = new Mvel3Document(clean, ProjectClasses.NONE)
                                    .typeDefinition(positionOf(clean, text.indexOf(CARET)), URI_OF_DOCUMENT).orElse(null);
        assertThat(location).isNotNull();
        assertThat(location.getUri()).isEqualTo(URI_OF_DOCUMENT);
        assertThat(location.getRange()).isEqualTo(new Positions(clean).range(start, end));
    }

    @Test
    void typeDefinition_onField_goesToDeclaringType() throws IOException {
        Path file = folder.resolve("org/pharmacy/Dose.java");
        Files.createDirectories(file.getParent());
        String source = "package org.pharmacy;\npublic class Dose {\n  public int amount;\n}\n";
        Files.writeString(file, source);
        ProjectClasses project = new ProjectClasses(List.of(folder), List.of());

        String text  = "import org.pharmacy.Dose; class C { void m(Dose dose) { dose.amou<caret>nt; } }";
        String clean = text.replace(CARET, "");
        Location location = new Mvel3Document(clean, project)
                                    .typeDefinition(positionOf(clean, text.indexOf(CARET)), URI_OF_DOCUMENT).orElse(null);
        assertThat(location).isNotNull();
        assertThat(location.getRange().getStart().getLine()).isEqualTo(1);
    }


    @Test
    void inASourceOfTheProject() throws IOException {
        Path file = folder.resolve("org/pharmacy/Dose.java");
        Files.createDirectories(file.getParent());
        String source = "package org.pharmacy;\npublic class Dose {\n  public int amount;\n  public Dose(int a) { }\n"
                + "  public String getDrug() { return null; }\n}\n";
        Files.writeString(file, source);
        ProjectClasses project = new ProjectClasses(List.of(folder), List.of());
        String head = "import org.pharmacy.Dose; class C { void m(Dose dose) { ";

        assertThat(definitionAt(project, head + "dose.dr<caret>ug; } }")).isEqualTo(in(file, source, "getDrug"));
        assertThat(definitionAt(project, head + "dose.getDr<caret>ug(); } }")).isEqualTo(in(file, source, "getDrug"));
        assertThat(definitionAt(project, head + "dose.amou<caret>nt; } }")).isEqualTo(in(file, source, "amount"));
        assertThat(definitionAt(project, head + "Do<caret>se other; } }")).isEqualTo(in(file, source, "Dose {"));
        assertThat(definitionAt(project, head + "new Do<caret>se(1); } }")).isEqualTo(in(file, source, "Dose(int"));
        assertThat(definitionAt(project, "import org.pharmacy.Do<caret>se; class C { }")).isEqualTo(in(file, source, "Dose {"));
    }

    private static Location in(Path file, String source, String text) {
        int start = source.indexOf(text);
        return new Location(file.toUri().toString(), new Positions(source).range(start, start + text.replaceAll("\\W.*", "").length()));
    }

    /** An editor cannot open what is inside of an archive, so it gets a copy. */
    @Test
    void inTheSourcesOfALibrary() throws IOException {
        Path jar = folder.resolve("domain-1.jar");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
            zip.putNextEntry(new ZipEntry("org/mvel3/domain/Address.class"));
            zip.write(DefinitionTest.class.getResourceAsStream("/org/mvel3/domain/Address.class").readAllBytes());
        }
        String source = "package org.mvel3.domain;\npublic class Address {\n  public String getCity() { return null; }\n}\n";
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(folder.resolve("domain-1-sources.jar")))) {
            zip.putNextEntry(new ZipEntry("org/mvel3/domain/Address.java"));
            zip.write(source.getBytes());
        }
        Location location = definitionAt(new ProjectClasses(List.of(), List.of(jar)),
                "import org.mvel3.domain.Address; class C { void m(Address a) { a.ci<caret>ty; } }");
        assertThat(location.getRange()).isEqualTo(new Range(new Positions(source).positionOf(source.indexOf("getCity")),
                new Positions(source).positionOf(source.indexOf("getCity") + 7)));
        Path copy = Path.of(URI.create(location.getUri()));
        assertThat(copy).hasFileName("Address.java").hasContent(source);
        assertThat(copy.toFile().canWrite() && !"root".equals(System.getProperty("user.name"))).isFalse();
    }

    @Test
    void inTheJdk() {
        assumeThat(Path.of(System.getProperty("java.home"), "lib", "src.zip")).exists();
        Location location = definitionAt(ProjectClasses.NONE, "\"a\".len<caret>gth();");
        assertThat(location.getUri()).endsWith("java/lang/String.java");
    }

    @Test
    void nowhere() {
        assertThat(definitionAt(ProjectClasses.NONE, "unkno<caret>wn + 1;")).isNull();
        assertThat(definitionAt(ProjectClasses.NONE, "1 <caret>+ 1;")).isNull();
        assertThat(definitionAt(ProjectClasses.NONE,
                "import org.mvel3.domain.Person; class C { Pers<caret>on p; }")).isNull(); // no sources
    }

    // ---- uses -----------------------------------------------------------------------------------

    private static List<Range> usesAt(String textWithCaret, boolean declaration) {
        String text = textWithCaret.replace(CARET, "");
        return new Mvel3Document(text, ProjectClasses.NONE).uses(positionOf(text, textWithCaret.indexOf(CARET)), declaration);
    }

    private static List<Integer> columns(List<Range> ranges) {
        return ranges.stream().map(range -> range.getStart().getCharacter()).toList();
    }

    @Test
    void uses() {
        assertThat(columns(usesAt("var a<caret> = 1; { a = 2; var b = a; }", true))).containsExactly(4, 13, 28);
        assertThat(columns(usesAt("var a = 1; { a = 2; var b = a<caret>; }", false))).containsExactly(13, 28);
        assertThat(usesAt("1 <caret>+ 1", true)).isEmpty();
    }

    @Test
    void uses_ofWhatIsDeclaredElsewhere() {
        assertThat(columns(usesAt("Ma<caret>th.abs(1) + Math.max(1, Math.PI);", true))).containsExactly(0, 14, 26);
        assertThat(columns(usesAt("Math.ab<caret>s(1) + Math.abs(2) + Math.abs(1.5);", true))).containsExactly(5, 19);
    }
}
