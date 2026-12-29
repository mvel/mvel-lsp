package org.mvel3.completion;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mvel3.completion.CompletionFixture.inClinic;
import static org.mvel3.completion.CompletionFixture.labelsAt;

/**
 * Imperfect/fuzzy operators: {@code ~==}, {@code ~!=}, {@code ~contains}, etc.
 * These compare with degrees of belief rather than crisp boolean results.
 */
class ImperfectOperatorCompletionTest {

    private static final ProjectClasses EMPTY_PROJECT = new ProjectClasses(List.of(), List.of());

    // ---- type errors must not be raised for valid imperfect expressions --------------------------------

    @Test
    void imperfectEquals_isNotATypeError() {
        String text = inClinic("var b = patient.name ~== \"Ann\";");
        assertThat(TypeErrors.of(text, EMPTY_PROJECT)).isEmpty();
    }

    @Test
    void imperfectNotEquals_isNotATypeError() {
        String text = inClinic("var b = patient.name ~!= \"Ann\";");
        assertThat(TypeErrors.of(text, EMPTY_PROJECT)).isEmpty();
    }

    @Test
    void imperfectLessThan_isNotATypeError() {
        String text = inClinic("var b = patient.age ~< 30;");
        assertThat(TypeErrors.of(text, EMPTY_PROJECT)).isEmpty();
    }

    @Test
    void imperfectContains_isNotATypeError() {
        String text = inClinic("var b = waiting ~contains patient;");
        assertThat(TypeErrors.of(text, EMPTY_PROJECT)).isEmpty();
    }

    @Test
    void imperfectMatches_isNotATypeError() {
        String text = inClinic("var b = patient.name ~matches \"A.*\";");
        assertThat(TypeErrors.of(text, EMPTY_PROJECT)).isEmpty();
    }

    // ---- infix operator result used in boolean context (type resolves) --------------------------------

    @Test
    void crispContainsResult_usedInCondition_isNotATypeError() {
        String text = inClinic("var found = waiting contains patient; if (found) { patient.getName(); }");
        assertThat(TypeErrors.of(text, EMPTY_PROJECT)).isEmpty();
    }

    @Test
    void imperfectContainsResult_usedInCondition_isNotATypeError() {
        String text = inClinic("var found = waiting ~contains patient; if (found) { patient.getName(); }");
        assertThat(TypeErrors.of(text, EMPTY_PROJECT)).isEmpty();
    }
}
