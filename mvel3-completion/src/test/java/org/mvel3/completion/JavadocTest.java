package org.mvel3.completion;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import javax.tools.ToolProvider;

import org.eclipse.lsp4j.CompletionItem;
import org.eclipse.lsp4j.ParameterInformation;
import org.eclipse.lsp4j.SignatureHelp;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mvel3.completion.CompletionFixture.CARET;
import static org.mvel3.completion.CompletionFixture.positionOf;

/** The Javadoc of the project and of its libraries, in a hover, for a completion item and for a call. */
class JavadocTest {

    private static final String DOSE = """
            package org.pharmacy;

            /** What is given at once. */
            public class Dose extends Portion {
                /** Unit of all doses. */
                public static final String UNIT = "mg";

                /**
                 * Splits this into {@code parts} smaller ones.
                 *
                 * @param parts how many, at least <b>one</b>
                 * @return the parts, see {@link java.util.List}
                 * @throws IllegalArgumentException if there are none
                 */
                public java.util.List<Dose> split(int parts) { return null; }

                /** Splits it in halves. */
                public java.util.List<Dose> split() { return null; }

                /** Gets the drug. */
                public String getDrug() { return null; }

                @Override
                public int size() { return 1; }

                public static class Label { /** Prints it. */ public void print() { } }
            }
            """;
    private static final String PORTION = """
            package org.pharmacy;
            public class Portion {
                /** How much it is. */
                public int size() { return 0; }
            }
            """;

    private static final String DOCUMENT = "import org.pharmacy.Dose;\nclass C { void m(Dose dose) { %s } }";

    @TempDir
    Path folder;
    private Path sources;

    @BeforeEach
    void writeSources() throws IOException {
        sources = Files.createDirectories(folder.resolve("java/org/pharmacy")).getParent().getParent();
        Files.writeString(sources.resolve("org/pharmacy/Dose.java"), DOSE);
        Files.writeString(sources.resolve("org/pharmacy/Portion.java"), PORTION);
    }

    private String hover(ProjectClasses project, String statementWithCaret) {
        String document = DOCUMENT.formatted(statementWithCaret);
        String text = document.replace(CARET, "");
        return new Mvel3Document(text, project).hover(positionOf(text, document.indexOf(CARET))).orElseThrow().getContents().getRight().getValue();
    }

    private ProjectClasses fromSources() {
        return new ProjectClasses(List.of(sources), List.of());
    }

    private ProjectClasses fromAJarWithSourcesNextToIt() throws IOException {
        Path classes = Files.createDirectories(folder.resolve("classes"));
        assertThat(ToolProvider.getSystemJavaCompiler().run(null, null, null, "-d", classes.toString(),
                sources.resolve("org/pharmacy/Dose.java").toString(), sources.resolve("org/pharmacy/Portion.java").toString())).isZero();
        Path jar = folder.resolve("pharmacy-1.0.jar");
        zip(classes, jar);
        zip(sources, folder.resolve("pharmacy-1.0-sources.jar"));
        return new ProjectClasses(List.of(), List.of(jar));
    }

    private static void zip(Path root, Path jar) throws IOException {
        try (OutputStream file = Files.newOutputStream(jar); JarOutputStream out = new JarOutputStream(file, new java.util.jar.Manifest());
             var paths = Files.walk(root)) {
            for (Path path : paths.filter(Files::isRegularFile).toList()) {
                out.putNextEntry(new JarEntry(root.relativize(path).toString().replace('\\', '/')));
                Files.copy(path, out);
                out.closeEntry();
            }
        }
    }

    @Test
    void ofAMethod() throws IOException {
        for (ProjectClasses project : List.of(fromSources(), fromAJarWithSourcesNextToIt())) {
            assertThat(hover(project, "dose.spl<caret>it(2);")).isEqualTo("""
                    ```java
                    List<Dose> Dose.split(int parts)
                    ```

                    Splits this into `parts` smaller ones.

                    - *parts*: how many, at least **one**
                    - *returns*: the parts, see `java.util.List`
                    - *throws* `IllegalArgumentException`: if there are none""");
            assertThat(hover(project, "dose.spl<caret>it();")).contains("Splits it in halves.");
        }
    }

