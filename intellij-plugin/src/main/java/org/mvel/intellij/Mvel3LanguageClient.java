package org.mvel.intellij;

import com.intellij.openapi.project.Project;
import com.redhat.devtools.lsp4ij.ServerStatus;
import com.redhat.devtools.lsp4ij.client.LanguageClientImpl;

import java.util.List;

public class Mvel3LanguageClient extends LanguageClientImpl {

    public Mvel3LanguageClient(Project project) {
        super(project);
    }

    @Override
    protected Object createSettings() {
        return buildSettings(Mvel3SettingsState.getInstance());
    }

    static Object buildSettings(Mvel3SettingsState s) {
        if (s == null) {
            return Mvel3InitOptions.build("", true, List.of(), List.of());
        }
        return Mvel3InitOptions.build(
            s.javaHome, s.projectDetect, s.classPath, s.sourcePath);
    }

    @Override
    public void handleServerStatusChanged(ServerStatus serverStatus) {
        if (serverStatus == ServerStatus.started) {
            triggerChangeConfiguration();
        }
    }
}
