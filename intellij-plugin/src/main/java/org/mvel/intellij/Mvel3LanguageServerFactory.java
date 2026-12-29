package org.mvel.intellij;

import com.intellij.openapi.project.Project;
import com.redhat.devtools.lsp4ij.LanguageServerFactory;
import com.redhat.devtools.lsp4ij.client.LanguageClientImpl;
import com.redhat.devtools.lsp4ij.server.StreamConnectionProvider;
import org.jetbrains.annotations.NotNull;

public class Mvel3LanguageServerFactory implements LanguageServerFactory {

    @Override
    public @NotNull StreamConnectionProvider createConnectionProvider(
            @NotNull Project project) {
        return new Mvel3CommandServerProvider();
    }

    @Override
    public @NotNull LanguageClientImpl createLanguageClient(
            @NotNull Project project) {
        return new Mvel3LanguageClient(project);
    }
}
