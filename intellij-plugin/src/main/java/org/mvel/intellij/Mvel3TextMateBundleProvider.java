package org.mvel.intellij;

import com.intellij.ide.plugins.PluginManagerCore;
import com.intellij.openapi.extensions.PluginId;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.plugins.textmate.api.TextMateBundleProvider;

import java.nio.file.Path;
import java.util.Collections;
import java.util.List;

public class Mvel3TextMateBundleProvider implements TextMateBundleProvider {

    @Override
    public @NotNull List<PluginBundle> getBundles() {
        var plugin = PluginManagerCore.getPlugin(
            PluginId.getId("org.mvel.intellij"));
        if (plugin == null) {
            return Collections.emptyList();
        }
        Path bundlePath = plugin.getPluginPath()
            .resolve("textmate");
        return List.of(new PluginBundle("mvel3-textmate", bundlePath));
    }
}
