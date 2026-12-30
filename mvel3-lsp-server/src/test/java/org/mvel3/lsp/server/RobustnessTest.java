package org.mvel3.lsp.server;

import com.google.gson.JsonParser;
import org.eclipse.lsp4j.CodeActionContext;
import org.eclipse.lsp4j.CodeActionParams;
import org.eclipse.lsp4j.CompletionItem;
import org.eclipse.lsp4j.CompletionParams;
import org.eclipse.lsp4j.DefinitionParams;
import org.eclipse.lsp4j.DidChangeTextDocumentParams;
import org.eclipse.lsp4j.DidCloseTextDocumentParams;
import org.eclipse.lsp4j.DidOpenTextDocumentParams;
import org.eclipse.lsp4j.DidSaveTextDocumentParams;
import org.eclipse.lsp4j.DocumentFormattingParams;
import org.eclipse.lsp4j.DocumentHighlightParams;
import org.eclipse.lsp4j.DocumentRangeFormattingParams;
import org.eclipse.lsp4j.DocumentSymbolParams;
import org.eclipse.lsp4j.FoldingRangeRequestParams;
import org.eclipse.lsp4j.FormattingOptions;
import org.eclipse.lsp4j.Hover;
import org.eclipse.lsp4j.HoverParams;
import org.eclipse.lsp4j.InitializeParams;
import org.eclipse.lsp4j.InlayHintParams;
import org.eclipse.lsp4j.MessageActionItem;
import org.eclipse.lsp4j.MessageParams;
import org.eclipse.lsp4j.Position;
import org.eclipse.lsp4j.PrepareRenameParams;
import org.eclipse.lsp4j.PublishDiagnosticsParams;
import org.eclipse.lsp4j.Range;
import org.eclipse.lsp4j.ReferenceContext;
import org.eclipse.lsp4j.ReferenceParams;
import org.eclipse.lsp4j.RenameParams;
import org.eclipse.lsp4j.SelectionRangeParams;
import org.eclipse.lsp4j.SemanticTokensParams;
import org.eclipse.lsp4j.ShowMessageRequestParams;
import org.eclipse.lsp4j.SignatureHelpParams;
import org.eclipse.lsp4j.TextDocumentContentChangeEvent;
import org.eclipse.lsp4j.TextDocumentIdentifier;
import org.eclipse.lsp4j.TextDocumentItem;
import org.eclipse.lsp4j.VersionedTextDocumentIdentifier;
import org.eclipse.lsp4j.services.LanguageClient;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class RobustnessTest {

    private static final long TIMEOUT_SECONDS = 10;

    private static final String SIMPLE_SCRIPT = "var x = \"hello\";\nvar y = x.length();\ny + 1;";

    private static final String SIMPLE_CLASS = """
            class Person {
                String name = "Alice";
                int age = 30;
                String greeting() { return "Hi, " + name; }
            }
            """;

    // ---- helpers -------------------------------------------------------------------------

    private static Mvel3LspServer createServer() {
        Mvel3LspServer server = new Mvel3LspServer();
        server.connect(noOpClient());
        return server;
    }

    private static Mvel3LspServer serverWithDocument(String uri, String text) {
        Mvel3LspServer server = createServer();
        open(server.getTextDocumentService(), uri, text);
        return server;
    }

    private static LanguageClient noOpClient() {
        return new LanguageClient() {
            @Override public void telemetryEvent(Object object) {}
            @Override public CompletableFuture<MessageActionItem> showMessageRequest(ShowMessageRequestParams p) {
                return CompletableFuture.completedFuture(null);
            }
            @Override public void showMessage(MessageParams mp) {}
            @Override public void publishDiagnostics(PublishDiagnosticsParams d) {}
            @Override public void logMessage(MessageParams message) {}
        };
    }

    private static void open(Mvel3LspDocumentService service, String uri, String text) {
        service.didOpen(new DidOpenTextDocumentParams(new TextDocumentItem(uri, "mvel3", 1, text)));
    }

    private static void change(Mvel3LspDocumentService service, String uri, int version, String text) {
        service.didChange(new DidChangeTextDocumentParams(
                new VersionedTextDocumentIdentifier(uri, version),
                List.of(new TextDocumentContentChangeEvent(text))));
    }

    private static void close(Mvel3LspDocumentService service, String uri) {
        service.didClose(new DidCloseTextDocumentParams(new TextDocumentIdentifier(uri)));
    }

    private static HoverParams hoverAt(String uri, int line, int character) {
        return new HoverParams(new TextDocumentIdentifier(uri), new Position(line, character));
    }

    private static CompletionParams completionAt(String uri, int line, int character) {
        return new CompletionParams(new TextDocumentIdentifier(uri), new Position(line, character));
    }

    private static DefinitionParams definitionAt(String uri, int line, int character) {
        return new DefinitionParams(new TextDocumentIdentifier(uri), new Position(line, character));
    }

    private static ReferenceParams referencesAt(String uri, int line, int character) {
        ReferenceParams params = new ReferenceParams();
        params.setTextDocument(new TextDocumentIdentifier(uri));
        params.setPosition(new Position(line, character));
        params.setContext(new ReferenceContext(false));
        return params;
    }

    private static SignatureHelpParams signatureHelpAt(String uri, int line, int character) {
        return new SignatureHelpParams(new TextDocumentIdentifier(uri), new Position(line, character));
    }

    private static DocumentHighlightParams highlightAt(String uri, int line, int character) {
        return new DocumentHighlightParams(new TextDocumentIdentifier(uri), new Position(line, character));
    }

    private static PrepareRenameParams prepareRenameAt(String uri, int line, int character) {
        return new PrepareRenameParams(new TextDocumentIdentifier(uri), new Position(line, character));
    }

    private static RenameParams renameAt(String uri, int line, int character, String newName) {
        return new RenameParams(new TextDocumentIdentifier(uri), new Position(line, character), newName);
    }

    private static DocumentFormattingParams formattingOf(String uri) {
        return new DocumentFormattingParams(new TextDocumentIdentifier(uri), new FormattingOptions(4, true));
    }

    private static DocumentRangeFormattingParams rangeFormattingOf(String uri) {
        DocumentRangeFormattingParams params = new DocumentRangeFormattingParams();
        params.setTextDocument(new TextDocumentIdentifier(uri));
        params.setRange(new Range(new Position(0, 0), new Position(0, 10)));
        params.setOptions(new FormattingOptions(4, true));
        return params;
    }

    private static SelectionRangeParams selectionRangeAt(String uri, int line, int character) {
        SelectionRangeParams params = new SelectionRangeParams(new TextDocumentIdentifier(uri), List.of(new Position(line, character)));
        return params;
    }

    private static InlayHintParams inlayHintsOf(String uri) {
        return new InlayHintParams(new TextDocumentIdentifier(uri), new Range(new Position(0, 0), new Position(100, 0)));
    }

    private static SemanticTokensParams semanticTokensOf(String uri) {
        return new SemanticTokensParams(new TextDocumentIdentifier(uri));
    }

    private static CodeActionParams codeActionAt(String uri, int line, int character) {
        CodeActionParams params = new CodeActionParams();
        params.setTextDocument(new TextDocumentIdentifier(uri));
        params.setRange(new Range(new Position(line, character), new Position(line, character)));
        params.setContext(new CodeActionContext(List.of()));
        return params;
    }

    private static <T> T safeGet(CompletableFuture<T> future) {
        try {
            return future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (ExecutionException | CompletionException e) {
            return null;
        } catch (TimeoutException e) {
            throw new AssertionError("Operation did not complete within " + TIMEOUT_SECONDS + "s");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Interrupted");
        }
    }

    private static void assertServerHealthy(Mvel3LspDocumentService service) {
        String healthUri = "file:///health-check-" + System.nanoTime() + ".mvel";
        open(service, healthUri, "var x = 1;");
        safeGet(service.hover(hoverAt(healthUri, 0, 4)));
        close(service, healthUri);
    }

    private static String largeClassDocument(int fieldCount) {
        StringBuilder sb = new StringBuilder("class LargeClass {\n");
        for (int i = 0; i < fieldCount; i++) {
            sb.append("    int field").append(i).append(" = ").append(i).append(";\n");
        }
        sb.append("    void method() {\n        field0 = 1;\n    }\n}\n");
        return sb.toString();
    }

    // ---- document lifecycle --------------------------------------------------------------

    @Nested
    class DocumentLifecycle {

        @Test
        void openChangeChangeClose_sequentialModificationsWork() {
            String uri = "file:///lifecycle.mvel";
            Mvel3LspDocumentService service = createServer().getTextDocumentService();

            open(service, uri, "var x = 1;");
            safeGet(service.hover(hoverAt(uri, 0, 4)));

            change(service, uri, 2, "var x = \"hello\";");
            safeGet(service.hover(hoverAt(uri, 0, 4)));

            change(service, uri, 3, "var x = \"hello\";\nvar y = x.length();");
            safeGet(service.hover(hoverAt(uri, 0, 4)));

            close(service, uri);
        }

        @Test
        void closeClearsState_hoverReturnsNull() {
            String uri = "file:///clear.mvel";
            Mvel3LspDocumentService service = serverWithDocument(uri, SIMPLE_SCRIPT).getTextDocumentService();

            assertThat(safeGet(service.hover(hoverAt(uri, 0, 4)))).isNotNull();

            close(service, uri);

            assertThat(safeGet(service.hover(hoverAt(uri, 0, 4)))).isNull();
        }

        @Test
        void reopenAfterClose_worksNormally() {
            String uri = "file:///reopen.mvel";
            Mvel3LspDocumentService service = serverWithDocument(uri, "var x = 1;").getTextDocumentService();

            close(service, uri);
            assertThat(safeGet(service.hover(hoverAt(uri, 0, 4)))).isNull();

            open(service, uri, "var y = \"world\";");
            safeGet(service.hover(hoverAt(uri, 0, 4)));
            close(service, uri);
        }

        @Test
        void doubleOpen_secondOverwritesFirst() {
            String uri = "file:///double-open.mvel";
            Mvel3LspDocumentService service = createServer().getTextDocumentService();

            open(service, uri, "var x = 1;");
            open(service, uri, "var y = \"hello\";");

            safeGet(service.hover(hoverAt(uri, 0, 4)));
            close(service, uri);
        }

        @Test
        void doubleClose_doesNotCrash() {
            String uri = "file:///double-close.mvel";
            Mvel3LspDocumentService service = serverWithDocument(uri, SIMPLE_SCRIPT).getTextDocumentService();

            assertThatCode(() -> {
                close(service, uri);
                close(service, uri);
            }).doesNotThrowAnyException();

            assertServerHealthy(service);
        }

        @Test
        void changeWithoutOpen_doesNotCrash() {
            Mvel3LspDocumentService service = createServer().getTextDocumentService();

            assertThatCode(() -> change(service, "file:///never-opened.mvel", 1, "var x = 1;"))
                    .doesNotThrowAnyException();

            assertServerHealthy(service);
        }

        @Test
        void didChangeWithEmptyContentChanges_doesNotCrash() {
            Mvel3LspServer          server  = createServer();
            Mvel3LspDocumentService service = server.getTextDocumentService();
            String                  uri     = "file:///test.mvel";
            open(service, uri, SIMPLE_SCRIPT);

            assertThatCode(() -> service.didChange(new DidChangeTextDocumentParams(
                    new VersionedTextDocumentIdentifier(uri, 2),
                    List.of())))
                    .doesNotThrowAnyException();

            assertServerHealthy(service);
        }


    }

    // ---- invalid input -------------------------------------------------------------------

    @Nested
    class InvalidInput {

        @Test
        void hoverOnUnknownUri_returnsNull() {
            Mvel3LspDocumentService service = serverWithDocument("file:///known.mvel", SIMPLE_SCRIPT).getTextDocumentService();
            assertThat(safeGet(service.hover(hoverAt("file:///unknown.mvel", 0, 0)))).isNull();
        }

        @Test
        void completionOnUnknownUri_doesNotCrash() {
            Mvel3LspDocumentService service = serverWithDocument("file:///known.mvel", SIMPLE_SCRIPT).getTextDocumentService();
            var result = safeGet(service.completion(completionAt("file:///unknown.mvel", 0, 0)));
            assertThat(result).isNotNull();
            assertServerHealthy(service);
        }

        @Test
        void resolveCompletionItemWithNoDocumentData() {
            Mvel3LspDocumentService service = serverWithDocument("file:///known.mvel", SIMPLE_SCRIPT).getTextDocumentService();
            CompletionItem item = new CompletionItem("test");
            var result = safeGet(service.resolveCompletionItem(item));
            assertThat(result).isNotNull();
        }

        @Test
        void definitionOnUnknownUri_returnsNull() {
            Mvel3LspDocumentService service = serverWithDocument("file:///known.mvel", SIMPLE_SCRIPT).getTextDocumentService();
            assertThat(safeGet(service.definition(definitionAt("file:///unknown.mvel", 0, 0)))).isNull();
        }

        @Test
        void referencesOnUnknownUri_returnsNull() {
            Mvel3LspDocumentService service = serverWithDocument("file:///known.mvel", SIMPLE_SCRIPT).getTextDocumentService();
            assertThat(safeGet(service.references(referencesAt("file:///unknown.mvel", 0, 0)))).isNull();
        }

        @Test
        void documentSymbolOnUnknownUri_returnsNull() {
            Mvel3LspDocumentService service = serverWithDocument("file:///known.mvel", SIMPLE_SCRIPT).getTextDocumentService();
            assertThat(safeGet(service.documentSymbol(
                    new DocumentSymbolParams(new TextDocumentIdentifier("file:///unknown.mvel"))))).isNull();
        }

        @Test
        void foldingRangeOnUnknownUri_returnsNull() {
            Mvel3LspDocumentService service = serverWithDocument("file:///known.mvel", SIMPLE_SCRIPT).getTextDocumentService();
            assertThat(safeGet(service.foldingRange(
                    new FoldingRangeRequestParams(new TextDocumentIdentifier("file:///unknown.mvel"))))).isNull();
        }

        @Test
        void signatureHelpOnUnknownUri_returnsNull() {
            Mvel3LspDocumentService service = serverWithDocument("file:///known.mvel", SIMPLE_SCRIPT).getTextDocumentService();
            assertThat(safeGet(service.signatureHelp(signatureHelpAt("file:///unknown.mvel", 0, 0)))).isNull();
        }

        @Test
        void documentHighlightOnUnknownUri_returnsNull() {
            Mvel3LspDocumentService service = serverWithDocument("file:///known.mvel", SIMPLE_SCRIPT).getTextDocumentService();
            assertThat(safeGet(service.documentHighlight(highlightAt("file:///unknown.mvel", 0, 0)))).isNull();
        }

        @Test
        void prepareRenameOnUnknownUri_returnsNull() {
            Mvel3LspDocumentService service = serverWithDocument("file:///known.mvel", SIMPLE_SCRIPT).getTextDocumentService();
            assertThat(safeGet(service.prepareRename(prepareRenameAt("file:///unknown.mvel", 0, 0)))).isNull();
        }

        @Test
        void renameOnUnknownUri_returnsNull() {
            Mvel3LspDocumentService service = serverWithDocument("file:///known.mvel", SIMPLE_SCRIPT).getTextDocumentService();
            assertThat(safeGet(service.rename(renameAt("file:///unknown.mvel", 0, 0, "newName")))).isNull();
        }

        @Test
        void selectionRangeOnUnknownUri_returnsNull() {
            Mvel3LspDocumentService service = serverWithDocument("file:///known.mvel", SIMPLE_SCRIPT).getTextDocumentService();
            assertThat(safeGet(service.selectionRange(selectionRangeAt("file:///unknown.mvel", 0, 0)))).isNull();
        }

        @Test
        void inlayHintOnUnknownUri_returnsNull() {
            Mvel3LspDocumentService service = serverWithDocument("file:///known.mvel", SIMPLE_SCRIPT).getTextDocumentService();
            assertThat(safeGet(service.inlayHint(inlayHintsOf("file:///unknown.mvel")))).isNull();
        }

        @Test
        void semanticTokensOnUnknownUri_returnsNull() {
            Mvel3LspDocumentService service = serverWithDocument("file:///known.mvel", SIMPLE_SCRIPT).getTextDocumentService();
            assertThat(safeGet(service.semanticTokensFull(semanticTokensOf("file:///unknown.mvel")))).isNull();
        }

        @Test
        void formattingOnUnknownUri_returnsNull() {
            Mvel3LspDocumentService service = serverWithDocument("file:///known.mvel", SIMPLE_SCRIPT).getTextDocumentService();
            assertThat(safeGet(service.formatting(formattingOf("file:///unknown.mvel")))).isNull();
        }

        @Test
        void rangeFormattingOnUnknownUri_returnsNull() {
            Mvel3LspDocumentService service = serverWithDocument("file:///known.mvel", SIMPLE_SCRIPT).getTextDocumentService();
            assertThat(safeGet(service.rangeFormatting(rangeFormattingOf("file:///unknown.mvel")))).isNull();
        }

        @Test
        void codeActionOnUnknownUri_returnsNull() {
            Mvel3LspDocumentService service = serverWithDocument("file:///known.mvel", SIMPLE_SCRIPT).getTextDocumentService();
            assertThat(safeGet(service.codeAction(codeActionAt("file:///unknown.mvel", 0, 0)))).isNull();
        }

        @Test
        void codeActionWithEmptyDiagnostics_returnsEmptyList() {
            String uri = "file:///ctx.mvel";
            Mvel3LspDocumentService service = serverWithDocument(uri, SIMPLE_SCRIPT).getTextDocumentService();
            var result = safeGet(service.codeAction(codeActionAt(uri, 0, 0)));
            assertThat(result).isNotNull().isEmpty();
        }

        @Test
        void negativeLinePosition_doesNotCrash() {
            String uri = "file:///neg-line.mvel";
            Mvel3LspDocumentService service = serverWithDocument(uri, SIMPLE_SCRIPT).getTextDocumentService();

            safeGet(service.hover(hoverAt(uri, -1, 0)));
            safeGet(service.completion(completionAt(uri, -1, 0)));
            safeGet(service.definition(definitionAt(uri, -1, 0)));
            safeGet(service.signatureHelp(signatureHelpAt(uri, -1, 0)));
            safeGet(service.documentHighlight(highlightAt(uri, -1, 0)));
            safeGet(service.prepareRename(prepareRenameAt(uri, -1, 0)));
            safeGet(service.rename(renameAt(uri, -1, 0, "x")));
            safeGet(service.selectionRange(selectionRangeAt(uri, -1, 0)));

            assertServerHealthy(service);
        }

        @Test
        void negativeCharPosition_doesNotCrash() {
            String uri = "file:///neg-char.mvel";
            Mvel3LspDocumentService service = serverWithDocument(uri, SIMPLE_SCRIPT).getTextDocumentService();

            safeGet(service.hover(hoverAt(uri, 0, -1)));
            safeGet(service.completion(completionAt(uri, 0, -1)));
            safeGet(service.definition(definitionAt(uri, 0, -1)));
            safeGet(service.signatureHelp(signatureHelpAt(uri, 0, -1)));
            safeGet(service.documentHighlight(highlightAt(uri, 0, -1)));
            safeGet(service.prepareRename(prepareRenameAt(uri, 0, -1)));
            safeGet(service.rename(renameAt(uri, 0, -1, "x")));
            safeGet(service.selectionRange(selectionRangeAt(uri, 0, -1)));

            assertServerHealthy(service);
        }

        @Test
        void linePastEndOfFile_doesNotCrash() {
            String uri = "file:///past-eof.mvel";
            Mvel3LspDocumentService service = serverWithDocument(uri, SIMPLE_SCRIPT).getTextDocumentService();

            safeGet(service.hover(hoverAt(uri, 999, 0)));
            safeGet(service.completion(completionAt(uri, 999, 0)));
            safeGet(service.definition(definitionAt(uri, 999, 0)));
            safeGet(service.signatureHelp(signatureHelpAt(uri, 999, 0)));
            safeGet(service.documentHighlight(highlightAt(uri, 999, 0)));
            safeGet(service.prepareRename(prepareRenameAt(uri, 999, 0)));
            safeGet(service.rename(renameAt(uri, 999, 0, "x")));
            safeGet(service.selectionRange(selectionRangeAt(uri, 999, 0)));

            assertServerHealthy(service);
        }

        @Test
        void charPastLineEnd_doesNotCrash() {
            String uri = "file:///past-eol.mvel";
            Mvel3LspDocumentService service = serverWithDocument(uri, SIMPLE_SCRIPT).getTextDocumentService();

            safeGet(service.hover(hoverAt(uri, 0, 999)));
            safeGet(service.completion(completionAt(uri, 0, 999)));
            safeGet(service.definition(definitionAt(uri, 0, 999)));
            safeGet(service.signatureHelp(signatureHelpAt(uri, 0, 999)));
            safeGet(service.documentHighlight(highlightAt(uri, 0, 999)));
            safeGet(service.prepareRename(prepareRenameAt(uri, 0, 999)));
            safeGet(service.rename(renameAt(uri, 0, 999, "x")));
            safeGet(service.selectionRange(selectionRangeAt(uri, 0, 999)));

            assertServerHealthy(service);
        }

        @Test
        void emptyDocument_allOperationsHandleGracefully() {
            String uri = "file:///empty.mvel";
            Mvel3LspDocumentService service = serverWithDocument(uri, "").getTextDocumentService();

            safeGet(service.hover(hoverAt(uri, 0, 0)));
            safeGet(service.completion(completionAt(uri, 0, 0)));
            safeGet(service.definition(definitionAt(uri, 0, 0)));
            safeGet(service.signatureHelp(signatureHelpAt(uri, 0, 0)));
            safeGet(service.documentHighlight(highlightAt(uri, 0, 0)));
            safeGet(service.prepareRename(prepareRenameAt(uri, 0, 0)));
            safeGet(service.rename(renameAt(uri, 0, 0, "x")));
            safeGet(service.selectionRange(selectionRangeAt(uri, 0, 0)));
            safeGet(service.documentSymbol(new DocumentSymbolParams(new TextDocumentIdentifier(uri))));
            safeGet(service.foldingRange(new FoldingRangeRequestParams(new TextDocumentIdentifier(uri))));
            safeGet(service.inlayHint(inlayHintsOf(uri)));
            safeGet(service.semanticTokensFull(semanticTokensOf(uri)));
            safeGet(service.formatting(formattingOf(uri)));
            safeGet(service.rangeFormatting(rangeFormattingOf(uri)));
            safeGet(service.codeAction(codeActionAt(uri, 0, 0)));

            assertServerHealthy(service);
        }
    }

    // ---- initialization edge cases -------------------------------------------------------

    @Nested
    class InitializationEdgeCases {

        @Test
        void nullCapabilities_doesNotCrash() {
            Mvel3LspServer server = createServer();
            InitializeParams params = new InitializeParams();
            assertThatCode(() -> server.initialize(params).join()).doesNotThrowAnyException();
        }

        @Test
        void nullWorkspaceFolders_doesNotCrash() {
            Mvel3LspServer server = createServer();
            InitializeParams params = new InitializeParams();
            params.setWorkspaceFolders(null);
            assertThatCode(() -> server.initialize(params).join()).doesNotThrowAnyException();
        }

        @Test
        void nullInitializationOptions_doesNotCrash() {
            Mvel3LspServer server = createServer();
            InitializeParams params = new InitializeParams();
            params.setInitializationOptions(null);
            assertThatCode(() -> server.initialize(params).join()).doesNotThrowAnyException();
        }

        @Test
        void emptyInitializationOptions_doesNotCrash() {
            Mvel3LspServer server = createServer();
            InitializeParams params = new InitializeParams();
            params.setInitializationOptions(JsonParser.parseString("{}"));
            assertThatCode(() -> server.initialize(params).join()).doesNotThrowAnyException();
        }

        @Test
        void repeatedInitialize_doesNotCrash() {
            Mvel3LspServer server = createServer();
            InitializeParams params = new InitializeParams();
            assertThatCode(() -> {
                server.initialize(params).join();
                server.initialize(params).join();
                server.initialize(params).join();
            }).doesNotThrowAnyException();
        }

        @Test
        void serverFunctionalAfterMinimalInitialize() {
            Mvel3LspServer server = createServer();
            server.initialize(new InitializeParams()).join();

            String uri = "file:///after-init.mvel";
            Mvel3LspDocumentService service = server.getTextDocumentService();
            open(service, uri, SIMPLE_SCRIPT);
            safeGet(service.hover(hoverAt(uri, 0, 4)));
            close(service, uri);
        }
    }

    // ---- error recovery ------------------------------------------------------------------

    @Nested
    class ErrorRecovery {

        @Test
        void malformedDocument_doesNotPoisonServer() {
            Mvel3LspDocumentService service = createServer().getTextDocumentService();

            open(service, "file:///bad.mvel", "{{{{ }}}} [[[[ ]]]] class { void !!!@@@###");
            safeGet(service.hover(hoverAt("file:///bad.mvel", 0, 5)));
            safeGet(service.completion(completionAt("file:///bad.mvel", 0, 10)));
            safeGet(service.definition(definitionAt("file:///bad.mvel", 0, 15)));

            assertServerHealthy(service);
        }

        @Test
        void unknownUriRequest_thenValidRequest_succeeds() {
            String uri = "file:///valid.mvel";
            Mvel3LspDocumentService service = serverWithDocument(uri, SIMPLE_CLASS).getTextDocumentService();

            safeGet(service.hover(hoverAt("file:///nonexistent.mvel", 0, 0)));

            Hover result = safeGet(service.hover(hoverAt(uri, 1, 11)));
            assertThat(result).isNotNull();
        }

        @Test
        void mixedValidAndInvalidRequests_allComplete() {
            String uri = "file:///mixed.mvel";
            Mvel3LspDocumentService service = serverWithDocument(uri, SIMPLE_CLASS).getTextDocumentService();

            safeGet(service.hover(hoverAt(uri, 1, 11)));
            safeGet(service.hover(hoverAt("file:///unknown.mvel", 0, 0)));
            safeGet(service.hover(hoverAt(uri, 999, 0)));
            safeGet(service.hover(hoverAt(uri, 0, 0)));
            safeGet(service.definition(definitionAt(uri, -1, 0)));
            safeGet(service.definition(definitionAt(uri, 2, 4)));

            assertServerHealthy(service);
        }
    }

    // ---- large documents -----------------------------------------------------------------

    @Nested
    class LargeDocuments {

        private static final String LARGE_DOC = largeClassDocument(1000);
        private static final String URI = "file:///large.mvel";

        @Test
        void hoverOnLargeDocument_completesWithinTimeout() {
            Mvel3LspDocumentService service = serverWithDocument(URI, LARGE_DOC).getTextDocumentService();
            safeGet(service.hover(hoverAt(URI, 1, 8)));
            safeGet(service.hover(hoverAt(URI, 500, 8)));
            safeGet(service.hover(hoverAt(URI, 999, 8)));
        }

        @Test
        void completionOnLargeDocument_completesWithinTimeout() {
            Mvel3LspDocumentService service = serverWithDocument(URI, LARGE_DOC).getTextDocumentService();
            safeGet(service.completion(completionAt(URI, 1002, 8)));
        }

        @Test
        void definitionOnLargeDocument_completesWithinTimeout() {
            Mvel3LspDocumentService service = serverWithDocument(URI, LARGE_DOC).getTextDocumentService();
            safeGet(service.definition(definitionAt(URI, 1002, 8)));
        }

        @Test
        void symbolsOnLargeDocument_completesWithinTimeout() {
            Mvel3LspDocumentService service = serverWithDocument(URI, LARGE_DOC).getTextDocumentService();
            var result = safeGet(service.documentSymbol(new DocumentSymbolParams(new TextDocumentIdentifier(URI))));
            assertThat(result).isNotNull().isNotEmpty();
        }
    }

    // ---- shutdown lifecycle --------------------------------------------------------------

    @Nested
    class ShutdownLifecycle {

        @Test
        void shutdownReturnsNormally() {
            Mvel3LspServer server = serverWithDocument("file:///shutdown.mvel", SIMPLE_SCRIPT);
            assertThat(safeGet(server.shutdown())).isNull();
        }

        @Test
        void operationsAfterShutdown_complete() {
            String uri = "file:///after-shutdown.mvel";
            Mvel3LspServer server = serverWithDocument(uri, SIMPLE_SCRIPT);
            server.shutdown().join();

            safeGet(server.getTextDocumentService().hover(hoverAt(uri, 0, 4)));
            safeGet(server.getTextDocumentService().completion(completionAt(uri, 0, 4)));
        }
    }

    // ---- didSave handler -----------------------------------------------------------------

    @Nested
    class DidSaveHandler {

        @Test
        void saveOpenDocument_noException() {
            String uri = "file:///saveable.mvel";
            Mvel3LspDocumentService service = serverWithDocument(uri, SIMPLE_SCRIPT).getTextDocumentService();
            assertThatCode(() -> service.didSave(new DidSaveTextDocumentParams(new TextDocumentIdentifier(uri))))
                    .doesNotThrowAnyException();
        }

        @Test
        void saveUnknownUri_noException() {
            Mvel3LspDocumentService service = serverWithDocument("file:///known.mvel", SIMPLE_SCRIPT).getTextDocumentService();
            assertThatCode(() -> service.didSave(new DidSaveTextDocumentParams(new TextDocumentIdentifier("file:///unknown.mvel"))))
                    .doesNotThrowAnyException();
        }
    }
}
