package org.mvel3.lsp.server;

import com.google.gson.JsonObject;
import org.eclipse.lsp4j.CodeAction;
import org.eclipse.lsp4j.CodeActionKind;
import org.eclipse.lsp4j.CodeActionParams;
import org.eclipse.lsp4j.Command;
import org.eclipse.lsp4j.CompletionItem;
import org.eclipse.lsp4j.CompletionList;
import org.eclipse.lsp4j.CompletionParams;
import org.eclipse.lsp4j.DefinitionParams;
import org.eclipse.lsp4j.Diagnostic;
import org.eclipse.lsp4j.DidChangeTextDocumentParams;
import org.eclipse.lsp4j.DidCloseTextDocumentParams;
import org.eclipse.lsp4j.DidOpenTextDocumentParams;
import org.eclipse.lsp4j.DidSaveTextDocumentParams;
import org.eclipse.lsp4j.DocumentFormattingParams;
import org.eclipse.lsp4j.DocumentHighlight;
import org.eclipse.lsp4j.DocumentHighlightParams;
import org.eclipse.lsp4j.DocumentRangeFormattingParams;
import org.eclipse.lsp4j.DocumentSymbol;
import org.eclipse.lsp4j.DocumentSymbolParams;
import org.eclipse.lsp4j.FoldingRange;
import org.eclipse.lsp4j.FoldingRangeRequestParams;
import org.eclipse.lsp4j.Hover;
import org.eclipse.lsp4j.HoverParams;
import org.eclipse.lsp4j.InlayHint;
import org.eclipse.lsp4j.InlayHintParams;
import org.eclipse.lsp4j.InsertTextFormat;
import org.eclipse.lsp4j.Location;
import org.eclipse.lsp4j.LocationLink;
import org.eclipse.lsp4j.MessageParams;
import org.eclipse.lsp4j.MessageType;
import org.eclipse.lsp4j.Position;
import org.eclipse.lsp4j.PrepareRenameDefaultBehavior;
import org.eclipse.lsp4j.PrepareRenameParams;
import org.eclipse.lsp4j.PrepareRenameResult;
import org.eclipse.lsp4j.Range;
import org.eclipse.lsp4j.ReferenceParams;
import org.eclipse.lsp4j.RenameParams;
import org.eclipse.lsp4j.SelectionRange;
import org.eclipse.lsp4j.SelectionRangeParams;
import org.eclipse.lsp4j.SemanticTokensParams;
import org.eclipse.lsp4j.SignatureHelp;
import org.eclipse.lsp4j.SignatureHelpParams;
import org.eclipse.lsp4j.SymbolInformation;
import org.eclipse.lsp4j.TextDocumentPositionParams;
import org.eclipse.lsp4j.TextEdit;
import org.eclipse.lsp4j.TypeDefinitionParams;
import org.eclipse.lsp4j.WorkspaceEdit;
import org.eclipse.lsp4j.jsonrpc.ResponseErrorException;
import org.eclipse.lsp4j.jsonrpc.messages.Either;
import org.eclipse.lsp4j.jsonrpc.messages.Either3;
import org.eclipse.lsp4j.jsonrpc.messages.ResponseError;
import org.eclipse.lsp4j.jsonrpc.messages.ResponseErrorCode;
import org.eclipse.lsp4j.services.TextDocumentService;
import org.mvel3.completion.Mvel3CompletionHelper;
import org.mvel3.completion.Mvel3Document;
import org.mvel3.completion.ProjectClasses;
import org.mvel3.completion.RenameException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Supplier;

import static org.mvel3.completion.Mvel3CompletionHelper.completionItemStrings;

public class Mvel3LspDocumentService implements TextDocumentService {

    private static final Logger logger = LoggerFactory.getLogger(Mvel3LspDocumentService.class);

    /** The key under which a completion item carries the document that it was offered in. */
    private static final String DOCUMENT = "document";

    private final Map<String, String> sourcesMap = new ConcurrentHashMap<>();
    private final Map<String, Read> readDocuments = new ConcurrentHashMap<>();

    /** A document that has been read, and what it was read from: it is good as long as that stays. */
    private record Read(String text, ProjectClasses project, Mvel3Document document) {
    }

