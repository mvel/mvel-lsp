package org.mvel3.lsp.server;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.eclipse.lsp4j.CodeAction;
import org.eclipse.lsp4j.CodeActionContext;
import org.eclipse.lsp4j.CodeActionParams;
import org.eclipse.lsp4j.Command;
import org.eclipse.lsp4j.CompletionItem;
import org.eclipse.lsp4j.CompletionParams;
import org.eclipse.lsp4j.DefinitionParams;
import org.eclipse.lsp4j.Diagnostic;
import org.eclipse.lsp4j.DidChangeTextDocumentParams;
import org.eclipse.lsp4j.DidOpenTextDocumentParams;
import org.eclipse.lsp4j.DocumentHighlightParams;
import org.eclipse.lsp4j.DocumentSymbolParams;
import org.eclipse.lsp4j.Hover;
import org.eclipse.lsp4j.HoverParams;
import org.eclipse.lsp4j.InitializeParams;
import org.eclipse.lsp4j.Location;
import org.eclipse.lsp4j.Position;
import org.eclipse.lsp4j.PrepareRenameParams;
import org.eclipse.lsp4j.Range;
import org.eclipse.lsp4j.ReferenceContext;
import org.eclipse.lsp4j.ReferenceParams;
import org.eclipse.lsp4j.RenameParams;
import org.eclipse.lsp4j.ServerCapabilities;
import org.eclipse.lsp4j.SignatureHelpParams;
import org.eclipse.lsp4j.TextDocumentContentChangeEvent;
import org.eclipse.lsp4j.TextDocumentIdentifier;
import org.eclipse.lsp4j.TextDocumentItem;
import org.eclipse.lsp4j.TextEdit;
import org.eclipse.lsp4j.VersionedTextDocumentIdentifier;
import org.eclipse.lsp4j.WorkspaceFolder;
import org.eclipse.lsp4j.jsonrpc.ResponseErrorException;
import org.eclipse.lsp4j.jsonrpc.messages.Either;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mvel3.lsp.server.TestHelperMethods.getMvel3LspServerForDocument;

/** What the server answers about a document of a project. The answers themselves are tested with the engine. */
class LanguageFeaturesTest {

    @TempDir
    Path folder;
    private Path source;
    private TextDocumentIdentifier document;
    private Mvel3LspDocumentService service;
    private ServerCapabilities capabilities;

    @BeforeEach
    void openDocument() throws Exception {
        Files.writeString(folder.resolve("pom.xml"), "<project/>");
        source = folder.resolve("src/main/java/org/pharmacy/Dose.java");
        Files.createDirectories(source.getParent());
        Files.writeString(source, "package org.pharmacy;\npublic class Dose {\n    /** What it is. */\n    public String getDrug() { return null; }\n}\n");

        Mvel3LspServer server = getMvel3LspServerForDocument("");
        InitializeParams params = new InitializeParams();
        params.setWorkspaceFolders(List.of(new WorkspaceFolder(folder.toUri().toString(), "pharmacy")));
        capabilities = server.initialize(params).join().getCapabilities();
        // no Maven, which would work in the folder while the test deletes it
        server.getProjects().setSettings(new Projects.Settings(List.of(), List.of(), false));
        service = server.getTextDocumentService();
        document = new TextDocumentIdentifier(folder.resolve("price.mvel").toUri().toString());
        service.didOpen(new DidOpenTextDocumentParams(new TextDocumentItem(document.getUri(), "mvel3", 1,
                "var dose = new org.pharmacy.Dose();\ndose.drug.length();")));
    }

    private void change(String text) {
        service.didChange(new DidChangeTextDocumentParams(new VersionedTextDocumentIdentifier(document.getUri(), 2),
                List.of(new TextDocumentContentChangeEvent(text))));
    }

    @Test
    void theEditorKnowsWhatItCanAskFor() {
        assertThat(capabilities.getHoverProvider().getLeft()).isTrue();
        assertThat(capabilities.getSignatureHelpProvider().getTriggerCharacters()).contains("(", ",");
        assertThat(capabilities.getCompletionProvider().getResolveProvider()).isTrue();
    }

    @Test
    void hover() {
        Hover hover = service.hover(new HoverParams(document, new Position(1, 6))).join();
        assertThat(hover.getContents().getRight().getValue()).contains("String Dose.getDrug()").contains("What it is.");

        change("var dose = 1;\n dose");
        assertThat(service.hover(new HoverParams(document, new Position(1, 2))).join().getContents().getRight().getValue()).contains("int dose");
        assertThat(service.hover(new HoverParams(document, new Position(0, 9))).join()).isNull();
        assertThat(service.hover(new HoverParams(new TextDocumentIdentifier("file:///other.mvel"), new Position(0, 0))).join()).isNull();
    }

