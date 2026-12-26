package org.mvel3.completion;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.eclipse.lsp4j.Diagnostic;
import org.eclipse.lsp4j.TextEdit;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** What the editor offers to do about an error. */
class QuickFixTest {

    private static final ProjectClasses PROJECT = new ProjectClasses(List.of(), List.of());

    private static Map<String, TextEdit> fixesIn(String text) {
        List<Diagnostic> errors = new ArrayList<>(SyntaxErrors.of(text));
        errors.addAll(TypeErrors.of(text, PROJECT));
        assertThat(errors).hasSize(1);
        return new Mvel3Document(text, PROJECT).fixes(errors.get(0));
    }

    private static String applied(String text, TextEdit edit) {
        Positions positions = new Positions(text);
        return text.substring(0, positions.offsetOf(edit.getRange().getStart())) + edit.getNewText()
                + text.substring(positions.offsetOf(edit.getRange().getEnd()));
    }

    @Test
    void anUnknownType_canBeImported() {
        String text = "package org.clinic;\n\nimport java.util.Map;\n\nclass A { List<String> names; }";

        Map<String, TextEdit> fixes = fixesIn(text);

        assertThat(fixes.keySet()).startsWith("Import 'java.util.List'").contains("Import 'java.awt.List'");
        String fixed = applied(text, fixes.get("Import 'java.util.List'"));
        assertThat(fixed).isEqualTo("package org.clinic;\n\nimport java.util.Map;\nimport java.util.List;\n\nclass A { List<String> names; }");
        assertThat(TypeErrors.of(fixed, PROJECT)).isEmpty();
    }

    @Test
    void aTypeThatIsUsedForItsStaticMembers_canBeImported() {
        assertThat(fixesIn("class A { void a() { Collections.emptyList(); } }")).containsKey("Import 'java.util.Collections'");
    }

    @Test
    void aMissingSemicolon_canBeInserted() {
        String text = "var a = 1\nvar b = 2;";

        assertThat(applied(text, fixesIn(text).get("Insert ';'"))).isEqualTo("var a = 1;\nvar b = 2;");
    }

    @Test
    void forOtherErrors_nothingIsOffered() {
        assertThat(fixesIn("class A { int i = 3.5; }")).isEmpty();
        assertThat(fixesIn("class A { void a() { nothing.foo(); } }")).isEmpty();
        assertThat(fixesIn("class A { NoSuchTypeAnywhere a; }")).isEmpty();
    }
}
