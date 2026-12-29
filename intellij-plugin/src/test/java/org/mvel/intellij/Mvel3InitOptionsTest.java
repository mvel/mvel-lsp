package org.mvel.intellij;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class Mvel3InitOptionsTest {

    @Test
    void default_settings_produce_expected_json() {
        JsonObject json = Mvel3InitOptions.build("", true, List.of(), List.of());
        JsonObject mvel3 = json.getAsJsonObject("mvel3");
        assertNotNull(mvel3);
        JsonObject project = mvel3.getAsJsonObject("project");
        assertTrue(project.get("detect").getAsBoolean());
        assertEquals(0, project.getAsJsonArray("classPath").size());
        assertEquals(0, project.getAsJsonArray("sourcePath").size());
    }

    @Test
    void custom_classpath_appears_in_json() {
        JsonObject json = Mvel3InitOptions.build("", true,
            List.of("/lib/a.jar", "/lib/b.jar"), List.of());
        var cp = json.getAsJsonObject("mvel3")
            .getAsJsonObject("project")
            .getAsJsonArray("classPath");
        assertEquals(2, cp.size());
        assertEquals("/lib/a.jar", cp.get(0).getAsString());
        assertEquals("/lib/b.jar", cp.get(1).getAsString());
    }

    @Test
    void custom_sourcepath_appears_in_json() {
        JsonObject json = Mvel3InitOptions.build("", true,
            List.of(), List.of("/src/main"));
        var sp = json.getAsJsonObject("mvel3")
            .getAsJsonObject("project")
            .getAsJsonArray("sourcePath");
        assertEquals(1, sp.size());
        assertEquals("/src/main", sp.get(0).getAsString());
    }

    @Test
    void project_detect_false() {
        JsonObject json = Mvel3InitOptions.build("", false, List.of(), List.of());
        assertFalse(json.getAsJsonObject("mvel3")
            .getAsJsonObject("project")
            .get("detect").getAsBoolean());
    }

    @Test
    void java_home_appears_in_json() {
        JsonObject json = Mvel3InitOptions.build("/custom/jdk", true,
            List.of(), List.of());
        assertEquals("/custom/jdk",
            json.getAsJsonObject("mvel3")
                .getAsJsonObject("java")
                .get("home").getAsString());
    }

    @Test
    void paths_with_spaces_preserved() {
        JsonObject json = Mvel3InitOptions.build("/my path/jdk", true,
            List.of("/my libs/a.jar"), List.of());
        assertEquals("/my path/jdk",
            json.getAsJsonObject("mvel3")
                .getAsJsonObject("java")
                .get("home").getAsString());
        assertEquals("/my libs/a.jar",
            json.getAsJsonObject("mvel3")
                .getAsJsonObject("project")
                .getAsJsonArray("classPath")
                .get(0).getAsString());
    }
}
