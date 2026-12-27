package org.mvel3.completion;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.ParameterizedTest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mvel3.completion.CompletionFixture.ADDRESS_MEMBERS;
import static org.mvel3.completion.CompletionFixture.PERSON_MEMBERS;
import static org.mvel3.completion.CompletionFixture.inClinic;
import static org.mvel3.completion.CompletionFixture.inUnfinishedClinic;
import static org.mvel3.completion.CompletionFixture.labelsAt;

/**
 * Completion in code that is not finished: the usual state of a document while it is typed.
 */
class IncompleteCodeCompletionTest {

    @Test
    void methodWithParameters_documentEndsAtTheCaret() {
        // https://github.com/mvel/mvel-lsp/issues/10
        assertThat(labelsAt(inUnfinishedClinic("patient.<caret>"))).contains(PERSON_MEMBERS);
    }

    @Test
    void staticMemberChain_documentEndsAtTheCaret() {
        assertThat(labelsAt(inUnfinishedClinic("System.out.<caret>"))).contains("println", "printf");
    }

    @Test
    void typeName_offersStaticMembers() {
        assertThat(labelsAt(inClinic("System.<caret>"))).contains("out", "currentTimeMillis");
        assertThat(labelsAt(inClinic("Math.<caret>"))).contains("PI", "max");
    }

    @Test
    void typeName_omitsInstanceMembers() {
        assertThat(labelsAt(inClinic("String.<caret>"))).contains("valueOf", "format").doesNotContain("toUpperCase", "length");
    }

    @Test
    void value_omitsStaticMembers() {
        assertThat(labelsAt(inClinic("patient.name.<caret>"))).contains("toUpperCase").doesNotContain("valueOf");
    }

    @Test
    void methodChain_offersMembersOfTheResult() {
        assertThat(labelsAt(inClinic("waiting.stream().<caret>"))).contains("filter", "map", "collect");
    }

    @Test
    void methodChainWithArguments_offersMembersOfTheResult() {
        assertThat(labelsAt(inClinic("waiting.subList(0, 2).<caret>"))).contains("size", "stream");
        assertThat(labelsAt(inClinic("waiting.get(0).getAddress().<caret>"))).contains(ADDRESS_MEMBERS);
    }

    @Test
    void lambdaParameter_hasTheTypeOfTheElements() {
        assertThat(labelsAt(inClinic("waiting.forEach(each -> each.<caret>);"))).contains(PERSON_MEMBERS);
        assertThat(labelsAt(inClinic("waiting.forEach(each -> each.getAddress().<caret>);"))).contains(ADDRESS_MEMBERS);
        assertThat(labelsAt(inClinic("waiting.stream().map(each -> each.<caret>);"))).contains(PERSON_MEMBERS);
    }

    @Test
    void codeAfterTheCaret_isKept() {
        String statements = """
                patient.<caret>
                var later = 1;
                waiting.clear();
                """;

        assertThat(labelsAt(inClinic(statements))).contains(PERSON_MEMBERS);
    }

    @Test
    void fieldDeclaredAfterTheMethod_isKnown() {
        String unit = """
                import org.mvel3.domain.Person;

                class Clinic {
                    void treat() {
                        director.<caret>
                    }

                    Person director;
                }
                """;

        assertThat(labelsAt(unit)).contains(PERSON_MEMBERS);
    }

    @Test
    void brokenCodeAfterTheCaret_isIgnored() {
        String statements = """
                patient.<caret>
                var later = ;
                waiting.(
                """;

        assertThat(labelsAt(inClinic(statements))).contains(PERSON_MEMBERS);
    }

    @Test
    void insideUnclosedParentheses() {
        assertThat(labelsAt(inUnfinishedClinic("if (patient.<caret>"))).contains(PERSON_MEMBERS);
        assertThat(labelsAt(inUnfinishedClinic("waiting.add(new Person(patient.<caret>"))).contains(PERSON_MEMBERS);
    }

    @Test
    void insideAListLiteralThatIsNotClosed() {
        assertThat(labelsAt(inUnfinishedClinic("var names = [patient.<caret>"))).contains(PERSON_MEMBERS);
    }

    @Test
    void insideALambdaBodyThatIsNotClosed() {
        assertThat(labelsAt(inUnfinishedClinic("waiting.forEach(each -> { each.<caret>"))).contains(PERSON_MEMBERS);
    }

    @Test
    void unknownName_offersNothingAndDoesNotFail() {
        assertThatCode(() -> labelsAt(inClinic("nobody.<caret>"))).doesNotThrowAnyException();
        assertThat(labelsAt(inClinic("nobody.<caret>"))).isEmpty();
    }

    @Test
    void brokenCodeBeforeTheCaret_doesNotFail() {
        String statements = """
                var broken = = ;
                ((( ]
                patient.<caret>
                """;

        assertThatCode(() -> labelsAt(inClinic(statements))).doesNotThrowAnyException();
    }

    @Test
    void dotInsideAStringOrComment_isNotAMemberAccess() {
        assertThat(labelsAt(inClinic("var note = \"patient.<caret>\";"))).doesNotContain("getName");
        assertThat(labelsAt(inClinic("// patient.<caret>"))).doesNotContain("getName");
    }

    @Test
    void decimalPoint_isNotAMemberAccess() {
        assertThatCode(() -> labelsAt(inClinic("var ratio = 1.<caret>"))).doesNotThrowAnyException();
    }

    @Test
    void patternVariable_hasTheTypeOfThePattern() {
        assertThat(labelsAt(inClinic("Object visitor = waiting.get(0);\nif (visitor instanceof Person other) { other.<caret> }")))
                .contains(PERSON_MEMBERS);
    }

    @Test
    void forEachVariable_hasTheTypeOfTheElements() {
        assertThat(labelsAt(inClinic("for (var each : waiting) { each.<caret> }"))).contains(PERSON_MEMBERS);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "patient.;",
            "var x = ;",
            "waiting.add(;",
            "var age = 41",
            "if (patient.age > ) { waiting.clear(); }",
            "patient.; waiting.; hospital.;",
    })
    void anotherStatementIsBroken(String broken) {
        // the parameters of the method are only known if the document can be read as a whole
        assertThat(labelsAt(inClinic(broken + "\n        patient.<caret>"))).contains(PERSON_MEMBERS);
        assertThat(labelsAt(inClinic("patient.<caret>;\n        " + broken))).contains(PERSON_MEMBERS);
    }
}
