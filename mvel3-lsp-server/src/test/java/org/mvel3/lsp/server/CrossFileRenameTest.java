package org.mvel3.lsp.server;

import org.eclipse.lsp4j.Location;
import org.eclipse.lsp4j.Position;
import org.eclipse.lsp4j.Range;
import org.eclipse.lsp4j.TextEdit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class CrossFileRenameTest {

    @TempDir
    Path workspace;
    private MvelWorkspaceIndex index;

    @BeforeEach
    void setUp() throws IOException {
        workspace = workspace.toRealPath();
        index = new MvelWorkspaceIndex();
    }

    private void writeMvel(String path, String text) throws IOException {
        Path file = workspace.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    private String uriOf(String path) {
        return workspace.resolve(path).toUri().toString();
    }

    @Test
    void renameTypeProducesEditsForReferencingFiles() throws IOException {
        writeMvel("org/pharmacy/Dose.mvel",
                "package org.pharmacy;\nclass Dose { String drug; }");
        writeMvel("org/pharmacy/Prescription.mvel",
                "package org.pharmacy;\nimport org.pharmacy.Dose;\nclass Prescription { Dose d; }");
        index.scan(List.of(workspace));

        String oldFqn = "org.pharmacy.Dose";
        String oldName = "Dose";
        String newName = "Medication";
        String newFqn = "org.pharmacy.Medication";

        List<Location> refs = index.referencesOf(oldFqn);
        assertThat(refs).isNotEmpty();

        Map<String, List<TextEdit>> changes = new HashMap<>();
        for (Location ref : refs) {
            changes.computeIfAbsent(ref.getUri(), k -> new ArrayList<>())
                    .add(new TextEdit(ref.getRange(), newName));
        }
        for (MvelFileIndex file : index.filesImporting(oldFqn)) {
            String fileUri = file.uri();
            String text = Files.readString(workspace.resolve(
                    fileUri.replace(workspace.toUri().toString(), "")));
            String[] lines = text.split("\n", -1);
            for (int line = 0; line < lines.length; line++) {
                int col = lines[line].indexOf(oldFqn);
                if (col >= 0 && lines[line].contains("import")) {
                    changes.computeIfAbsent(fileUri, k -> new ArrayList<>())
                            .add(new TextEdit(new Range(new Position(line, col),
                                    new Position(line, col + oldFqn.length())), newFqn));
                }
            }
        }

        assertThat(changes).containsKey(uriOf("org/pharmacy/Prescription.mvel"));
        List<TextEdit> prescriptionEdits = changes.get(uriOf("org/pharmacy/Prescription.mvel"));
        assertThat(prescriptionEdits).isNotEmpty();
        assertThat(prescriptionEdits.stream().map(TextEdit::getNewText))
                .contains(newName, newFqn);
    }

    @Test
    void noEditsForUnrelatedFiles() throws IOException {
        writeMvel("org/pharmacy/Dose.mvel",
                "package org.pharmacy;\nclass Dose { String drug; }");
        writeMvel("org/clinic/Treatment.mvel",
                "package org.clinic;\nclass Treatment { String name; }");
        index.scan(List.of(workspace));

        List<Location> refs = index.referencesOf("org.pharmacy.Dose");
        assertThat(refs.stream().map(Location::getUri))
                .noneMatch(uri -> uri.contains("Treatment"));
    }
}
