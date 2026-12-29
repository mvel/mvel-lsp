package org.mvel3.lsp.server;

import org.eclipse.lsp4j.Location;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CrossFileReferencesTest {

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

    @Test
    void referencesAcrossMultipleFiles() throws IOException {
        writeMvel("org/pharmacy/Dose.mvel",
                "package org.pharmacy;\nclass Dose { String drug; }");
        writeMvel("org/pharmacy/Prescription.mvel",
                "package org.pharmacy;\nimport org.pharmacy.Dose;\nclass Prescription { Dose d; }");
        writeMvel("org/clinic/Treatment.mvel",
                "package org.clinic;\nimport org.pharmacy.Dose;\nclass Treatment { Dose medicine; }");
        index.scan(List.of(workspace));

        List<Location> refs = index.referencesOf("org.pharmacy.Dose");
        assertThat(refs).isNotEmpty();
        assertThat(refs.stream().map(Location::getUri))
                .anyMatch(uri -> uri.contains("Prescription"))
                .anyMatch(uri -> uri.contains("Treatment"));
    }

    @Test
    void referencesWithWildcardImport() throws IOException {
        writeMvel("org/pharmacy/Dose.mvel",
                "package org.pharmacy;\nclass Dose { String drug; }");
        writeMvel("org/clinic/Treatment.mvel",
                "package org.clinic;\nimport org.pharmacy.*;\nclass Treatment { Dose medicine; }");
        index.scan(List.of(workspace));

        List<Location> refs = index.referencesOf("org.pharmacy.Dose");
        assertThat(refs).isNotEmpty();
        assertThat(refs.stream().map(Location::getUri))
                .anyMatch(uri -> uri.contains("Treatment"));
    }

    @Test
    void samePackageReferencesWithoutExplicitImport() throws IOException {
        writeMvel("org/pharmacy/Dose.mvel",
                "package org.pharmacy;\nclass Dose { String drug; }");
        writeMvel("org/pharmacy/Prescription.mvel",
                "package org.pharmacy;\nclass Prescription { Dose d; }");
        index.scan(List.of(workspace));

        List<Location> refs = index.referencesOf("org.pharmacy.Dose");
        assertThat(refs.stream().map(Location::getUri))
                .anyMatch(uri -> uri.contains("Prescription"));
    }

    @Test
    void noFalseReferencesForLocalOnlySymbol() throws IOException {
        writeMvel("org/pharmacy/Dose.mvel",
                "package org.pharmacy;\nclass Dose { String drug; }");
        writeMvel("org/clinic/Treatment.mvel",
                "package org.clinic;\nclass Treatment { String drug; }");
        index.scan(List.of(workspace));

        List<Location> refs = index.referencesOf("org.pharmacy.Dose");
        assertThat(refs.stream().map(Location::getUri))
                .noneMatch(uri -> uri.contains("Treatment"));
    }
}
