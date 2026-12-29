package org.mvel3.completion;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mvel3.completion.CompletionFixture.inClinic;
import static org.mvel3.completion.CompletionFixture.labelsAt;

/**
 * Completion around OOPath: {@code hospital./wards/patients[age > 18]} navigates an object
 * graph and gives the list of what it reaches.
 */
class OOPathCompletionTest {

    @Test
    void resultOfOOPath_offersListMembers() {
        assertThat(labelsAt(inClinic("(hospital./wards/patients).<caret>"))).contains("size", "stream", "isEmpty");
    }

    @Test
    void variableAssignedFromOOPath_offersListMembers() {
        String statements = """
                var patients = hospital./wards/patients[age > 18];
                patients.<caret>
                """;

        assertThat(labelsAt(inClinic(statements))).contains("size", "stream");
    }

    @Test
    void firstStep_offersPropertiesOfTheRoot() {
        assertThat(labelsAt(inClinic("var found = hospital./<caret>")))
                .contains("wards")
                .doesNotContain("getWards", "hashCode"); // a step names a property, it does not call a method
    }

    @Test
    void firstStep_offersPropertiesOfTheRoot_whileTypingAName() {
        assertThat(labelsAt(inClinic("var found = hospital./wa<caret>"))).contains("wards");
    }

    @Test
    void laterStep_offersPropertiesOfTheElementsReachedSoFar() {
        assertThat(labelsAt(inClinic("var found = hospital./wards/<caret>"))).contains("name", "patients");
    }

    @Test
    void thirdStep_offersPropertiesOfTheElementsReachedSoFar() {
        assertThat(labelsAt(inClinic("var found = hospital./wards/patients/<caret>"))).contains("name", "age", "address");
    }

    @Test
    void stepAfterAPredicate_offersPropertiesOfTheElementsReachedSoFar() {
        assertThat(labelsAt(inClinic("var found = hospital./wards[name == \"A\"]/<caret>"))).contains("name", "patients");
    }

    @Test
    void divisionIsNotAnOOPathStep() {
        assertThat(labelsAt(inClinic("var half = patient.age / <caret>"))).doesNotContain("wards", "patients");
    }
// ---- quantified steps: ./step+/ ./step?/ ./step{2,5}/ -------------------------------------------

    @Test
    void quantifiedStep_offersNextProperties() {
        assertThat(labelsAt(inClinic("var found = hospital./wards+/<caret>")))
                .contains("name", "patients");
    }

    @Test
    void optionalStep_offersNextProperties() {
        assertThat(labelsAt(inClinic("var found = hospital./wards?/<caret>")))
                .contains("name", "patients");
    }

    @Test
    void quantifiedStep_withPredicate_offersNextProperties() {
        assertThat(labelsAt(inClinic("var found = hospital./wards+[name == \"A\"]/<caret>")))
                .contains("name", "patients");
    }

// ---- selection steps: ./<Type>/ ----------------------------------------------------------------

    @Test
    void selectionStep_offersNextProperties() {
        assertThat(labelsAt(inClinic("var found = hospital./wards/<caret>")))
                .contains("name", "patients");
    }

}
