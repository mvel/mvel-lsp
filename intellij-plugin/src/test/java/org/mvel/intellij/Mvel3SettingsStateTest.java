package org.mvel.intellij;

import com.intellij.util.xmlb.XmlSerializerUtil;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class Mvel3SettingsStateTest {

    @Test
    void default_java_home_is_empty_string() {
        var state = new Mvel3SettingsState();
        assertEquals("", state.javaHome);
    }

    @Test
    void default_project_detect_is_true() {
        var state = new Mvel3SettingsState();
        assertTrue(state.projectDetect);
    }

    @Test
    void default_classpath_is_empty_list() {
        var state = new Mvel3SettingsState();
        assertNotNull(state.classPath);
        assertTrue(state.classPath.isEmpty());
    }

    @Test
    void default_sourcepath_is_empty_list() {
        var state = new Mvel3SettingsState();
        assertNotNull(state.sourcePath);
        assertTrue(state.sourcePath.isEmpty());
    }

    @Test
    void getState_returns_this() {
        var state = new Mvel3SettingsState();
        assertSame(state, state.getState());
    }

    @Test
    void loadState_copies_java_home() {
        var source = new Mvel3SettingsState();
        source.javaHome = "/custom/jdk";
        var target = new Mvel3SettingsState();
        target.loadState(source);
        assertEquals("/custom/jdk", target.javaHome);
    }

    @Test
    void loadState_copies_project_detect_false() {
        var source = new Mvel3SettingsState();
        source.projectDetect = false;
        var target = new Mvel3SettingsState();
        target.loadState(source);
        assertFalse(target.projectDetect);
    }

    @Test
    void loadState_copies_classpath_entries() {
        var source = new Mvel3SettingsState();
        source.classPath = new ArrayList<>(List.of("/lib/a.jar", "/lib/b.jar"));
        var target = new Mvel3SettingsState();
        target.loadState(source);
        assertEquals(List.of("/lib/a.jar", "/lib/b.jar"), target.classPath);
    }

    @Test
    void loadState_copies_sourcepath_entries() {
        var source = new Mvel3SettingsState();
        source.sourcePath = new ArrayList<>(List.of("/src/main", "/src/test"));
        var target = new Mvel3SettingsState();
        target.loadState(source);
        assertEquals(List.of("/src/main", "/src/test"), target.sourcePath);
    }

    @Test
    void loadState_copies_all_non_default_fields() {
        var source = new Mvel3SettingsState();
        source.javaHome = "/opt/jdk-21";
        source.projectDetect = false;
        source.classPath = new ArrayList<>(List.of("/cp1", "/cp2"));
        source.sourcePath = new ArrayList<>(List.of("/sp1"));

        var target = new Mvel3SettingsState();
        target.loadState(source);

        assertEquals("/opt/jdk-21", target.javaHome);
        assertFalse(target.projectDetect);
        assertEquals(List.of("/cp1", "/cp2"), target.classPath);
        assertEquals(List.of("/sp1"), target.sourcePath);
    }
}