    private final Mvel3LspServer server;
    private final DocumentChecker checker;
    private volatile boolean snippetsSupported;

    public Mvel3LspDocumentService(Mvel3LspServer server) {
        this.server = server;
        // the client is connected after the service is created
        this.checker = new DocumentChecker(diagnostics -> server.getClient().publishDiagnostics(diagnostics),
                uri -> server.getProjects().now(uri));
    }

    void setSnippetsSupported(boolean supported) {
        snippetsSupported = supported;
    }

    /** Has to be called when the classes that documents use may be others than before. */
    void classesChanged() {
        checker.classesChanged();
    }

    @Override
    public void didOpen(DidOpenTextDocumentParams params) {
        String uri = params.getTextDocument().getUri();
        String text = params.getTextDocument().getText();
        logger.info("Document opened: {}", uri);
        logger.debug("Document content length: {}", text.length());

        sourcesMap.put(uri, text);
        checker.opened(uri, text, params.getTextDocument().getVersion());
    }

    @Override
    public void didChange(DidChangeTextDocumentParams params) {
        if (params.getContentChanges().isEmpty()) {
            logger.warn("didChange with empty content changes for {}", params.getTextDocument().getUri());
            return;
        }
        String uri     = params.getTextDocument().getUri();
        String newText = params.getContentChanges().get(params.getContentChanges().size() - 1).getText();
        logger.debug("Document changed: {}", uri);
        logger.trace("New content length: {}", newText.length());

        sourcesMap.put(uri, newText);
        checker.changed(uri, newText, params.getTextDocument().getVersion());
    }

    @Override
    public CompletableFuture<Either<List<CompletionItem>, CompletionList>> completion(CompletionParams completionParams) {
        return CompletableFuture.supplyAsync(() -> Either.forRight(attempt(() -> getCompletion(completionParams))));
    }

    @Override
    public CompletableFuture<CompletionItem> resolveCompletionItem(CompletionItem item) {
        return CompletableFuture.supplyAsync(() -> {
            String uri = item.getData() instanceof JsonObject data && data.has(DOCUMENT) ? data.get(DOCUMENT).getAsString() : "";
            return new Mvel3CompletionHelper(server.getProjects().now(uri)).withDocumentation(item);
        });
    }

    @Override
    public CompletableFuture<Hover> hover(HoverParams params) {
        return ask(params, document -> document.hover(params.getPosition()).orElse(null));
    }

    @Override
    public CompletableFuture<SignatureHelp> signatureHelp(SignatureHelpParams params) {
        return CompletableFuture.supplyAsync(() -> {
            String uri = params.getTextDocument().getUri();
            String text = sourcesMap.get(uri);
            return text == null ? null
                    : new Mvel3CompletionHelper(server.getProjects().now(uri)).getSignatureHelp(text, params.getPosition());
        });
    }

    @Override
    public CompletableFuture<Either<List<? extends Location>, List<? extends LocationLink>>> definition(DefinitionParams params) {
        String uri = params.getTextDocument().getUri();
        return ask(params, document -> {
            List<Location> local = document.definition(params.getPosition(), uri).stream().toList();
            if (!local.isEmpty()) {
                return Either.forLeft(local);
            }
            Optional<FileDeclaration> crossFile = resolveAtCursor(uri, params.getPosition());
            if (crossFile.isPresent()) {
                FileDeclaration d = crossFile.get();
                return Either.forLeft(List.of(new Location(d.uri(), d.range())));
            }
            return Either.forLeft(local);
        });
    }

    @Override
    public CompletableFuture<Either<List<? extends Location>, List<? extends LocationLink>>> typeDefinition(TypeDefinitionParams params) {
        String uri = params.getTextDocument().getUri();
        return ask(params, document -> document.typeDefinition(params.getPosition(), uri)
                                               .map(loc -> Either.<List<? extends Location>, List<? extends LocationLink>>forLeft(List.of(loc)))
                                               .orElse(Either.forLeft(List.of())));
    }


