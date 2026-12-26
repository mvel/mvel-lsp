package org.mvel3.lsp.server;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mvel3.completion.Mvel3CompletionHelper;
import org.mvel3.completion.ProjectClasses;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mvel3.completion.Mvel3CompletionHelper.completionItemStrings;

/** Which project a document belongs to, and where the classes of that project are. */
class ProjectsTest {

    private static final String SCRIPT = "var dose = new org.pharmacy.Dose();\ndose.";

    @TempDir
    Path workspace;
    private final List<String> log = new ArrayList<>();
    private final List<Path> askedFor = new ArrayList<>();
    private List<Path> answer = List.of();
    private Projects projects;

    @BeforeEach
    void setUp() throws IOException {
        workspace = workspace.toRealPath();
        projects = new Projects(buildFile -> {
            askedFor.add(buildFile);
            return answer;
        }, log::add);
        projects.setWorkspaceFolders(List.of(workspace));
        projects.setSettings(new Projects.Settings(List.of(), List.of(), true));
    }

    private Path write(String path, String text) throws IOException {
        Path file = workspace.resolve(path);
        Files.createDirectories(file.getParent());
        return Files.writeString(file, text);
    }

    private void writeDose(String sourceFolder) throws IOException {
        write(sourceFolder + "/org/pharmacy/Dose.java", "package org.pharmacy; public class Dose { public String drug; }");
    }

    private List<String> labelsIn(String document) throws Exception {
        ProjectClasses project = projects.of(workspace.resolve(document).toUri().toString()).get(10, TimeUnit.SECONDS);
        return completionItemStrings(new Mvel3CompletionHelper(project).getCompletionItems(SCRIPT, null));
    }

    @Test
    void sourcesOfTheMavenModuleAroundTheDocument() throws Exception {
        write("shop/pom.xml", "<project/>");
        writeDose("shop/src/main/java");

        assertThat(labelsIn("shop/src/main/resources/rules/price.mvel")).contains("drug");
        assertThat(labelsIn("price.mvel")).doesNotContain("drug");
    }

    @Test
    void sourcesOfTheGradleProjectAroundTheDocument() throws Exception {
        write("shop/build.gradle.kts", "");
        writeDose("shop/src/main/java");

        assertThat(labelsIn("shop/price.mvel")).contains("drug");
    }

    @Test
    void sourcesOfTheOtherModules() throws Exception {
        // a module that the document's one depends on need not be installed
        write("pom.xml", "<project/>");
        write("model/pom.xml", "<project/>");
        write("rules/pom.xml", "<project/>");
        writeDose("model/src/main/java");

        assertThat(labelsIn("rules/src/main/resources/price.mvel")).contains("drug");
    }

    @Test
    void generatedSources() throws Exception {
        write("pom.xml", "<project/>");
        writeDose("target/generated-sources/annotations");

        assertThat(labelsIn("price.mvel")).contains("drug");
    }

    @Test
    void theBuildToolIsAskedOnce() throws Exception {
        Path pom = write("pom.xml", "<project/>");
        labelsIn("a.mvel");
        labelsIn("b.mvel");

        assertThat(askedFor).containsExactly(pom);
    }

    @Test
    void theBuildToolIsAskedAgain_whenTheBuildFileChanges() throws Exception {
        Path pom = write("pom.xml", "<project/>");
        labelsIn("a.mvel");
        projects.fileChanged(pom.toUri().toString());
        labelsIn("a.mvel");

        assertThat(askedFor).containsExactly(pom, pom);
    }

    @Test
    void aChangedSourceIsReadAgain_withoutAskingTheBuildTool() throws Exception {
        write("pom.xml", "<project/>");
        writeDose("src/main/java");
        assertThat(labelsIn("a.mvel")).contains("drug");

        Path source = write("src/main/java/org/pharmacy/Dose.java", "package org.pharmacy; public class Dose { public int milligrams; }");
        projects.fileChanged(source.toUri().toString());

        assertThat(labelsIn("a.mvel")).contains("milligrams").doesNotContain("drug");
        assertThat(askedFor).hasSize(1);
    }

    @Test
    void aBuildToolThatFails_leavesTheSources() throws Exception {
        projects = new Projects(buildFile -> {
            throw new IOException("mvn is not there");
        }, log::add);
        projects.setWorkspaceFolders(List.of(workspace));
        projects.setSettings(new Projects.Settings(List.of(), List.of(), true));
        write("pom.xml", "<project/>");
        writeDose("src/main/java");

        assertThat(labelsIn("a.mvel")).contains("drug");
        assertThat(log).anySatisfy(line -> assertThat(line).contains("mvn is not there"));
    }

    @Test
    void settings_areRelativeToTheWorkspace() throws Exception {
        writeDose("somewhere/else");
        projects.setSettings(new Projects.Settings(List.of(), List.of("somewhere/else"), true));

        assertThat(labelsIn("a.mvel")).contains("drug");
    }

    @Test
    void settings_aFolderOfJars() throws Exception {
        write("lib/a.jar", "");
        write("lib/b.jar", "");
        write("lib/readme.txt", "");
        projects.setSettings(new Projects.Settings(List.of("lib/*"), List.of(), true));

        ProjectClasses project = projects.of(workspace.resolve("a.mvel").toUri().toString()).get(10, TimeUnit.SECONDS);
        assertThat(project.classPath()).containsExactlyInAnyOrder(workspace.resolve("lib/a.jar"), workspace.resolve("lib/b.jar"));
    }

    @Test
    void settings_theBuildToolIsNotAskedIfTheUserDoesNotWantIt() throws Exception {
        write("pom.xml", "<project/>");
        writeDose("src/main/java");
        projects.setSettings(new Projects.Settings(List.of(), List.of(), false));

        assertThat(labelsIn("a.mvel")).contains("drug");
        assertThat(askedFor).isEmpty();
    }

    @Test
    void aDocumentThatIsNoFile() throws Exception {
        assertThat(projects.of("untitled:Untitled-1").get(10, TimeUnit.SECONDS)).isNotNull();
        assertThat(projects.of("myDocument").get(10, TimeUnit.SECONDS)).isNotNull();
    }

    @Test
    void theClassesAreAllKnown_whenTheBuildToolHasAnswered() throws Exception {
        write("shop/pom.xml", "<project/>");
        String inProject = workspace.resolve("shop/price.mvel").toUri().toString();
        String outside = workspace.resolve("price.mvel").toUri().toString();

        assertThat(projects.of(inProject).get(10, TimeUnit.SECONDS).isComplete()).isTrue();
        assertThat(projects.of(outside).get(10, TimeUnit.SECONDS).isComplete()).isFalse();

        projects.setSettings(new Projects.Settings(List.of(), List.of(), false));
        assertThat(projects.of(inProject).get(10, TimeUnit.SECONDS).isComplete()).isFalse();
    }

    @Test
    void theListenerHearsOfTheAnswerOfTheBuildTool_andOfChanges() throws Exception {
        write("shop/pom.xml", "<project/>");
        BlockingQueue<String> heard = new LinkedBlockingQueue<>();
        projects.onChange(() -> heard.add("changed"));

        projects.now(workspace.resolve("shop/price.mvel").toUri().toString());
        assertThat(heard.poll(10, TimeUnit.SECONDS)).isNotNull();

        projects.fileChanged(workspace.resolve("shop/src/main/java/A.java").toUri().toString());
        assertThat(heard.poll(10, TimeUnit.SECONDS)).isNotNull();
    }
}
