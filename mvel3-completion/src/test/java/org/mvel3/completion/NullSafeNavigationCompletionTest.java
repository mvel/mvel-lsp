package org.mvel3.completion;

import java.util.List;

import org.eclipse.lsp4j.CompletionItem;
import org.eclipse.lsp4j.CompletionItemKind;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mvel3.completion.CompletionFixture.ADDRESS_MEMBERS;
import static org.mvel3.completion.CompletionFixture.PERSON_MEMBERS;
import static org.mvel3.completion.CompletionFixture.inClinic;
import static org.mvel3.completion.CompletionFixture.inUnfinishedClinic;
import static org.mvel3.completion.CompletionFixture.itemsAt;
import static org.mvel3.completion.CompletionFixture.labelsAt;
import static org.mvel3.completion.CompletionFixture.labelsOfKind;

/**
 * Members after MVEL's null-handling operators.
 * <ul>
 * <li>{@code a?.b} is null-safe navigation: null if {@code a} is null</li>
 * <li>{@code a!.b} is a non-null assertion: fails if {@code a} is null</li>
 * <li>{@code a ?: b} is the elvis operator: {@code b} if {@code a} is null</li>
 * </ul>
 * After each of them the members of the value's type are offered, as after a plain dot.
 */
class NullSafeNavigationCompletionTest {

    @Test
    void afterNullSafeDot_offersMembers() {
        assertThat(labelsAt(inClinic("patient?.<caret>"))).contains(PERSON_MEMBERS);
    }

    @Test
    void afterNullSafeDot_marksMethodsAndProperties() {
        List<CompletionItem> items = itemsAt(inClinic("patient?.<caret>"));

        assertThat(labelsOfKind(items, CompletionItemKind.Method)).contains("getName", "setName");
        assertThat(labelsOfKind(items, CompletionItemKind.Property)).contains("name", "age", "address");
    }

    @Test
    void afterNullSafeChainOfProperties_offersMembersOfTheLastOne() {
        assertThat(labelsAt(inClinic("patient?.address?.<caret>"))).contains(ADDRESS_MEMBERS);
    }

    @Test
    void afterNullSafeMethodCall_offersMembersOfTheResult() {
        assertThat(labelsAt(inClinic("patient?.getAddress()?.<caret>"))).contains(ADDRESS_MEMBERS);
    }

    @Test
    void afterNonNullAssertion_offersMembers() {
        assertThat(labelsAt(inClinic("patient!.<caret>"))).contains(PERSON_MEMBERS);
    }

    @Test
    void afterNonNullAssertionChain_offersMembersOfTheLastOne() {
        assertThat(labelsAt(inClinic("patient!.address!.<caret>"))).contains(ADDRESS_MEMBERS);
    }

    @Test
    void afterMixedChain_offersMembersOfTheLastOne() {
        assertThat(labelsAt(inClinic("patient?.address!.<caret>"))).contains(ADDRESS_MEMBERS);
        assertThat(labelsAt(inClinic("patient!.address?.<caret>"))).contains(ADDRESS_MEMBERS);
        assertThat(labelsAt(inClinic("patient.address?.<caret>"))).contains(ADDRESS_MEMBERS);
    }

    @Test
    void whileTypingAName_offersMembers() {
        // the editor filters by the typed prefix; the server offers every member
        assertThat(labelsAt(inClinic("patient?.na<caret>"))).contains("name", "getName");
        assertThat(labelsAt(inClinic("patient!.addr<caret>"))).contains("address");
    }

    @Test
    void atEndOfAnUnfinishedDocument_offersMembers() {
        assertThat(labelsAt(inUnfinishedClinic("patient?.address?.<caret>"))).contains(ADDRESS_MEMBERS);
        assertThat(labelsAt(inUnfinishedClinic("patient!.<caret>"))).contains(PERSON_MEMBERS);
    }

    @Test
    void insideArguments_offersMembers() {
        assertThat(labelsAt(inClinic("waiting.add(patient?.<caret>);"))).contains(PERSON_MEMBERS);
        assertThat(labelsAt(inUnfinishedClinic("waiting.add(patient?.<caret>"))).contains(PERSON_MEMBERS);
    }

    @Test
    void afterElvisInParentheses_offersMembersOfTheValue() {
        String statements = """
                Address unknown = new Address();
                (patient?.address ?: unknown).<caret>
                """;

        assertThat(labelsAt(inClinic(statements))).contains(ADDRESS_MEMBERS);
    }

    @Test
    void variableAssignedFromElvis_hasTheTypeOfTheValue() {
        String statements = """
                var city = patient?.address?.city ?: "unknown";
                city.<caret>
                """;

        assertThat(labelsAt(inClinic(statements))).contains("toUpperCase", "length");
    }

    @Test
    void nullSafeOperatorsDoNotOfferKeywords() {
        assertThat(labelsAt(inClinic("patient?.<caret>"))).doesNotContain("modify", "if", "class", "new");
    }
}