    @Override
    public CompletableFuture<List<? extends Location>> references(ReferenceParams params) {
        String uri = params.getTextDocument().getUri();
        return ask(params, document -> {
            List<Location> local = document.uses(params.getPosition(), params.getContext().isIncludeDeclaration()).stream()
                    .map(range -> new Location(uri, range)).collect(java.util.stream.Collectors.toCollection(ArrayList::new));
            Optional<FileDeclaration> resolved = resolveAtCursor(uri, params.getPosition());
            if (resolved.isPresent()) {
                MvelWorkspaceIndex index = server.getWorkspaceIndex();
                List<Location> crossFile = index.referencesOf(resolved.get().fqn());
                for (Location loc : crossFile) {
                    if (!loc.getUri().equals(uri)) {
                        local.add(loc);
                    }
                }
                if (params.getContext().isIncludeDeclaration()) {
                    local.add(new Location(resolved.get().uri(), resolved.get().range()));
                }
            }
            return local;
        });
    }

    @Override
    public CompletableFuture<List<? extends DocumentHighlight>> documentHighlight(DocumentHighlightParams params) {
        return ask(params, document -> document.uses(params.getPosition(), true).stream().map(DocumentHighlight::new).toList());
    }

    @Override
    public CompletableFuture<List<Either<SymbolInformation, DocumentSymbol>>> documentSymbol(DocumentSymbolParams params) {
        return ask(params.getTextDocument().getUri(), document -> document.symbols().stream()
                .map(Either::<SymbolInformation, DocumentSymbol>forRight).toList());
    }

    @Override
    public CompletableFuture<List<FoldingRange>> foldingRange(FoldingRangeRequestParams params) {
        return ask(params.getTextDocument().getUri(), Mvel3Document::foldingRanges);
    }

    @Override
    public CompletableFuture<List<SelectionRange>> selectionRange(SelectionRangeParams params) {
        return ask(params.getTextDocument().getUri(), document -> document.selectionRanges(params.getPositions()));
    }

    @Override
    public CompletableFuture<List<InlayHint>> inlayHint(InlayHintParams params) {
        return ask(params.getTextDocument().getUri(), document -> document.inlayHints(params.getRange()));
    }

    @Override
    public CompletableFuture<org.eclipse.lsp4j.SemanticTokens> semanticTokensFull(SemanticTokensParams params) {
        return ask(params.getTextDocument().getUri(), Mvel3Document::semanticTokensFull);
    }

    @Override
    public CompletableFuture<List<? extends TextEdit>> formatting(DocumentFormattingParams params) {
        return ask(params.getTextDocument().getUri(), document ->
                document.format(params.getOptions().getTabSize(), params.getOptions().isInsertSpaces()));
    }

    @Override
    public CompletableFuture<List<? extends TextEdit>> rangeFormatting(DocumentRangeFormattingParams params) {
        return ask(params.getTextDocument().getUri(), document ->
                document.formatRange(params.getRange(), params.getOptions().getTabSize(), params.getOptions().isInsertSpaces()));
    }

    List<SymbolInformation> workspaceSymbols(String query) {
        List<SymbolInformation> result     = new ArrayList<>();
        String                  lowerQuery = query.toLowerCase();
        for (Map.Entry<String, String> entry : sourcesMap.entrySet()) {
            String uri  = entry.getKey();
            String text = entry.getValue();
            try {
                Mvel3Document document = new Mvel3Document(text, server.getProjects().now(uri));
                flatten(document.symbols(), uri, null, lowerQuery, result);
            } catch (RuntimeException e) {
                logger.debug("Workspace symbols failed for {}", uri, e);
            }
        }
        return result;
    }

    private static void flatten(List<DocumentSymbol> symbols, String uri, String container,
                                String query, List<SymbolInformation> result) {
        for (DocumentSymbol symbol : symbols) {
            if (query.isEmpty() || symbol.getName().toLowerCase().contains(query)) {
                SymbolInformation info = new SymbolInformation(
                        symbol.getName(), symbol.getKind(), new Location(uri, symbol.getRange()), container);
                result.add(info);
            }
            if (symbol.getChildren() != null) {
                flatten(symbol.getChildren(), uri, symbol.getName(), query, result);
            }
        }
    }


