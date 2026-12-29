package org.mvel.intellij;

import com.intellij.ide.plugins.PluginManagerCore;
import com.intellij.openapi.extensions.PluginId;
import com.redhat.devtools.lsp4ij.server.ProcessStreamConnectionProvider;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

public class Mvel3CommandServerProvider extends ProcessStreamConnectionProvider {

    private static final String SERVER_JAR_NAME =
        "mvel3-lsp-server-jar-with-dependencies.jar";

    public Mvel3CommandServerProvider() {
        Mvel3SettingsState settings = Mvel3SettingsState.getInstance();
        String javaHome = settings != null ? settings.javaHome : "";
        String envJavaHome = System.getenv("JAVA_HOME");
        String javaExe = JavaResolver.resolve(javaHome, envJavaHome);

        Path serverJar = findServerJar();
        List<String> commands = Arrays.asList(
            javaExe, "-jar", serverJar.toString()
        );
        super.setCommands(commands);
    }

    private static Path findServerJar() {
        var plugin = PluginManagerCore.getPlugin(
            PluginId.getId("org.mvel.intellij"));
        if (plugin == null) {
            throw new IllegalStateException("MVEL3 plugin not found");
        }
        return plugin.getPluginPath()
            .resolve("server")
            .resolve(SERVER_JAR_NAME);
    }
}