    @Test
    void ofOtherThings() throws IOException {
        for (ProjectClasses project : List.of(fromSources(), fromAJarWithSourcesNextToIt())) {
            assertThat(hover(project, "Do<caret>se.UNIT;")).contains("What is given at once.");
            assertThat(hover(project, "Dose.UN<caret>IT;")).contains("Unit of all doses.");
            assertThat(hover(project, "dose.dr<caret>ug;")).contains("Gets the drug.");
            assertThat(hover(project, "new Dose.Label().pri<caret>nt();")).contains("Prints it.");
        }
    }

    @Test
    void ofTheMethodThatIsOverridden() throws IOException {
        for (ProjectClasses project : List.of(fromSources(), fromAJarWithSourcesNextToIt())) {
            assertThat(hover(project, "dose.si<caret>ze();")).contains("How much it is.");
        }
    }

    @Test
    void ofACompletionItem_whenItIsAskedFor() throws IOException {
        for (ProjectClasses project : List.of(fromSources(), fromAJarWithSourcesNextToIt())) {
            Mvel3CompletionHelper helper = new Mvel3CompletionHelper(project);
            List<CompletionItem> items = CompletionFixture.itemsAt(helper, DOCUMENT.formatted("dose.<caret>"));
            CompletionItem drug = items.stream().filter(item -> item.getLabel().equals("drug")).findFirst().orElseThrow();
            assertThat(drug.getDocumentation()).isNull();

            assertThat(helper.withDocumentation(drug).getDocumentation().getRight().getValue()).isEqualTo("Gets the drug.");

            CompletionItem dose = CompletionFixture.itemsAt(helper, DOCUMENT.formatted("new Do<caret>")).stream()
                    .filter(item -> item.getLabel().equals("Dose")).findFirst().orElseThrow();
            assertThat(helper.withDocumentation(dose).getDocumentation().getRight().getValue()).isEqualTo("What is given at once.");
        }
        assertThat(new Mvel3CompletionHelper().withDocumentation(new CompletionItem("while")).getDocumentation()).isNull();
    }

    @Test
    void ofACall() {
        String document = DOCUMENT.formatted("dose.split(<caret>");
        int offset = document.indexOf(CARET);
        SignatureHelp help = new Mvel3CompletionHelper(fromSources())
                .getSignatureHelp(document.replace(CARET, ""), positionOf(document, offset));

        var split = help.getSignatures().get(help.getActiveSignature());
        assertThat(split.getLabel()).isEqualTo("split(int parts) : List<Dose>");
        assertThat(split.getDocumentation().getRight().getValue()).startsWith("Splits this into `parts` smaller ones.");
        ParameterInformation parts = split.getParameters().get(0);
        assertThat(parts.getDocumentation().getRight().getValue()).isEqualTo("how many, at least **one**");
    }

    @Test
    void asMarkdown() {
        assertThat(JavadocMarkdown.of("""
                First <i>line</i>
                goes on &amp; ends.
                <p>
                A list:
                <ul>
                  <li>one {@literal <T>}
                  <li>{@linkplain java.util.Map#get(Object) the getter}
                </ul>
                <pre>{@code
                if (a < b) {
                    c();
                }
                }</pre>
                <pre>
                x &lt; y
                </pre>
                See <a href="https://mvel.org">there</a> and {@link #size()}.
                @since 1.0
                @see List
                @param <T> the type
                @deprecated use another""")).isEqualTo("""
                **Deprecated.** use another

                First *line*
                goes on & ends.

                A list:

                - one `<T>`
                - `the getter`

                ```java
                if (a < b) {
                    c();
                }
                ```

                ```java
                x < y
                ```

                See [there](https://mvel.org) and `size()`.

                - *&lt;T&gt;*: the type""");
    }

    @Test
    void ofTheJdk_ifItHasItsSources() {
        Path archive = Path.of(System.getProperty("java.home"), "lib", "src.zip");
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.exists(archive), "This JDK is installed without its sources");
        assertThat(hover(ProjectClasses.NONE, "java.util.List.of(1).si<caret>ze();")).contains("Returns the number of elements in this list.");
    }
}
