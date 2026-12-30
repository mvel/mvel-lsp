package org.mvel.intellij;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class Mvel3LanguageClientTest {

    @Test
    void buildSettings_with_null_state_returns_defaults() {
        Object result = Mvel3LanguageClient.buildSettings(null);
        assertInstanceOf(JsonObject.class, result);
        JsonObject json = (JsonObject) result;
        JsonObject mvel3 = json.getAsJsonObject("mvel3");
        assertEquals("", mvel3.getAsJsonObject("java").get("home").getAsString());
        assertTrue(mvel3.getAsJsonObject("project").get("detect").getAsBoolean());
        assertEquals(0, mvel3.getAsJsonObject("project")
            .getAsJsonArray("classPath").size());
        assertEquals(0, mvel3.getAsJsonObject("project")
            .getAsJsonArray("sourcePath").size());
    }

    @Test
    void buildSettings_passes_state_fields_to_init_options() {
        var state = new Mvel3SettingsState();
        state.javaHome = "/opt/jdk-21";
        state.projectDetect = false;
        state.classPath = new ArrayList<>(List.of("/lib/a.jar"));
        state.sourcePath = new ArrayList<>(List.of("/src/main"));

        Object result = Mvel3LanguageClient.buildSettings(state);
        JsonObject json = (JsonObject) result;
        JsonObject mvel3 = json.getAsJsonObject("mvel3");

        assertEquals("/opt/jdk-21",
            mvel3.getAsJsonObject("java").get("home").getAsString());
        assertFalse(
            mvel3.getAsJsonObject("project").get("detect").getAsBoolean());
        assertEquals("/lib/a.jar",
            mvel3.getAsJsonObject("project")
                .getAsJsonArray("classPath").get(0).getAsString());
        assertEquals("/src/main",
            mvel3.getAsJsonObject("project")
                .getAsJsonArray("sourcePath").get(0).getAsString());
    }

    @Test
    void buildSettings_with_default_state_matches_null_fallback() {
        var defaultState = new Mvel3SettingsState();
        JsonObject fromDefault = (JsonObject) Mvel3LanguageClient.buildSettings(defaultState);
        JsonObject fromNull = (JsonObject) Mvel3LanguageClient.buildSettings(null);
        assertEquals(fromNull, fromDefault);
    }
}
