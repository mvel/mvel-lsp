package org.mvel3.completion;

import java.util.List;

import org.eclipse.lsp4j.CompletionItem;
import org.eclipse.lsp4j.CompletionItemKind;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mvel3.completion.CompletionFixture.inClinic;
import static org.mvel3.completion.CompletionFixture.inUnfinishedClinic;
import static org.mvel3.completion.CompletionFixture.itemsAt;
import static org.mvel3.completion.CompletionFixture.labelsAt;
import static org.mvel3.completion.CompletionFixture.labelsOfKind;

/**
 * Completion in the blocks that work on one object.
 * <ul>
 * <li>{@code modify (patient) { name = "Ann"; }} and {@code with (patient) { ... }} set
 * properties of their target</li>
 * <li>{@code patient{name = "Ann", age = 41}} is the compact form, an expression</li>
 * </ul>
 * In these blocks a bare name is a property of the target, so the properties are offered.
 */
class WithAndModifyCompletionTest {

    @Test
    void insideModify_offersPropertiesOfTheTarget() {
        List<CompletionItem> items = itemsAt(inClinic("modify (patient) { <caret> }"));

        assertThat(labelsOfKind(items, CompletionItemKind.Property)).contains("name", "age", "address");
    }

    @Test
    void insideWith_offersPropertiesOfTheTarget() {
        List<CompletionItem> items = itemsAt(inClinic("with (patient) { <caret> }"));

        assertThat(labelsOfKind(items, CompletionItemKind.Property)).contains("name", "age", "address");
    }

    @Test
    void insideWith_targetIsAnExpression() {
        assertThat(labelsAt(inClinic("with (patient.address) { <caret> }"))).contains("city");
        assertThat(labelsAt(inClinic("with (new Address()) { <caret> }"))).contains("city");
    }

    @Test
    void insideModify_afterAnAssignment() {
        assertThat(labelsAt(inClinic("modify (patient) { name = \"Ann\"; <caret> }"))).contains("age", "address");
    }

    @Test
    void insideModify_whileTypingAName() {
        assertThat(labelsAt(inClinic("modify (patient) { na<caret> }"))).contains("name");
    }

    @Test
    void insideModify_atEndOfAnUnfinishedDocument() {
        assertThat(labelsAt(inUnfinishedClinic("modify (patient) { <caret>"))).contains("name", "age", "address");
    }

    @Test
    void insideModify_statementsAreStillOffered() {
        assertThat(labelsAt(inClinic("modify (patient) { <caret> }"))).contains("if", "return");
    }

    @Test
    void insideCompactWith_offersPropertiesOfTheTarget() {
        assertThat(labelsAt(inClinic("patient{<caret>};"))).contains("name", "age", "address");
    }

    @Test
    void insideCompactWith_afterAnAssignment() {
        assertThat(labelsAt(inClinic("patient{name = \"Ann\", <caret>};"))).contains("age", "address");
    }

    @Test
    void insideCompactWith_offersNoStatements() {
        assertThat(labelsAt(inClinic("patient{<caret>};"))).doesNotContain("if", "return", "modify");
    }

    @Test
    void outsideTheBlock_propertiesAreNotOffered() {
        assertThat(labelsAt(inClinic("modify (patient) { name = \"Ann\"; }\n<caret>"))).doesNotContain("name", "age");
    }

    @Test
    void valueSideOfAnAssignment_doesNotOfferPropertiesAsTargets() {
        // after '=' a value is expected; the target's properties are not what is assigned from
        assertThat(labelsAt(inClinic("modify (patient) { name = <caret> }"))).contains("new", "null");
    }

    @Test
    void memberAccessInsideTheBlock_offersMembersOfThatValue() {
        assertThat(labelsAt(inClinic("modify (patient) { name = hospital.<caret> }"))).contains("wards", "getWards");
    }
}
