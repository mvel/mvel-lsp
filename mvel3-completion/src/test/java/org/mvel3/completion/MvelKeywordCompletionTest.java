package org.mvel3.completion;

import java.util.List;

import org.eclipse.lsp4j.CompletionItem;
import org.eclipse.lsp4j.CompletionItemKind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mvel3.completion.CompletionFixture.inClinic;
import static org.mvel3.completion.CompletionFixture.itemsAt;
import static org.mvel3.completion.CompletionFixture.labelsAt;
import static org.mvel3.completion.CompletionFixture.labelsOfKind;

/**
 * Keywords of MVEL3: which words are offered where.
 * <p>
 * MVEL adds statements ({@code modify}, {@code with}), a range step ({@code step}) and named
 * infix operators ({@code in}, {@code contains}, {@code matches}, {@code soundslike},
 * {@code strsim}) to Java. Most of these words are still valid names, so each is offered
 * only where it acts as a keyword.
 */
class MvelKeywordCompletionTest {

    @Test
    void statementStart_offersMvelStatements() {
        List<String> labels = labelsAt(inClinic("<caret>"));

        assertThat(labels).contains("modify", "with", "match");
        assertThat(labels).contains("var", "if", "for", "return");
    }

    @Test
    void statementStart_omitsWordsThatAreOnlyNamesThere() {
        List<String> labels = labelsAt(inClinic("<caret>"));

        // Java's contextual keywords and MVEL's operator words can start a statement only as a name
        assertThat(labels).doesNotContain("module", "requires", "transitive", "permits");
        assertThat(labels).doesNotContain("in", "contains", "matches", "soundslike", "strsim", "step", "foreach");
    }

    @Test
    void afterRange_offersStep() {
        assertThat(labelsAt(inClinic("var doses = 10..100 <caret>"))).contains("step");
    }

    @Test
    void afterHalfOpenRange_offersStep() {
        assertThat(labelsAt(inClinic("var beds = 0..<12 <caret>"))).contains("step");
    }

    @Test
    void afterPlainValue_doesNotOfferStep() {
        assertThat(labelsAt(inClinic("var age = patient.age <caret>"))).doesNotContain("step");
    }

    @Test
    void afterValue_offersNamedInfixOperators() {
        List<CompletionItem> items = itemsAt(inClinic("var known = patient.name <caret>"));

        assertThat(labelsOfKind(items, CompletionItemKind.Operator))
                .contains("in", "contains", "matches", "soundslike", "strsim", "instanceof");
    }

    @Test
    void afterValue_omitsStatementKeywords() {
        assertThat(labelsAt(inClinic("var known = patient.name <caret>"))).doesNotContain("modify", "with", "return");
    }

    @Test
    void expressionStart_offersLiteralWordsAndNew() {
        List<String> labels = labelsAt(inClinic("var admitted = <caret>"));

        assertThat(labels).contains("true", "false", "null", "new");
    }

    @Test
    void expressionStart_omitsInfixOperators() {
        assertThat(labelsAt(inClinic("var admitted = <caret>"))).doesNotContain("in", "contains", "matches", "step");
    }

    @Test
    void topOfCompilationUnit_offersDeclarations() {
        assertThat(labelsAt("<caret>")).contains("package", "import", "class", "interface", "record", "enum");
    }

    /**
     * Operators and punctuation are never offered: they are typed faster than they are picked.
     * Each position is one where a new MVEL operator ({@code ?.}, {@code !.}, {@code ?:},
     * {@code **}, {@code ±}, {@code ..}, {@code ..<}, {@code ./}, {@code #}) is a valid next token.
     */
    @ParameterizedTest
    @ValueSource(strings = {
            "<caret>",
            "var dose = <caret>",
            "var dose = patient.age <caret>",
            "var doses = 10..100 <caret>",
            "var city = patient?.address <caret>",
            "var total = 2 ** 3 <caret>",
            "modify (patient) { <caret> }",
    })
    void onlyWordsAreOffered(String statements) {
        List<String> labels = CompletionFixture.labels(CompletionFixture.itemsAt(inClinic(statements)).stream()
                .filter(item -> item.getKind() != CompletionItemKind.Snippet).toList());

        assertThat(labels).isNotEmpty();
        assertThat(labels).allMatch(label -> label.matches("[A-Za-z_$][A-Za-z0-9_$]*(-[a-z]+)*"),
                "is a word, not an operator or punctuation");
    }

    @Test
    void keywordsAreOfferedOnce() {
        assertThat(labelsAt(inClinic("<caret>"))).doesNotHaveDuplicates();
    }
}
