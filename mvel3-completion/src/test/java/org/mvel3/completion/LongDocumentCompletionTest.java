package org.mvel3.completion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.mvel3.completion.CompletionFixture.PERSON_MEMBERS;
import static org.mvel3.completion.CompletionFixture.inClinic;
import static org.mvel3.completion.CompletionFixture.inUnfinishedClinic;
import static org.mvel3.completion.CompletionFixture.labelsAt;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * What is offered at a place does not depend on the complete statements before it, and
 * finding it does not take longer than a user waits.
 * <p>
 * The grammar walk that finds the words costs the square of the tokens it walks, so it
 * leaves out the statements that are complete before the caret. These tests hold that
 * shortcut to what a walk of the whole document gives.
 */
class LongDocumentCompletionTest {

    /** Statements that use the new syntax, so that leaving them out is tried on it. */
    private static String statements(int count) {
        StringBuilder statements = new StringBuilder();
        for (int i = 0; i < count; i++) {
            statements.append("var city").append(i).append(" = patient?.address?.city ?: \"unknown\";\n");
            statements.append("if (city").append(i).append(" in [\"Tokyo\", \"Osaka\"]) { waiting.add(patient); }\n");
            statements.append("modify (patient) { age = ").append(i).append("; }\n");
        }
        return statements.toString();
    }

    private static List<String> withoutVariablesOfTheStatements(List<String> labels) {
        return labels.stream().filter(label -> !label.matches("city\\d+")).toList();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "<caret>",
            "var next = <caret>",
            "var next = patient.age <caret>",
            "var doses = 10..100 <caret>",
            "if (patient.age > 3) { <caret> }",
            "modify (patient) { <caret> }",
            "waiting.forEach(each -> { <caret> });",
            "patient{<caret>};",
            "waiting#<caret>",
    })
    void sameWordsAfterManyStatements_asAfterNone(String statement) {
        List<String> alone = labelsAt(inClinic(statement));
        List<String> afterMany = withoutVariablesOfTheStatements(labelsAt(inClinic(statements(40) + statement)));
        assertThat(afterMany).containsExactlyInAnyOrderElementsOf(alone);
    }

    @ParameterizedTest
    @ValueSource(strings = {"<caret>", "var next = <caret>", "var doses = 10..100 <caret>", "modify (patient) { <caret> }"})
    void sameWordsInAScript_afterManyStatements_asAfterNone(String statement) {
        String declaration = "var patient = new org.mvel3.domain.Person(\"Ann\", 41);\nvar waiting = [patient];\n";
        List<String> alone = labelsAt(declaration + statement);
        List<String> afterMany = withoutVariablesOfTheStatements(labelsAt(declaration + statements(40) + statement));
        assertThat(afterMany).containsExactlyInAnyOrderElementsOf(alone);
    }

    @Test
    void statementBeforeTheCaret_canStillGoOn() {
        // the last complete statement is not left out: an 'if' can get its 'else'
        String ifStatement = "if (patient.age > 3) { waiting.add(patient); }\n";
        assertThat(labelsAt(inClinic(statements(40) + ifStatement + "<caret>"))).contains("else", "var", "modify");
        assertThat(labelsAt(inClinic(statements(40) + "try { waiting.clear(); }\n<caret>"))).contains("catch", "finally");
    }

    @Test
    void statementBeforeTheOneBefore_cannotGoOn() {
        String ifStatement = "if (patient.age > 3) { waiting.add(patient); }\n";
        assertThat(labelsAt(inClinic(ifStatement + "var done = true;\n<caret>"))).doesNotContain("else");
    }

    @Test
    void memberOfAClass_afterManyMethods() {
        StringBuilder unit = new StringBuilder("import org.mvel3.domain.Person;\nclass Clinic {\n");
        for (int i = 0; i < 40; i++) {
            unit.append("    void treat").append(i).append("(Person patient) { var age = patient?.age ?: 0; }\n");
        }
        List<String> afterMany = labelsAt(unit + "    <caret>\n}\n");
        List<String> alone = labelsAt("import org.mvel3.domain.Person;\nclass Clinic {\n    <caret>\n}\n");
        assertThat(afterMany).containsExactlyInAnyOrderElementsOf(alone);
        assertThat(afterMany).contains("void", "public", "static", "Person");
    }

    @Test
    void brokenCodeBeforeTheCaret_isWalkedAsItIs() {
        // nothing is left out when what would be left out does not parse
        String statements = "var broken = = ;\n" + statements(5);
        assertThat(withoutVariablesOfTheStatements(labelsAt(inClinic(statements + "<caret>"))))
                .containsExactlyInAnyOrderElementsOf(labelsAt(inClinic("var broken = = ;\n<caret>")));
    }

    @Test
    void wordsInALongMethod_areFoundInTime() {
        String unit = inClinic(statements(400) + "<caret>");
        List<String> labels = assertTimeoutPreemptively(Duration.ofSeconds(10), () -> labelsAt(unit));
        assertThat(labels).contains("modify", "with", "var", "return");
    }

    @Test
    void wordsInALongScript_areFoundInTime() {
        String script = "var patient = new org.mvel3.domain.Person(\"Ann\", 41);\nvar waiting = [patient];\n"
                + statements(400) + "<caret>";
        List<String> labels = assertTimeoutPreemptively(Duration.ofSeconds(10), () -> labelsAt(script));
        assertThat(labels).contains("modify", "with", "var", "return");
    }

    @Test
    void membersInALongMethod_areFoundInTime() {
        String unit = inUnfinishedClinic(statements(400) + "patient.<caret>");
        List<String> labels = assertTimeoutPreemptively(Duration.ofSeconds(10), () -> labelsAt(unit));
        assertThat(labels).contains(PERSON_MEMBERS);
    }
}
