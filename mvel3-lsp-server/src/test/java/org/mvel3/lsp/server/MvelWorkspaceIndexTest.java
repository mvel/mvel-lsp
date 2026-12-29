package org.mvel3.lsp.server;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class MvelWorkspaceIndexTest {

    @TempDir
    Path workspace;
    private MvelWorkspaceIndex index;

    @BeforeEach
    void setUp() throws IOException {
        workspace = workspace.toRealPath();
        index = new MvelWorkspaceIndex();
    }

    private Path writeMvel(String path, String text) throws IOException {
        Path file = workspace.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
        return workspace;
    }

    private String uriOf(String path) {
        return workspace.resolve(path).toUri().toString();
    }

    // ---- declaration extraction -----------------------------------------------------------------

    @Test
    void indexesClassDeclaration() throws IOException {
        writeMvel("org/pharmacy/Dose.mvel",
                "package org.pharmacy;\nclass Dose { String drug; int amount; }");
        index.scan(List.of(workspace));
        Optional<FileDeclaration> found = index.declaration("org.pharmacy.Dose");
        assertThat(found).isPresent();
        assertThat(found.get().kind()).isEqualTo(FileDeclaration.Kind.TYPE);
        assertThat(found.get().name()).isEqualTo("Dose");
        assertThat(found.get().fqn()).isEqualTo("org.pharmacy.Dose");
    }

    @Test
    void indexesFunctionDeclaration() throws IOException {
        writeMvel("org/pharmacy/Utils.mvel",
                "package org.pharmacy;\nclass Utils { static String formatDose(int amount) { return \"\" + amount; } }");
        index.scan(List.of(workspace));
        Optional<FileDeclaration> found = index.declaration("org.pharmacy.Utils.formatDose");
        assertThat(found).isPresent();
        assertThat(found.get().kind()).isEqualTo(FileDeclaration.Kind.FUNCTION);
        assertThat(found.get().name()).isEqualTo("formatDose");
    }

    @Test
    void indexesVariableDeclaration() throws IOException {
        writeMvel("org/pharmacy/Defaults.mvel",
                "package org.pharmacy;\nclass Defaults { static int defaultDose = 100; }");
        index.scan(List.of(workspace));
        Optional<FileDeclaration> found = index.declaration("org.pharmacy.Defaults.defaultDose");
        assertThat(found).isPresent();
        assertThat(found.get().kind()).isEqualTo(FileDeclaration.Kind.VARIABLE);
    }

    @Test
    void packageIncludedInFqn() throws IOException {
        writeMvel("org/pharmacy/Dose.mvel",
                "package org.pharmacy;\nclass Dose {}");
        index.scan(List.of(workspace));
        assertThat(index.declaration("Dose")).isEmpty();
        assertThat(index.declaration("org.pharmacy.Dose")).isPresent();
    }

    // ---- cross-file imports ---------------------------------------------------------------------

    @Test
    void filesImportingFindsImporter() throws IOException {
        writeMvel("org/pharmacy/Dose.mvel",
                "package org.pharmacy;\nclass Dose {}");
        writeMvel("org/pharmacy/Prescription.mvel",
                "package org.pharmacy;\nimport org.pharmacy.Dose;\nclass Prescription { Dose d; }");
        index.scan(List.of(workspace));
        List<MvelFileIndex> importers = index.filesImporting("org.pharmacy.Dose");
        assertThat(importers).hasSize(1);
        assertThat(importers.get(0).uri()).contains("Prescription");
    }

    @Test
    void wildcardImportMatchesPackage() throws IOException {
        writeMvel("org/pharmacy/Dose.mvel",
                "package org.pharmacy;\nclass Dose {}");
        writeMvel("org/clinic/Treatment.mvel",
                "package org.clinic;\nimport org.pharmacy.*;\nclass Treatment { Dose d; }");
        index.scan(List.of(workspace));
        List<MvelFileIndex> importers = index.filesImporting("org.pharmacy.Dose");
        assertThat(importers).hasSize(1);
        assertThat(importers.get(0).uri()).contains("Treatment");
    }

    // ---- incremental updates --------------------------------------------------------------------

    @Test
    void fileChangedReindexes() throws IOException {
        writeMvel("org/pharmacy/Dose.mvel",
                "package org.pharmacy;\nclass Dose {}");
        index.scan(List.of(workspace));
        assertThat(index.declaration("org.pharmacy.Dose")).isPresent();

        writeMvel("org/pharmacy/Dose.mvel",
                "package org.pharmacy;\nclass Medicine {}");
        index.fileChanged(uriOf("org/pharmacy/Dose.mvel"));
        assertThat(index.declaration("org.pharmacy.Dose")).isEmpty();
        assertThat(index.declaration("org.pharmacy.Medicine")).isPresent();
    }

    @Test
    void fileDeletedRemovesDeclarations() throws IOException {
        writeMvel("org/pharmacy/Dose.mvel",
                "package org.pharmacy;\nclass Dose {}");
        index.scan(List.of(workspace));
        assertThat(index.declaration("org.pharmacy.Dose")).isPresent();

        Files.delete(workspace.resolve("org/pharmacy/Dose.mvel"));
        index.fileChanged(uriOf("org/pharmacy/Dose.mvel"));
        assertThat(index.declaration("org.pharmacy.Dose")).isEmpty();
    }

    // ---- open document override -----------------------------------------------------------------

    @Test
    void openDocumentOverridesDisk() throws IOException {
        writeMvel("org/pharmacy/Dose.mvel",
                "package org.pharmacy;\nclass Dose {}");
        index.scan(List.of(workspace));
        assertThat(index.declaration("org.pharmacy.Dose")).isPresent();

        index.fileOpened(uriOf("org/pharmacy/Dose.mvel"),
                "package org.pharmacy;\nclass Pill { }");
        assertThat(index.declaration("org.pharmacy.Dose")).isEmpty();
        assertThat(index.declaration("org.pharmacy.Pill")).isPresent();
    }

    @Test
    void closedDocumentRevertsToDisk() throws IOException {
        writeMvel("org/pharmacy/Dose.mvel",
                "package org.pharmacy;\nclass Dose { }");
        index.scan(List.of(workspace));

        index.fileOpened(uriOf("org/pharmacy/Dose.mvel"),
                "package org.pharmacy;\nclass Pill { }");
        assertThat(index.declaration("org.pharmacy.Pill")).isPresent();

        index.fileClosed(uriOf("org/pharmacy/Dose.mvel"));
        assertThat(index.declaration("org.pharmacy.Pill")).isEmpty();
        assertThat(index.declaration("org.pharmacy.Dose")).isPresent();
    }

    // ---- type solver ----------------------------------------------------------------------------

    @Test
    void typeSolverResolvesIndexedType() throws IOException {
        writeMvel("org/pharmacy/Dose.mvel",
                "package org.pharmacy;\nclass Dose { String drug; }");
        index.scan(List.of(workspace));
        var result = index.typeSolver().tryToSolveType("org.pharmacy.Dose");
        assertThat(result.isSolved()).isTrue();
    }

    @Test
    void typeSolverReturnsUnsolvedForUnknownType() {
        index.scan(List.of(workspace));
        var result = index.typeSolver().tryToSolveType("org.pharmacy.Unknown");
        assertThat(result.isSolved()).isFalse();
    }
}