    @Test
    void definition() {
        Location location = service.definition(new DefinitionParams(document, new Position(1, 6))).join().getLeft().get(0);
        assertThat(location.getUri()).isEqualTo(source.toUri().toString());
        assertThat(location.getRange().getStart()).isEqualTo(new Position(3, 18));
        Location variable = service.definition(new DefinitionParams(document, new Position(1, 1))).join().getLeft().get(0);
        assertThat(variable.getUri()).isEqualTo(document.getUri());
        assertThat(service.definition(new DefinitionParams(document, new Position(0, 9))).join().getLeft()).isEmpty();
    }

    @Test
    void usesOfAName() {
        assertThat(service.references(new ReferenceParams(document, new Position(1, 1), new ReferenceContext(false))).join())
                .singleElement().satisfies(use -> assertThat(use.getRange().getStart()).isEqualTo(new Position(1, 0)));
        assertThat(service.documentHighlight(new DocumentHighlightParams(document, new Position(1, 1))).join()).hasSize(2);
    }

    @Test
    void outline() {
        assertThat(service.documentSymbol(new DocumentSymbolParams(document)).join())
                .extracting(symbol -> symbol.getRight().getName()).containsExactly("dose");
    }

    @Test
    void rename() {
        assertThat(service.prepareRename(new PrepareRenameParams(document, new Position(1, 1))).join().getSecond().getPlaceholder())
                .isEqualTo("dose");
        assertThat(service.rename(new RenameParams(document, new Position(1, 1), "pill")).join().getChanges().get(document.getUri()))
                .extracting(TextEdit::getNewText).containsExactly("pill", "pill");
        assertThatThrownBy(() -> service.rename(new RenameParams(document, new Position(1, 6), "pill")).join())
                .hasRootCauseInstanceOf(ResponseErrorException.class).hasMessageContaining("'drug' is not declared in this document");
    }

    @Test
    void signatureHelp() {
        change("\"abc\".charAt(");
        assertThat(service.signatureHelp(new SignatureHelpParams(document, new Position(0, 13))).join().getSignatures().get(0).getLabel())
                .startsWith("charAt(int");
    }

    @Test
    void completion_importsATypeOfTheProject() {
        change("class C { Dos }");
        assertThat(service.completion(new CompletionParams(document, new Position(0, 13))).join().getRight().getItems())
                .filteredOn(item -> "org.pharmacy.Dose".equals(item.getDetail())).singleElement()
                .satisfies(item -> assertThat(item.getAdditionalTextEdits().get(0).getNewText()).startsWith("import org.pharmacy.Dose;"));
        change("class C { D }");
        assertThat(service.completion(new CompletionParams(document, new Position(0, 11))).join().getRight().isIncomplete()).isTrue();
    }

    @Test
    void completionItem_getsItsJavadocWhenItIsSelected() {
        CompletionItem drug = service.completion(new CompletionParams(document, new Position(1, 5))).join().getRight().getItems().stream()
                .filter(item -> item.getLabel().equals("drug")).findFirst().orElseThrow();
        assertThat(drug.getDocumentation()).isNull();
        assertThat(service.resolveCompletionItem(drug).join().getDocumentation().getRight().getValue()).isEqualTo("What it is.");
    }

    @Test
    void aTypeOfTheProjectThatIsNotImported_isImportedByAQuickFix() {
        change("class A { Dose dose; }");
        Diagnostic error = new Diagnostic(new Range(new Position(0, 10), new Position(0, 14)), "Cannot find the type 'Dose'");
        error.setCode("unknown-type");

        List<Either<Command, CodeAction>> actions = service.codeAction(
                new CodeActionParams(document, error.getRange(), new CodeActionContext(List.of(error)))).join();

        assertThat(capabilities.getCodeActionProvider().getRight().getCodeActionKinds()).containsExactly("quickfix");
        CodeAction action = actions.get(0).getRight();
        assertThat(action.getTitle()).isEqualTo("Import 'org.pharmacy.Dose'");
        assertThat(action.getEdit().getChanges().get(document.getUri())).singleElement()
                .satisfies(edit -> assertThat(edit.getNewText()).isEqualTo("import org.pharmacy.Dose;\n\n"));
    }

    @Test
    void snippetsAreOnlySentToAnEditorThatKnowsThem() {
        change("mod");
        CompletionParams atEnd = new CompletionParams(document, new Position(0, 3));

        assertThat(service.completion(atEnd).join().getRight().getItems()).extracting(CompletionItem::getLabel)
                .contains("modify").doesNotContain("modify (target) { }");
        service.setSnippetsSupported(true);
        assertThat(service.completion(atEnd).join().getRight().getItems()).extracting(CompletionItem::getLabel)
                .contains("modify", "modify (target) { }");
    }
}
