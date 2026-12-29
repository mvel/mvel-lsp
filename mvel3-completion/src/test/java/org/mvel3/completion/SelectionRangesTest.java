package org.mvel3.completion;

import org.eclipse.lsp4j.Position;
import org.eclipse.lsp4j.SelectionRange;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SelectionRangesTest {

    @Test
    void expandsFromExpressionToStatementToMethodToClass() {
        String text = """
                class Clinic {
                    void treat() {
                        int x = 42;
                    }
                }
                """;
        // cursor on "42" (line 2, column 16)
        List<SelectionRange> ranges = SelectionRanges.at(text, List.of(new Position(2, 16)));
        assertThat(ranges).hasSize(1);

        SelectionRange innermost = ranges.get(0);
        assertThat(innermost.getRange()).isNotNull();

        // walk the chain — it should have multiple levels
        int depth = 0;
        for (SelectionRange r = innermost; r != null; r = r.getParent()) {
            depth++;
        }
        assertThat(depth).isGreaterThanOrEqualTo(3);
    }

    @Test
    void scriptDocument_hasSelectionRanges() {
        String text = """
                var name = "Ann";
                var age = 30;
                """;
        List<SelectionRange> ranges = SelectionRanges.at(text, List.of(new Position(0, 12)));
        assertThat(ranges).hasSize(1);
        assertThat(ranges.get(0).getRange()).isNotNull();
    }

    @Test
    void multiplePositions_eachGetsARange() {
        String text = """
                class A {
                    int x = 1;
                    int y = 2;
                }
                """;
        List<SelectionRange> ranges = SelectionRanges.at(text, List.of(new Position(1, 8), new Position(2, 8)));
        assertThat(ranges).hasSize(2);
        assertThat(ranges.get(0).getRange()).isNotNull();
        assertThat(ranges.get(1).getRange()).isNotNull();
    }

    @Test
    void emptyDocument_returnsEmptyRanges() {
        List<SelectionRange> ranges = SelectionRanges.at("", List.of(new Position(0, 0)));
        assertThat(ranges).hasSize(1);
    }
}
