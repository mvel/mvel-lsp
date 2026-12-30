package org.mvel3.benchmarks;

import org.eclipse.lsp4j.Position;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mvel3.completion.Mvel3CompletionHelper;
import org.mvel3.completion.ProjectClasses;
import org.mvel3.completion.SyntaxErrors;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class BenchmarkDocumentsTest {

    @Test
    void scriptOfSize_producesApproximateLineCount() {
        String script = BenchmarkDocuments.scriptOfSize(100);
        long lines = script.lines().count();
        assertThat(lines).isBetween(90L, 120L);
    }

    @Test
    void scriptOfSize_isSyntacticallyValid() {
        String script = BenchmarkDocuments.scriptOfSize(50);
        assertThat(SyntaxErrors.of(script)).isEmpty();
    }

    @Test
    void compilationUnitOfSize_isSyntacticallyValid() {
        String unit = BenchmarkDocuments.compilationUnitOfSize(100);
        assertThat(SyntaxErrors.of(unit)).isEmpty();
    }

    @Test
    void workspaceOfSize_createsFiles(@TempDir Path tempDir) throws Exception {
        BenchmarkDocuments.workspaceOfSize(10, tempDir);
        long count = Files.walk(tempDir).filter(p -> p.toString().endsWith(".mvel")).count();
        assertThat(count).isEqualTo(10);
    }

    @Test
    void workspaceOfSize_filesHaveCrossReferences(@TempDir Path tempDir) throws Exception {
        BenchmarkDocuments.workspaceOfSize(10, tempDir);
        long withImports = Files.walk(tempDir)
                .filter(p -> p.toString().endsWith(".mvel"))
                .filter(p -> {
                    try { return Files.readString(p).contains("import"); }
                    catch (Exception e) { return false; }
                }).count();
        assertThat(withImports).isGreaterThan(0);
    }

    @Test
    void createProjectClasses_resolvesDomainTypes() {
        ProjectClasses project = BenchmarkDocuments.createProjectClasses();
        assertThat(project).isNotNull();
        Mvel3CompletionHelper helper = new Mvel3CompletionHelper(project);
        String doc = "import org.mvel3.domain.Person;\nclass T { void m(Person p) { p.<caret> } }";
        String text = doc.replace("<caret>", "");
        int caretOffset = doc.indexOf("<caret>");
        assertThat(helper.getCompletionItems(text, BenchmarkDocuments.positionOf(text, caretOffset)))
                .isNotEmpty();
    }

    @Test
    void caretPositionInMiddle_returnsValidPosition() {
        String text = BenchmarkDocuments.scriptOfSize(20);
        Position pos = BenchmarkDocuments.caretPositionInMiddle(text);
        assertThat(pos.getLine()).isGreaterThan(0);
        assertThat(pos.getLine()).isLessThan((int) text.lines().count());
    }
}
