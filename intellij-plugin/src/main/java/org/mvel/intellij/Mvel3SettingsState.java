package org.mvel.intellij;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.components.State;
import com.intellij.openapi.components.Storage;
import com.intellij.util.xmlb.XmlSerializerUtil;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

@State(name = "Mvel3Settings", storages = @Storage("mvel3.xml"))
public class Mvel3SettingsState implements PersistentStateComponent<Mvel3SettingsState> {

    public String javaHome = "";
    public boolean projectDetect = true;
    public List<String> classPath = new ArrayList<>();
    public List<String> sourcePath = new ArrayList<>();

    public static Mvel3SettingsState getInstance() {
        return ApplicationManager.getApplication()
            .getService(Mvel3SettingsState.class);
    }

    @Override
    public Mvel3SettingsState getState() {
        return this;
    }

    @Override
    public void loadState(@NotNull Mvel3SettingsState state) {
        XmlSerializerUtil.copyBean(state, this);
    }
}
