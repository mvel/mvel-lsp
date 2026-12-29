package org.mvel.intellij;

import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory;
import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.openapi.ui.TextFieldWithBrowseButton;
import com.redhat.devtools.lsp4ij.LanguageServerManager;
import com.intellij.ui.ToolbarDecorator;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.FormBuilder;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.Nullable;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.util.ArrayList;
import java.util.List;

public class Mvel3SettingsConfigurable implements Configurable {

    private TextFieldWithBrowseButton javaHomeField;
    private JBCheckBox projectDetectBox;
    private DefaultTableModel classPathModel;
    private DefaultTableModel sourcePathModel;

    @Nls(capitalization = Nls.Capitalization.Title)
    @Override
    public String getDisplayName() {
        return "MVEL3";
    }

    @Override
    public @Nullable JComponent createComponent() {
        javaHomeField = new TextFieldWithBrowseButton();
        javaHomeField.addBrowseFolderListener(
            "Select Java Home", "JDK installation directory",
            null,
            FileChooserDescriptorFactory.createSingleFolderDescriptor());

        projectDetectBox = new JBCheckBox(
            "Detect project classpath via Maven/Gradle");

        classPathModel = new DefaultTableModel(
            new Object[]{"Classpath Entry"}, 0);
        JBTable classPathTable = new JBTable(classPathModel);
        JPanel classPathPanel = ToolbarDecorator
            .createDecorator(classPathTable)
            .setAddAction(b -> classPathModel.addRow(new Object[]{""}))
            .setRemoveAction(b -> {
                int row = classPathTable.getSelectedRow();
                if (row >= 0) classPathModel.removeRow(row);
            })
            .createPanel();

        sourcePathModel = new DefaultTableModel(
            new Object[]{"Source Path Entry"}, 0);
        JBTable sourcePathTable = new JBTable(sourcePathModel);
        JPanel sourcePathPanel = ToolbarDecorator
            .createDecorator(sourcePathTable)
            .setAddAction(b -> sourcePathModel.addRow(new Object[]{""}))
            .setRemoveAction(b -> {
                int row = sourcePathTable.getSelectedRow();
                if (row >= 0) sourcePathModel.removeRow(row);
            })
            .createPanel();

        Mvel3SettingsState settings = Mvel3SettingsState.getInstance();
        if (settings != null) {
            javaHomeField.setText(settings.javaHome);
            projectDetectBox.setSelected(settings.projectDetect);
            settings.classPath.forEach(
                p -> classPathModel.addRow(new Object[]{p}));
            settings.sourcePath.forEach(
                p -> sourcePathModel.addRow(new Object[]{p}));
        }

        return FormBuilder.createFormBuilder()
            .addLabeledComponent(new JBLabel("Java Home:"), javaHomeField)
            .addComponent(projectDetectBox)
            .addLabeledComponent(new JBLabel("Additional Classpath:"),
                classPathPanel)
            .addLabeledComponent(new JBLabel("Additional Source Paths:"),
                sourcePathPanel)
            .addComponentFillVertically(new JPanel(), 0)
            .getPanel();
    }

    @Override
    public boolean isModified() {
        Mvel3SettingsState s = Mvel3SettingsState.getInstance();
        if (s == null) return false;
        return !javaHomeField.getText().equals(s.javaHome)
            || projectDetectBox.isSelected() != s.projectDetect
            || !getTableEntries(classPathModel).equals(s.classPath)
            || !getTableEntries(sourcePathModel).equals(s.sourcePath);
    }

    @Override
    public void apply() {
        Mvel3SettingsState s = Mvel3SettingsState.getInstance();
        if (s == null) return;
        s.javaHome = javaHomeField.getText();
        s.projectDetect = projectDetectBox.isSelected();
        s.classPath = getTableEntries(classPathModel);
        s.sourcePath = getTableEntries(sourcePathModel);
        for (var project : ProjectManager.getInstance().getOpenProjects()) {
            LanguageServerManager.getInstance(project)
                .stop("org.mvel.intellij.mvel3Server");
            LanguageServerManager.getInstance(project)
                .start("org.mvel.intellij.mvel3Server");
        }
    }

    @Override
    public void reset() {
        Mvel3SettingsState s = Mvel3SettingsState.getInstance();
        if (s == null) return;
        javaHomeField.setText(s.javaHome);
        projectDetectBox.setSelected(s.projectDetect);
        classPathModel.setRowCount(0);
        s.classPath.forEach(p -> classPathModel.addRow(new Object[]{p}));
        sourcePathModel.setRowCount(0);
        s.sourcePath.forEach(p -> sourcePathModel.addRow(new Object[]{p}));
    }

    private static List<String> getTableEntries(DefaultTableModel model) {
        List<String> entries = new ArrayList<>();
        for (int i = 0; i < model.getRowCount(); i++) {
            String val = (String) model.getValueAt(i, 0);
            if (val != null && !val.isBlank()) entries.add(val);
        }
        return entries;
    }
}
