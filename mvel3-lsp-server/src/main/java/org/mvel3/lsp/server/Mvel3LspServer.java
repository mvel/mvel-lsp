package org.mvel3.lsp.server;

import java.util.List;
import java.util.concurrent.CompletableFuture;

import org.eclipse.lsp4j.CompletionOptions;
import org.eclipse.lsp4j.InitializeParams;
import org.eclipse.lsp4j.InitializeResult;
import org.eclipse.lsp4j.ServerCapabilities;
import org.eclipse.lsp4j.TextDocumentSyncKind;
import org.eclipse.lsp4j.services.LanguageClient;
import org.eclipse.lsp4j.services.LanguageClientAware;
import org.eclipse.lsp4j.services.LanguageServer;
import org.eclipse.lsp4j.services.WorkspaceService;

public class Mvel3LspServer implements LanguageServer, LanguageClientAware {

    /**
     * Characters after which an editor asks for completion without being told to: the dot of
     * {@code a.b}, {@code a?.b} and {@code a!.b}, and the hash of an inline cast {@code a#Type#}.
     * An OOPath step {@code a./b} is not among them, because its slash is also a division.
     */
    static final List<String> COMPLETION_TRIGGER_CHARACTERS = List.of(".", "#");

    private final Mvel3LspDocumentService textService;
    private final WorkspaceService workspaceService;

    private LanguageClient client;

    public Mvel3LspServer() {
        textService = new Mvel3LspDocumentService(this);
        workspaceService = new Mvel3LspWorkspaceService();
    }

    @Override
    public void connect(LanguageClient client) {
        this.client = client;
    }

    public LanguageClient getClient() {
        return client;
    }

    @Override
    public CompletableFuture<InitializeResult> initialize(InitializeParams params) {
        // Initialize the InitializeResult for this LS.
        final InitializeResult initializeResult = new InitializeResult(new ServerCapabilities());

        // Set the capabilities of the LS to inform the client.
        initializeResult.getCapabilities().setTextDocumentSync(TextDocumentSyncKind.Full);
        CompletionOptions completionOptions = new CompletionOptions();
        completionOptions.setTriggerCharacters(COMPLETION_TRIGGER_CHARACTERS);
        initializeResult.getCapabilities().setCompletionProvider(completionOptions);
        return CompletableFuture.supplyAsync(() -> initializeResult);
    }

    @Override
    public CompletableFuture<Object> shutdown() {
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public void exit() {
        System.exit(0);
    }

    @Override
    public Mvel3LspDocumentService getTextDocumentService() {
        return textService;
    }

    @Override
    public WorkspaceService getWorkspaceService() {
        return workspaceService;
    }
}