    @Override
    public CompletableFuture<Either3<Range, PrepareRenameResult, PrepareRenameDefaultBehavior>> prepareRename(PrepareRenameParams params) {
        return ask(params, document -> Either3.forSecond(orRefuse(() -> document.prepareRename(params.getPosition()))));
    }

    @Override
    public CompletableFuture<WorkspaceEdit> rename(RenameParams params) {
        String uri = params.getTextDocument().getUri();
        return ask(uri, document -> {
            List<TextEdit> localEdits = orRefuse(() -> document.rename(params.getPosition(), params.getNewName()));
            Map<String, List<TextEdit>> changes = new java.util.HashMap<>(Map.of(uri, localEdits));
            Optional<FileDeclaration> resolved = resolveAtCursor(uri, params.getPosition());
            if (resolved.isPresent()) {
                MvelWorkspaceIndex index = server.getWorkspaceIndex();
                String oldName = resolved.get().name();
                String newName = params.getNewName();
                String oldFqn = resolved.get().fqn();
                String newFqn = oldFqn.substring(0, oldFqn.length() - oldName.length()) + newName;
                List<Location> crossFileRefs = index.referencesOf(oldFqn);
                for (Location ref : crossFileRefs) {
                    if (ref.getUri().equals(uri)) continue;
                    changes.computeIfAbsent(ref.getUri(), k -> new ArrayList<>())
                            .add(new TextEdit(ref.getRange(), newName));
                }
                for (MvelFileIndex file : index.filesImporting(oldFqn)) {
                    String fileUri = file.uri();
                    if (fileUri.equals(uri)) continue;
                    String text = sourcesMap.getOrDefault(fileUri, readFile(fileUri));
                    if (text == null) continue;
                    String[] lines = text.split("\n", -1);
                    for (int line = 0; line < lines.length; line++) {
                        int col = lines[line].indexOf(oldFqn);
                        if (col >= 0 && lines[line].contains("import")) {
                            changes.computeIfAbsent(fileUri, k -> new ArrayList<>())
                                    .add(new TextEdit(new Range(new Position(line, col), new Position(line, col + oldFqn.length())), newFqn));
                        }
                    }
                }
            }
            return new WorkspaceEdit(changes);
        });
    }

    private static String readFile(String uri) {
        java.nio.file.Path path = Projects.toPath(uri);
        if (path == null) return null;
        try {
            return java.nio.file.Files.isRegularFile(path) ? java.nio.file.Files.readString(path) : null;
        } catch (java.io.IOException e) {
            return null;
        }
    }

    @Override
    public CompletableFuture<List<Either<Command, CodeAction>>> codeAction(CodeActionParams params) {
        String uri = params.getTextDocument().getUri();
        return ask(uri, document -> {
            List<Either<Command, CodeAction>> actions = new ArrayList<>();
            for (Diagnostic error : params.getContext().getDiagnostics()) {
                document.fixes(error).forEach((title, edit) -> {
                    CodeAction action = new CodeAction(title);
                    action.setKind(CodeActionKind.QuickFix);
                    action.setDiagnostics(List.of(error));
                    action.setEdit(new WorkspaceEdit(Map.of(uri, List.of(edit))));
                    actions.add(Either.forRight(action));
                });
            }
            return actions;
        });
    }

    /** The editor shows the message of a request that fails. */
    private static <T> T orRefuse(Supplier<T> rename) {
        try {
            return rename.get();
        } catch (RenameException e) {
            throw new ResponseErrorException(new ResponseError(ResponseErrorCode.RequestFailed, e.getMessage(), null));
        }
    }

    private <T> CompletableFuture<T> ask(TextDocumentPositionParams params, Function<Mvel3Document, T> question) {
        return ask(params.getTextDocument().getUri(), question);
    }

    /** Asks something about a document, as it is now. The answer is null if the document is not open. */
    private <T> CompletableFuture<T> ask(String uri, Function<Mvel3Document, T> question) {
        return CompletableFuture.supplyAsync(() -> {
            String text = sourcesMap.get(uri);
            if (text == null) {
                return null;
            }
            ProjectClasses project = server.getProjects().now(uri);
            Read read = readDocuments.compute(uri, (key, last) -> last != null && last.text().equals(text) && last.project() == project
                    ? last : new Read(text, project, new Mvel3Document(text, project)));
            return question.apply(read.document());
        });
    }

