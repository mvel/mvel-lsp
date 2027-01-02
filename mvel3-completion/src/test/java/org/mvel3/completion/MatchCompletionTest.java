package org.mvel3.completion;

import java.util.List;

import org.eclipse.lsp4j.CompletionItem;
import org.eclipse.lsp4j.CompletionItemKind;
import org.eclipse.lsp4j.InsertTextFormat;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mvel3.completion.CompletionFixture.PERSON_MEMBERS;
import static org.mvel3.completion.CompletionFixture.inClinic;
import static org.mvel3.completion.CompletionFixture.inUnfinishedClinic;
import static org.mvel3.completion.CompletionFixture.itemsAt;
import static org.mvel3.completion.CompletionFixture.labelsAt;
import static org.mvel3.completion.CompletionFixture.labelsOfKind;

/**
 * Code completion inside MVEL's structural pattern matching: {@code match(event) { ... }}.
 * <p>
 * A match expression has a target, a structural pattern with field predicates, and an
 * optional {@code where} clause. Completion offers the match keyword and snippet where a
 * statement can start, predicate functions ({@code prefix(}, {@code matches(}) where a
 * field value can stand, and {@code where} after the pattern body.
 */
class MatchCompletionTest {

    // ---- match snippet -----------------------------------------------------------------------

    @Test
    void statementStart_offersMatchSnippet() {
        List<CompletionItem> snippets = itemsAt(inClinic("<caret>")).stream()
                .filter(item -> item.getInsertTextFormat() == InsertTextFormat.Snippet)
                .filter(item -> item.getFilterText() != null && item.getFilterText().equals("match"))
                .toList();

        assertThat(snippets).hasSize(1);
        CompletionItem snippet = snippets.get(0);
        assertThat(snippet.getLabel()).isEqualTo("match (target) { }");
        assertThat(snippet.getInsertText()).isEqualTo("match (${1:target}) {\n\t{${2:field}: ${3:value}}$0\n}");
        assertThat(snippet.getKind()).isEqualTo(CompletionItemKind.Snippet);
    }

    @Test
    void statementStart_offersMatchKeyword() {
        List<String> labels = labelsAt(inClinic("<caret>"));

        assertThat(labels).contains("match");
    }

    @Test
    void afterValue_doesNotOfferMatch() {
        List<String> labels = labelsAt(inClinic("var x = patient.age <caret>"));

        assertThat(labels).doesNotContain("match");
    }

    // ---- field name completion from match target type ----------------------------------------

    @Test
    void atFieldName_offersTargetTypeProperties() {
        List<String> labels = labelsAt(inClinic(
                "match(patient) { { <caret> } }"));

        assertThat(labels).contains("name", "age", "address");
    }

    @Test
    void atFieldName_afterComma_offersTargetTypeProperties() {
        List<String> labels = labelsAt(inClinic(
                "match(patient) { { name: \"Ann\", <caret> } }"));

        assertThat(labels).contains("name", "age", "address");
    }

    @Test
    void atFieldName_withExpression_offersResolvedTypeProperties() {
        List<String> labels = labelsAt(inClinic(
                "match(patient.address) { { <caret> } }"));

        assertThat(labels).contains("city");
    }

    @Test
    void atFieldName_doesNotOfferPrefixOrMatches() {
        List<String> labels = labelsAt(inClinic(
                "match(patient) { { <caret> } }"));

        assertThat(labels).doesNotContain("prefix", "matches");
    }

    // ---- predicate completions inside field values -------------------------------------------

    @Test
    void insideFieldPredicate_offersPrefixAndMatches() {
        List<String> labels = labelsAt(inClinic(
                "match(patient) { { name: <caret> } }"));

        assertThat(labels).contains("prefix", "matches");
    }

    @Test
    void insideFieldPredicate_afterComma_offersPrefixAndMatches() {
        List<String> labels = labelsAt(inClinic(
                "match(patient) { { name: \"Ann\", age: <caret> } }"));

        assertThat(labels).contains("prefix", "matches");
    }

    // ---- where keyword after pattern body ----------------------------------------------------

    @Test
    void afterPatternBody_offersWhere() {
        List<String> labels = labelsAt(inClinic(
                "match(patient) { { name: \"Ann\" } <caret> }"));

        assertThat(labels).contains("where");
    }

    @Test
    void outsideMatch_doesNotOfferWhere() {
        List<String> labels = labelsAt(inClinic("var x = patient.age <caret>"));

        assertThat(labels).doesNotContain("where");
    }

    // ---- resilience: completion works after a match expression --------------------------------

    @Test
    void membersAreOfferedAfterMatchExpression() {
        List<String> labels = labelsAt(inClinic(
                "var result = match(patient) { { name: \"Ann\" } };\n"
                        + "        patient.<caret>"));

        assertThat(labels).contains(PERSON_MEMBERS);
    }

    @Test
    void membersAreOfferedAfterMatchExpression_withWhere() {
        List<String> labels = labelsAt(inClinic(
                "var result = match(patient) { { name: \"Ann\" } where patient.age > 18 };\n"
                        + "        patient.<caret>"));

        assertThat(labels).contains(PERSON_MEMBERS);
    }

    @Test
    void membersAreOfferedAfterMatchExpression_whenDocumentEndsAtCaret() {
        List<String> labels = labelsAt(inUnfinishedClinic(
                "var result = match(patient) { { name: \"Ann\" } };\n"
                        + "        patient.<caret>"));

        assertThat(labels).contains(PERSON_MEMBERS);
    }

    @Test
    void keywordsAreOfferedAfterMatchExpression() {
        List<String> labels = labelsAt(inClinic(
                "var result = match(patient) { { name: \"Ann\" } };\n"
                        + "        <caret>"));

        assertThat(labels).contains("modify", "with", "var", "return");
    }
}
