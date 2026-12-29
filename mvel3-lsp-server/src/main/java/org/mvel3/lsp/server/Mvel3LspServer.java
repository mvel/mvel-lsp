package org.mvel3.lsp.server;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import org.eclipse.lsp4j.ClientCapabilities;
import org.eclipse.lsp4j.CodeActionKind;
import org.eclipse.lsp4j.CodeActionOptions;
import org.eclipse.lsp4j.CompletionCapabilities;
import org.eclipse.lsp4j.CompletionItemCapabilities;
import org.eclipse.lsp4j.CompletionOptions;
import org.eclipse.lsp4j.InitializeParams;
import org.eclipse.lsp4j.InitializeResult;
import org.eclipse.lsp4j.InitializedParams;
import org.eclipse.lsp4j.MessageParams;
import org.eclipse.lsp4j.MessageType;
import org.eclipse.lsp4j.RenameOptions;
import org.eclipse.lsp4j.SemanticTokensWithRegistrationOptions;
import org.eclipse.lsp4j.ServerCapabilities;
import org.eclipse.lsp4j.SignatureHelpOptions;
import org.eclipse.lsp4j.TextDocumentClientCapabilities;
import org.eclipse.lsp4j.TextDocumentSyncKind;
import org.eclipse.lsp4j.WorkspaceFoldersOptions;
import org.eclipse.lsp4j.WorkspaceServerCapabilities;
import org.eclipse.lsp4j.services.LanguageClient;
import org.eclipse.lsp4j.services.LanguageClientAware;
import org.eclipse.lsp4j.services.LanguageServer;
import org.eclipse.lsp4j.services.WorkspaceService;
import org.mvel3.completion.TypeErrors;

public class Mvel3LspServer implements LanguageServer, LanguageClientAware {

    /**
     * Characters after which an editor asks for completion without being told to: the dot of
     * {@code a.b}, {@code a?.b} and {@code a!.b}, and the hash of an inline cast {@code a#Type#}.
     * An OOPath step {@code a./b} is not among them, because its slash is also a division.
     */
    static final List<String> COMPLETION_TRIGGER_CHARACTERS = List.of(".", "#");

    private final Mvel3LspDocumentService textService;
    private final WorkspaceService workspaceService;
    private final Projects projects;
    private final MvelWorkspaceIndex workspaceIndex;

    private LanguageClient client;

    public Mvel3LspServer() {
        workspaceIndex = new MvelWorkspaceIndex();
        textService = new Mvel3LspDocumentService(this);
        projects = new Projects(new BuildToolClassPath(), this::log, workspaceIndex.typeSolver());
        projects.onChange(textService::classesChanged);
        workspaceService = new Mvel3LspWorkspaceService(projects, textService, workspaceIndex);
    }

    Projects getProjects() {
        return projects;
    }

    MvelWorkspaceIndex getWorkspaceIndex() {
        return workspaceIndex;
    }

    /** Writes to the output channel that the editor has for this server. */
    void log(String message) {
        if (client != null) {
            client.logMessage(new MessageParams(MessageType.Info, message));
        }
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
        completionOptions.setResolveProvider(true);
        initializeResult.getCapabilities().setCompletionProvider(completionOptions);
        initializeResult.getCapabilities().setHoverProvider(true);
        initializeResult.getCapabilities().setDefinitionProvider(true);
        initializeResult.getCapabilities().setTypeDefinitionProvider(true);
        initializeResult.getCapabilities().setReferencesProvider(true);
        initializeResult.getCapabilities().setDocumentHighlightProvider(true);
        initializeResult.getCapabilities().setDocumentSymbolProvider(true);
        initializeResult.getCapabilities().setCodeActionProvider(new CodeActionOptions(List.of(CodeActionKind.QuickFix)));
        initializeResult.getCapabilities().setRenameProvider(new RenameOptions(true));
        initializeResult.getCapabilities().setSignatureHelpProvider(new SignatureHelpOptions(List.of("(", ","), List.of(")")));
        initializeResult.getCapabilities().setFoldingRangeProvider(true);
        initializeResult.getCapabilities().setSelectionRangeProvider(true);
        initializeResult.getCapabilities().setWorkspaceSymbolProvider(true);
        initializeResult.getCapabilities().setInlayHintProvider(true);
        initializeResult.getCapabilities().setDocumentFormattingProvider(true);
        initializeResult.getCapabilities().setDocumentRangeFormattingProvider(true);
        SemanticTokensWithRegistrationOptions semanticTokensOptions = new SemanticTokensWithRegistrationOptions(
                org.mvel3.completion.SemanticTokens.LEGEND);
        semanticTokensOptions.setFull(true);
        initializeResult.getCapabilities().setSemanticTokensProvider(semanticTokensOptions);

        WorkspaceFoldersOptions workspaceFolders = new WorkspaceFoldersOptions();
        workspaceFolders.setSupported(true);
        workspaceFolders.setChangeNotifications(true);
        initializeResult.getCapabilities().setWorkspace(new WorkspaceServerCapabilities(workspaceFolders));

        textService.setSnippetsSupported(supportsSnippets(params.getCapabilities()));
        projects.setSettings(Mvel3LspWorkspaceService.settings(params.getInitializationOptions()));
        if (params.getWorkspaceFolders() != null) {
            List<java.nio.file.Path> folders = params.getWorkspaceFolders().stream()
                    .map(folder -> Projects.toPath(folder.getUri())).filter(Objects::nonNull).toList();
            projects.setWorkspaceFolders(folders);
            workspaceIndex.scan(folders);
        }
        return CompletableFuture.supplyAsync(() -> initializeResult);
    }

    private static boolean supportsSnippets(ClientCapabilities client) {
        return Optional.ofNullable(client).map(ClientCapabilities::getTextDocument)
                .map(TextDocumentClientCapabilities::getCompletion)
                .map(CompletionCapabilities::getCompletionItem)
                .map(CompletionItemCapabilities::getSnippetSupport).orElse(false);
    }

    @Override
    public void initialized(InitializedParams params) {
        if (!TypeErrors.isPossible()) {
            client.showMessage(new MessageParams(MessageType.Warning, "MVEL: type errors are not shown, because the Java in "
                    + System.getProperty("java.home") + " has no compiler. Let 'mvel3.java.home' be a JDK."));
        }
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
