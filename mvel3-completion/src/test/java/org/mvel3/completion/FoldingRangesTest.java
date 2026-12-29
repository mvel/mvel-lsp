package org.mvel3.completion;

import org.eclipse.lsp4j.FoldingRange;
import org.eclipse.lsp4j.FoldingRangeKind;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class FoldingRangesTest {

    @Test
    void classBody_isFoldable() {
        String text = """
                class Clinic {
                    void treat() {
                    }
                }
                """;
        List<FoldingRange> ranges = FoldingRanges.of(text);
        assertThat(ranges).anyMatch(r -> r.getStartLine() == 0 && r.getEndLine() == 3 && FoldingRangeKind.Region.equals(r.getKind()));
    }

    @Test
    void methodBody_isFoldable() {
        String text = """
                class Clinic {
                    void treat() {
                        int x = 1;
                    }
                }
                """;
        List<FoldingRange> ranges = FoldingRanges.of(text);
        assertThat(ranges).anyMatch(r -> r.getStartLine() == 1 && r.getEndLine() == 3 && FoldingRangeKind.Region.equals(r.getKind()));
    }

    @Test
    void multiLineComment_isFoldable() {
        String text = """
                /*
                 * A comment that spans
                 * multiple lines.
                 */
                class A { }
                """;
        List<FoldingRange> ranges = FoldingRanges.of(text);
        assertThat(ranges).anyMatch(r -> r.getStartLine() == 0 && r.getEndLine() == 3 && FoldingRangeKind.Comment.equals(r.getKind()));
    }

    @Test
    void importGroup_isFoldable() {
        String text = """
                import java.util.List;
                import java.util.Map;
                import java.util.Set;

                class A { }
                """;
        List<FoldingRange> ranges = FoldingRanges.of(text);
        assertThat(ranges).anyMatch(r -> r.getStartLine() == 0 && r.getEndLine() == 2 && FoldingRangeKind.Imports.equals(r.getKind()));
    }

    @Test
    void singleLineClass_isNotFoldable() {
        String text = "class A { int x; }";
        List<FoldingRange> ranges = FoldingRanges.of(text);
        assertThat(ranges).noneMatch(r -> FoldingRangeKind.Region.equals(r.getKind()));
    }

    @Test
    void singleImport_isNotFoldable() {
        String text = """
                import java.util.List;
                class A { }
                """;
        List<FoldingRange> ranges = FoldingRanges.of(text);
        assertThat(ranges).noneMatch(r -> FoldingRangeKind.Imports.equals(r.getKind()));
    }
}
