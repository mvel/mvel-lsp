package org.mvel3.lsp.server;

import com.google.gson.JsonParser;
import org.eclipse.lsp4j.CompletionItem;
import org.eclipse.lsp4j.CompletionParams;
import org.eclipse.lsp4j.DidChangeConfigurationParams;
import org.eclipse.lsp4j.DidChangeWatchedFilesParams;
import org.eclipse.lsp4j.DidChangeWorkspaceFoldersParams;
import org.eclipse.lsp4j.DidOpenTextDocumentParams;
import org.eclipse.lsp4j.FileChangeType;
import org.eclipse.lsp4j.FileEvent;
import org.eclipse.lsp4j.InitializeParams;
import org.eclipse.lsp4j.Position;
import org.eclipse.lsp4j.TextDocumentIdentifier;
import org.eclipse.lsp4j.TextDocumentItem;
import org.eclipse.lsp4j.WorkspaceFolder;
import org.eclipse.lsp4j.WorkspaceFoldersChangeEvent;
import org.eclipse.lsp4j.WorkspaceSymbolParams;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mvel3.lsp.server.TestHelperMethods.getMvel3LspServerForDocument;

/** What the editor says about the workspace reaches completion. */
class WorkspaceServiceTest {

    private static final String SOURCE_PATH = "{\"mvel3\": {\"project\": {\"sourcePath\": [\"java\"], \"detect\": false}}}";

    @TempDir
    Path folder;
    private Path source;
    private String uri;
    private Mvel3LspServer server;

    @BeforeEach
    void setUp() throws Exception {
        source = folder.resolve("java/org/pharmacy/Dose.java");
        Files.createDirectories(source.getParent());
        Files.writeString(source, "package org.pharmacy; public class Dose { public String drug; }");
        uri = folder.resolve("price.mvel").toUri().toString();
        server = getMvel3LspServerForDocument("");
        server.getTextDocumentService().didOpen(new DidOpenTextDocumentParams(
                new TextDocumentItem(uri, "mvel3", 1, "new org.pharmacy.Dose().")));
    }

    private void initialize(String options, Path... folders) {
        InitializeParams params = new InitializeParams();
        params.setInitializationOptions(options == null ? null : JsonParser.parseString(options));
        params.setWorkspaceFolders(List.of(folders).stream().map(WorkspaceServiceTest::workspaceFolder).toList());
        server.initialize(params).join();
    }

    private static WorkspaceFolder workspaceFolder(Path path) {
        return new WorkspaceFolder(path.toUri().toString(), "clinic");
    }

    private List<String> labels() {
        return server.getTextDocumentService().getCompletionItems(
                new CompletionParams(new TextDocumentIdentifier(uri), new Position(0, 24))).stream().map(CompletionItem::getLabel).toList();
    }

    @Test
    void settingsAtTheStart() {
        initialize(SOURCE_PATH, folder);
        assertThat(labels()).contains("drug");
    }

    @Test
    void settingsThatChange() {
        initialize(null, folder);
        assertThat(labels()).doesNotContain("drug");

        server.getWorkspaceService().didChangeConfiguration(new DidChangeConfigurationParams(JsonParser.parseString(SOURCE_PATH)));
        assertThat(labels()).contains("drug");
    }

    @Test
    void aFolderThatIsAdded() {
        initialize(SOURCE_PATH);
        assertThat(labels()).doesNotContain("drug");

        server.getWorkspaceService().didChangeWorkspaceFolders(new DidChangeWorkspaceFoldersParams(
                new WorkspaceFoldersChangeEvent(List.of(workspaceFolder(folder)), List.of())));
        assertThat(labels()).contains("drug");
    }

    @Test
    void aSourceThatChanges() throws Exception {
        initialize(SOURCE_PATH, folder);
        assertThat(labels()).contains("drug");

        Files.writeString(source, "package org.pharmacy; public class Dose { public int milligrams; }");
        server.getWorkspaceService().didChangeWatchedFiles(new DidChangeWatchedFilesParams(
                List.of(new FileEvent(source.toUri().toString(), FileChangeType.Changed))));
        assertThat(labels()).contains("milligrams").doesNotContain("drug");
    }

    @Test
    void settingsThatAreNoSettings() {
        assertThat(Mvel3LspWorkspaceService.settings(null)).isEqualTo(Projects.Settings.DEFAULT);
        assertThat(Mvel3LspWorkspaceService.settings(JsonParser.parseString("{\"mvel3\": 7}"))).isEqualTo(Projects.Settings.DEFAULT);
        assertThat(Mvel3LspWorkspaceService.settings(JsonParser.parseString("{\"mvel3\": null}"))).isEqualTo(Projects.Settings.DEFAULT);
        assertThat(Mvel3LspWorkspaceService.settings(JsonParser.parseString("{\"mvel3\": {\"project\": {}}}"))).isEqualTo(Projects.Settings.DEFAULT);
    }

    @Test
    void theBuildToolIsNotRun_unlessTheEditorSaysSo() {
        assertThat(Projects.Settings.DEFAULT.detect()).isFalse();
    }

    @Test
    void workspaceSymbols_findsClassesInOpenDocuments() {
        Mvel3LspServer ls = TestHelperMethods.getMvel3LspServerForDocument(
                "class Hospital { void admit() { } }");
        WorkspaceSymbolParams params = new WorkspaceSymbolParams("Hospital");
        var                   result = ls.getWorkspaceService().symbol(params).join();
        assertThat(result.getLeft()).anyMatch(s -> s.getName().equals("Hospital"));
    }

    @Test
    void workspaceSymbols_filtersByQuery() {
        Mvel3LspServer ls = TestHelperMethods.getMvel3LspServerForDocument(
                "class Hospital { void admit() { } void discharge() { } }");
        WorkspaceSymbolParams params = new WorkspaceSymbolParams("admit");
        var                   result = ls.getWorkspaceService().symbol(params).join();
        assertThat(result.getLeft()).anyMatch(s -> s.getName().contains("admit"));
        assertThat(result.getLeft()).noneMatch(s -> s.getName().contains("discharge"));
    }

    @Test
    void workspaceSymbols_emptyQueryReturnsAll() {
        Mvel3LspServer ls = TestHelperMethods.getMvel3LspServerForDocument(
                "class Hospital { void admit() { } }");
        WorkspaceSymbolParams params = new WorkspaceSymbolParams("");
        var                   result = ls.getWorkspaceService().symbol(params).join();
        assertThat(result.getLeft()).anyMatch(s -> s.getName().equals("Hospital"));
        assertThat(result.getLeft()).anyMatch(s -> s.getName().contains("admit"));
    }

}
