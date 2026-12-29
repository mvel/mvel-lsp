package org.mvel3.lsp.server;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import org.eclipse.lsp4j.DidChangeConfigurationParams;
import org.eclipse.lsp4j.DidChangeWatchedFilesParams;
import org.eclipse.lsp4j.DidChangeWorkspaceFoldersParams;
import org.eclipse.lsp4j.SymbolInformation;
import org.eclipse.lsp4j.WorkspaceSymbol;
import org.eclipse.lsp4j.WorkspaceSymbolParams;
import org.eclipse.lsp4j.jsonrpc.messages.Either;
import org.eclipse.lsp4j.services.WorkspaceService;

import java.util.concurrent.CompletableFuture;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Tells {@link Projects} what the user configures and which files change. */
public class Mvel3LspWorkspaceService implements WorkspaceService {

    private static final Logger logger = LoggerFactory.getLogger(Mvel3LspWorkspaceService.class);

    /** The section {@code mvel3} of the settings, as far as it is about the project. */
    private record Section(ProjectSection project) {
        private record ProjectSection(List<String> classPath, List<String> sourcePath, Boolean detect) {
        }
    }

    private final Projects projects;
    private final Mvel3LspDocumentService textService;
    private final MvelWorkspaceIndex workspaceIndex;

    Mvel3LspWorkspaceService(Projects projects, Mvel3LspDocumentService textService, MvelWorkspaceIndex workspaceIndex) {
        this.projects = projects;
        this.textService = textService;
        this.workspaceIndex = workspaceIndex;
    }

    @Override
    public void didChangeConfiguration(DidChangeConfigurationParams params) {
        projects.setSettings(settings(params.getSettings()));
    }

    @Override
    public void didChangeWatchedFiles(DidChangeWatchedFilesParams params) {
        params.getChanges().forEach(change -> {
            projects.fileChanged(change.getUri());
            workspaceIndex.fileChanged(change.getUri());
        });
    }

    @Override
    public void didChangeWorkspaceFolders(DidChangeWorkspaceFoldersParams params) {
        List<Path> folders = new ArrayList<>(projects.workspaceFolders());
        params.getEvent().getRemoved().forEach(folder -> folders.remove(Projects.toPath(folder.getUri())));
        params.getEvent().getAdded().forEach(folder -> {
            Path path = Projects.toPath(folder.getUri());
            if (path != null) {
                folders.add(path);
            }
        });
        projects.setWorkspaceFolders(folders);
    }

    @SuppressWarnings("deprecation")
    @Override
    public CompletableFuture<Either<List<? extends SymbolInformation>, List<? extends WorkspaceSymbol>>> symbol(WorkspaceSymbolParams params) {
        return CompletableFuture.supplyAsync(() -> Either.forLeft(textService.workspaceSymbols(params.getQuery())));
    }


    /**
     * Reads {@code {"mvel3": {"project": {"classPath": [], "sourcePath": [], "detect": true}}}}.
     * What is missing has its default: an editor that sends no settings has not said that a build
     * tool may be run.
     */
    static Projects.Settings settings(Object json) {
        Projects.Settings defaults = Projects.Settings.DEFAULT;
        try {
            if (json instanceof JsonObject object) {
                Section section = new Gson().fromJson(object.get("mvel3"), Section.class);
                if (section != null && section.project() != null) {
                    Section.ProjectSection project = section.project();
                    return new Projects.Settings(
                            project.classPath() == null ? defaults.classPath() : project.classPath(),
                            project.sourcePath() == null ? defaults.sourcePath() : project.sourcePath(),
                            project.detect() == null ? defaults.detect() : project.detect());
                }
            }
        } catch (JsonParseException e) {
            logger.warn("Settings that cannot be read: {}", json, e);
        }
        return defaults;
    }
}
