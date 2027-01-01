package org.mvel3.completion;

import java.util.List;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mvel3.completion.CompletionFixture.PERSON_MEMBERS;
import static org.mvel3.completion.CompletionFixture.inClinic;
import static org.mvel3.completion.CompletionFixture.labelsAt;

class MatchEdgeCaseTest {

    @Test
    void methodCalledMatch_doesNotTriggerMatchPattern() {
        List<String> labels = labelsAt(inClinic(
                "var x = patient.match(\"Ann\");\n        patient.<caret>"));
        assertThat(labels).contains(PERSON_MEMBERS);
    }

    @Test
    void matchInsideIf_membersWorkAfter() {
        List<String> labels = labelsAt(inClinic(
                "if (true) { var r = match(patient) { { name: \"Ann\" } }; }\n"
                        + "        patient.<caret>"));
        assertThat(labels).contains(PERSON_MEMBERS);
    }
}
