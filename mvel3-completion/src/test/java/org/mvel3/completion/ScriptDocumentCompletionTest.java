package org.mvel3.completion;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.mvel3.domain.Person;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mvel3.completion.CompletionFixture.PERSON_MEMBERS;
import static org.mvel3.completion.CompletionFixture.labelsAt;

/**
 * Completion in a script: a document that is statements or one expression, with no class
 * around them. This is what {@code MVEL.map(...).block(...)} and {@code .expression(...)}
 * compile.
 */
class ScriptDocumentCompletionTest {

    @Test
    void emptyDocument_offersStatementsAndDeclarations() {
        List<String> labels = labelsAt("<caret>");

        assertThat(labels).contains("var", "if", "modify", "with", "return"); // a script
        assertThat(labels).contains("package", "import", "class"); // or a compilation unit
    }

    @Test
    void afterAStatement_offersStatements() {
        String script = """
                var doses = [5, 10, 20];
                <caret>
                """;

        assertThat(labelsAt(script)).contains("var", "if", "for", "modify", "with", "return");
    }

    @Test
    void afterAStatement_doesNotOfferDeclarationsOfACompilationUnit() {
        String script = """
                var doses = [5, 10, 20];
                <caret>
                """;

        assertThat(labelsAt(script)).doesNotContain("package", "import");
    }

    @Test
    void variableOfTheScript_offersMembers() {
        String script = """
                var doses = [5, 10, 20];
                doses.<caret>
                """;

        assertThat(labelsAt(script)).contains("size", "stream");
    }

    @Test
    void variableOfTheScript_offersMembers_whenMoreStatementsFollow() {
        String script = """
                var doses = [5, 10, 20];
                doses.<caret>
                var total = 0;
                """;

        assertThat(labelsAt(script)).contains("size", "stream");
    }

    @Test
    void singleExpression_offersMembers() {
        assertThat(labelsAt("\"aspirin\".<caret>")).contains("toUpperCase", "length");
    }

    @Test
    void nullSafeChainInAScript_offersMembers() {
        String script = """
                var patient = new org.mvel3.domain.Person("Ann", 41);
                patient?.address?.<caret>
                """;

        assertThat(labelsAt(script)).contains("city", "getCity");
    }

    @Test
    void importedClass_isKnownInAScript() {
        Mvel3CompletionHelper helper = new Mvel3CompletionHelper();
        helper.addImportedClass(Person.class); // as MVEL.map(...).imports(...) declares it

        String script = """
                var patient = new Person("Ann", 41);
                patient.<caret>
                """;

        assertThat(labelsAt(helper, script)).contains(PERSON_MEMBERS);
    }

    @Test
    void rangeInAScript_offersStep() {
        assertThat(labelsAt("var doses = 10..100 <caret>")).contains("step");
    }

    @Test
    void tupleAndRangeInAScript_offerMembers() {
        String script = """
                var vitals = ("Ann", 37.2);
                var adults = 18..65;
                vitals.<caret>
                """;

        assertThat(labelsAt(script)).contains("a", "b", "size");
    }

    @Test
    void scriptInBraces_offersMembers() {
        String script = """
                {
                    var doses = [5, 10, 20];
                    doses.<caret>
                }
                """;

        assertThat(labelsAt(script)).contains("size", "stream");
    }

    @Test
    void variableThatIsNotDeclaredInTheScript_offersNothingAndDoesNotFail() {
        // context variables are declared through the MVEL builder, not in the script
        assertThatCode(() -> labelsAt("patient.<caret>")).doesNotThrowAnyException();
        assertThat(labelsAt("patient.<caret>")).isEmpty();
    }
}
