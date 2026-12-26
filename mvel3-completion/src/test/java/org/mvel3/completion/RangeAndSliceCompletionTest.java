package org.mvel3.completion;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mvel3.completion.CompletionFixture.PERSON_MEMBERS;
import static org.mvel3.completion.CompletionFixture.inClinic;
import static org.mvel3.completion.CompletionFixture.labelsAt;

/**
 * Members of MVEL ranges and slices.
 * <ul>
 * <li>{@code a..b} is a closed range and {@code a..<b} a half-open one</li>
 * <li>{@code a..b step s} is a progression that can be iterated</li>
 * <li>{@code list[a..b]} is a slice; {@code ^n} counts from the end and {@code $} is the end</li>
 * </ul>
 */
class RangeAndSliceCompletionTest {

    private static final String[] RANGE_MEMBERS = {"begin", "end", "contains", "intersects", "isInclusive", "inclusive"};

    @Test
    void closedRange_offersRangeMembers() {
        assertThat(labelsAt(inClinic("(18..65).<caret>"))).contains(RANGE_MEMBERS);
    }

    @Test
    void halfOpenRange_offersRangeMembers() {
        assertThat(labelsAt(inClinic("(0..<12).<caret>"))).contains(RANGE_MEMBERS);
    }

    @Test
    void variableAssignedFromRange_offersRangeMembers() {
        String statements = """
                var adults = 18..65;
                adults.<caret>
                """;

        assertThat(labelsAt(inClinic(statements))).contains(RANGE_MEMBERS);
    }

    @Test
    void rangeWithStep_offersProgressionMembers() {
        assertThat(labelsAt(inClinic("(0..100 step 25).<caret>")))
                .contains("iterator", "forEach")
                .doesNotContain("intersects");
    }

    @Test
    void sliceOfList_offersListMembers() {
        assertThat(labelsAt(inClinic("waiting[0..2].<caret>"))).contains("size", "stream");
    }

    @Test
    void sliceOfString_offersStringMembers() {
        assertThat(labelsAt(inClinic("patient.name[0..2].<caret>"))).contains("toUpperCase", "length");
    }

    @Test
    void openEndedSlices_offerListMembers() {
        assertThat(labelsAt(inClinic("waiting[1..].<caret>"))).contains("size");
        assertThat(labelsAt(inClinic("waiting[..2].<caret>"))).contains("size");
        assertThat(labelsAt(inClinic("waiting[..<2].<caret>"))).contains("size");
        assertThat(labelsAt(inClinic("waiting[..].<caret>"))).contains("size");
        assertThat(labelsAt(inClinic("waiting[.. step 2].<caret>"))).contains("size");
    }

    @Test
    void elementFromTheEnd_offersMembersOfTheElement() {
        assertThat(labelsAt(inClinic("waiting[^1].<caret>"))).contains(PERSON_MEMBERS);
    }

    @Test
    void sliceUpToTheEnd_offersListMembers() {
        assertThat(labelsAt(inClinic("waiting[1..$].<caret>"))).contains("size");
    }
}
