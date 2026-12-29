package org.mvel3.completion;

import org.eclipse.lsp4j.InlayHint;
import org.eclipse.lsp4j.InlayHintKind;
import org.eclipse.lsp4j.Position;
import org.eclipse.lsp4j.Range;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class InlayHintsTest {

    private static final Range WHOLE = new Range(new Position(0, 0), new Position(100, 0));

    private static List<InlayHint> hintsOf(String text) {
        return new Mvel3Document(text, ProjectClasses.NONE).inlayHints(WHOLE);
    }

    @Test
    void varDeclaration_showsInferredType() {
        List<InlayHint> hints = hintsOf("class C { void m() { var name = \"Ann\"; } }");
        assertThat(hints).anyMatch(h ->
                h.getLabel().getLeft().contains("String") && h.getKind() == InlayHintKind.Type);
    }

    @Test
    void varDeclaration_showsListType() {
        String text = """
                import java.util.List;
                class C {
                    void m(List<String> names) {
                        var copy = names;
                    }
                }
                """;
        List<InlayHint> hints = hintsOf(text);
        assertThat(hints).anyMatch(h -> h.getLabel().getLeft().contains("List"));
    }

    @Test
    void explicitType_noHint() {
        List<InlayHint> hints = hintsOf("class C { void m() { String name = \"Ann\"; } }");
        assertThat(hints).isEmpty();
    }

    @Test
    void emptyDocument_noHints() {
        assertThat(hintsOf("")).isEmpty();
    }
}
