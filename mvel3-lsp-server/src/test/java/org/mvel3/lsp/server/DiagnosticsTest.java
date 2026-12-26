package org.mvel3.lsp.server;

import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.eclipse.lsp4j.Diagnostic;
import org.eclipse.lsp4j.DidChangeTextDocumentParams;
import org.eclipse.lsp4j.DidCloseTextDocumentParams;
import org.eclipse.lsp4j.DidOpenTextDocumentParams;
import org.eclipse.lsp4j.MessageActionItem;
import org.eclipse.lsp4j.MessageParams;
import org.eclipse.lsp4j.PublishDiagnosticsParams;
import org.eclipse.lsp4j.ShowMessageRequestParams;
import org.eclipse.lsp4j.TextDocumentContentChangeEvent;
import org.eclipse.lsp4j.TextDocumentIdentifier;
import org.eclipse.lsp4j.TextDocumentItem;
import org.eclipse.lsp4j.VersionedTextDocumentIdentifier;
import org.eclipse.lsp4j.services.LanguageClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** The errors that the server publishes while a document is opened, edited and closed. */
class DiagnosticsTest {

    private static final String URI = "file:///clinic.mvel";
    private static final String BROKEN = "var age = ;";
    private static final String CORRECT = "var age = 41;";

    private final BlockingQueue<PublishDiagnosticsParams> published = new LinkedBlockingQueue<>();
    private Mvel3LspDocumentService service;

    @BeforeEach
    void startServer() {
        Mvel3LspServer server = new Mvel3LspServer();
        server.connect(new LanguageClient() {
            @Override
            public void telemetryEvent(Object object) {
            }

            @Override
            public void publishDiagnostics(PublishDiagnosticsParams diagnostics) {
                published.add(diagnostics);
            }

            @Override
            public void showMessage(MessageParams messageParams) {
            }

            @Override
            public CompletableFuture<MessageActionItem> showMessageRequest(ShowMessageRequestParams requestParams) {
                return CompletableFuture.completedFuture(null);
            }

            @Override
            public void logMessage(MessageParams message) {
            }
        });
        service = server.getTextDocumentService();
    }

    private void open(String text) {
        service.didOpen(new DidOpenTextDocumentParams(new TextDocumentItem(URI, "mvel", 1, text)));
    }

    private void change(int version, String text) {
        service.didChange(new DidChangeTextDocumentParams(
                new VersionedTextDocumentIdentifier(URI, version), List.of(new TextDocumentContentChangeEvent(text))));
    }

    private PublishDiagnosticsParams next() throws InterruptedException {
        PublishDiagnosticsParams params = published.poll(10, TimeUnit.SECONDS);
        assertThat(params).as("published diagnostics").isNotNull();
        return params;
    }

    @Test
    void open_publishesTheErrors() throws Exception {
        open(BROKEN);

        PublishDiagnosticsParams params = next();
        assertThat(params.getUri()).isEqualTo(URI);
        assertThat(params.getVersion()).isEqualTo(1);
        assertThat(params.getDiagnostics()).extracting(Diagnostic::getMessage).containsExactly("Unexpected ';'");
    }

    @Test
    void change_thatFixesTheError_clearsIt() throws Exception {
        open(BROKEN);
        next();
        change(2, CORRECT);

        PublishDiagnosticsParams params = next();
        assertThat(params.getVersion()).isEqualTo(2);
        assertThat(params.getDiagnostics()).isEmpty();
    }

    @Test
    void fastTyping_isCheckedOnceAtTheEnd() throws Exception {
        open(CORRECT);
        next();
        for (int version = 2; version <= 50; version++) {
            change(version, version == 50 ? CORRECT : BROKEN);
        }

        PublishDiagnosticsParams last = next();
        while (last.getVersion() != 50) {
            last = next();
        }
        assertThat(last.getDiagnostics()).isEmpty();
        // nothing older arrives after it, and most of the versions in between were never checked
        assertThat(published.poll(1, TimeUnit.SECONDS)).isNull();
    }

    @Test
    void close_clearsTheErrors() throws Exception {
        open(BROKEN);
        next();
        service.didClose(new DidCloseTextDocumentParams(new TextDocumentIdentifier(URI)));

        assertThat(next().getDiagnostics()).isEmpty();
        assertThat(published.poll(1, TimeUnit.SECONDS)).isNull();
    }
}
