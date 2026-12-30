package org.mvel.intellij;

import org.junit.jupiter.api.Test;

import javax.swing.table.DefaultTableModel;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class Mvel3SettingsConfigurableTest {

    @Test
    void getTableEntries_returns_empty_for_empty_model() {
        var model = new DefaultTableModel(new Object[]{"Entry"}, 0);
        assertEquals(List.of(),
            Mvel3SettingsConfigurable.getTableEntries(model));
    }

    @Test
    void getTableEntries_returns_non_blank_entries() {
        var model = new DefaultTableModel(new Object[]{"Entry"}, 0);
        model.addRow(new Object[]{"/lib/a.jar"});
        model.addRow(new Object[]{"/lib/b.jar"});
        assertEquals(List.of("/lib/a.jar", "/lib/b.jar"),
            Mvel3SettingsConfigurable.getTableEntries(model));
    }

    @Test
    void getTableEntries_filters_blank_entries() {
        var model = new DefaultTableModel(new Object[]{"Entry"}, 0);
        model.addRow(new Object[]{"/lib/a.jar"});
        model.addRow(new Object[]{""});
        model.addRow(new Object[]{"   "});
        model.addRow(new Object[]{"/lib/b.jar"});
        assertEquals(List.of("/lib/a.jar", "/lib/b.jar"),
            Mvel3SettingsConfigurable.getTableEntries(model));
    }

    @Test
    void getTableEntries_filters_null_entries() {
        var model = new DefaultTableModel(new Object[]{"Entry"}, 0);
        model.addRow(new Object[]{"/lib/a.jar"});
        model.addRow(new Object[]{(String) null});
        assertEquals(List.of("/lib/a.jar"),
            Mvel3SettingsConfigurable.getTableEntries(model));
    }

    @Test
    void getTableEntries_preserves_paths_with_spaces() {
        var model = new DefaultTableModel(new Object[]{"Entry"}, 0);
        model.addRow(new Object[]{"/my libs/special.jar"});
        assertEquals(List.of("/my libs/special.jar"),
            Mvel3SettingsConfigurable.getTableEntries(model));
    }

    @Test
    void getTableEntries_preserves_insertion_order() {
        var model = new DefaultTableModel(new Object[]{"Entry"}, 0);
        model.addRow(new Object[]{"c"});
        model.addRow(new Object[]{"a"});
        model.addRow(new Object[]{"b"});
        assertEquals(List.of("c", "a", "b"),
            Mvel3SettingsConfigurable.getTableEntries(model));
    }
}