    private <T> T attempt(Supplier<T> supplier) {
        try {
            return supplier.get();
        } catch (Exception e) {
            logger.error("Error during operation", e);
            server.getClient().showMessage(new MessageParams(MessageType.Error, e.toString()));
        }
        return null;
    }

    public List<CompletionItem> getCompletionItems(CompletionParams completionParams) {
        return getCompletion(completionParams).getItems();
    }

    private CompletionList getCompletion(CompletionParams completionParams) {
        String uri = completionParams.getTextDocument().getUri();
        String text = sourcesMap.get(uri);
        Position caretPosition = completionParams.getPosition();

        logger.info("Completion requested for {} at position {}:{}", uri, caretPosition.getLine(), caretPosition.getCharacter());
        logger.debug("Document text length: {}", text != null ? text.length() : 0);

        Mvel3CompletionHelper helper = new Mvel3CompletionHelper(server.getProjects().now(uri));
        CompletionList completion = helper.getCompletion(text, caretPosition);
        List<CompletionItem> completionItems = completion.getItems();
        if (!snippetsSupported) {
            completionItems.removeIf(item -> item.getInsertTextFormat() == InsertTextFormat.Snippet);
        }
        for (CompletionItem item : completionItems) {
            if (item.getData() instanceof JsonObject data) {
                data.addProperty(DOCUMENT, uri);
            }
        }

        // to the editor's output channel, not as a pop-up: completion is asked for at every dot
        server.getClient().logMessage(new MessageParams(MessageType.Log,
                "Position=[" + caretPosition.getLine() + "," + caretPosition.getCharacter() + "] completionItems = "
                        + completionItemStrings(completionItems)));

        logger.info("Found {} completion items", completionItems.size());
        if (logger.isDebugEnabled()) {
            logger.debug("Completion items: {}", completionItemStrings(completionItems));
        }

        return completion;
    }

    @Override
    public void didClose(DidCloseTextDocumentParams params) {
        String uri = params.getTextDocument().getUri();
        logger.info("Document closed: {}", uri);
        sourcesMap.remove(uri);
        readDocuments.remove(uri);
        checker.closed(uri);
    }

    @Override
    public void didSave(DidSaveTextDocumentParams params) {
        String uri = params.getTextDocument().getUri();
        logger.info("Document saved: {}", uri);
        // No-op for now
    }

    // ---- cross-file resolution ------------------------------------------------------------------

    Optional<FileDeclaration> resolveAtCursor(String uri, Position position) {
        MvelWorkspaceIndex index = server.getWorkspaceIndex();
        String text = sourcesMap.get(uri);
        if (text == null || index == null) {
            return Optional.empty();
        }
        String word = wordAt(text, position);
        if (word == null) {
            return Optional.empty();
        }
        Optional<FileDeclaration> decl = index.declaration(word);
        if (decl.isPresent()) {
            return decl;
        }
        MvelFileIndex fileIndex = index.files().get(uri);
        if (fileIndex != null) {
            for (String imp : fileIndex.imports()) {
                if (imp.endsWith("." + word)) {
                    decl = index.declaration(imp);
                    if (decl.isPresent()) return decl;
                } else if (imp.endsWith(".*")) {
                    String fqn = imp.substring(0, imp.length() - 1) + word;
                    decl = index.declaration(fqn);
                    if (decl.isPresent()) return decl;
                }
            }
            if (!fileIndex.packageName().isEmpty()) {
                decl = index.declaration(fileIndex.packageName() + "." + word);
                if (decl.isPresent()) return decl;
            }
        }
        return Optional.empty();
    }

    static String wordAt(String text, Position position) {
        String[] lines = text.split("\n", -1);
        if (position.getLine() >= lines.length) return null;
        String line = lines[position.getLine()];
        int col = position.getCharacter();
        if (col >= line.length()) return null;
        int start = col;
        while (start > 0 && Character.isJavaIdentifierPart(line.charAt(start - 1))) start--;
        int end = col;
        while (end < line.length() && Character.isJavaIdentifierPart(line.charAt(end))) end++;
        return start < end ? line.substring(start, end) : null;
    }
}
