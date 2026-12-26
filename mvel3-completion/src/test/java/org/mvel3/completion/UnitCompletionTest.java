package org.mvel3.completion;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mvel3.completion.CompletionFixture.inClinic;
import static org.mvel3.completion.CompletionFixture.itemsAt;
import static org.mvel3.completion.CompletionFixture.labelsAt;

/**
 * Numbers with a unit, {@code 10km}, and hash tags, {@code 100#EUR}. MVEL calls the function with
 * the name of the unit; the document imports it, or the application supplies it.
 */
class UnitCompletionTest {

    private static final String TIME = "import static org.mvel3.units.temporal.TemporalUnits.*;\n";

    @ParameterizedTest
    @ValueSource(strings = {"var d = 10km; d.<caret>", "var d = 2.5mg; d.<caret>", "var d = 100#EUR; d.<caret>", "(10km).<caret>"})
    void aUnitThatTheApplicationSupplies_makesAQuantity(String statements) {
        assertThat(labelsAt(inClinic(statements))).contains("siValue", "dims");
        assertThat(labelsAt(statements)).contains("siValue", "dims");
    }

    @Test
    void aUnitThatIsImported_hasTheTypeOfItsFunction() {
        assertThat(itemsAt(TIME + inClinic("var wait = 10min; w<caret>"))).anySatisfy(item -> {
            assertThat(item.getLabel()).isEqualTo("wait");
            assertThat(item.getDetail()).isEqualTo("Quantity<Time>");
        });
        assertThat(itemsAt(TIME + inClinic("var wait = 5#sec; w<caret>"))).anySatisfy(item -> {
            assertThat(item.getLabel()).isEqualTo("wait");
            assertThat(item.getDetail()).isEqualTo("Quantity<Time>");
        });
    }

    @Test
    void aFunctionOfTheDocument_canReturnAnything() {
        assertThat(labelsAt("import org.mvel3.domain.Address;\nclass A { static Address km(String v) { return null; } void a() { (10km).<caret> } }"))
                .contains("city").doesNotContain("siValue");
    }

    @Test
    void aTagOnSomethingElse_isNoQuantity() {
        assertThat(labelsAt(inClinic("var x = patient#fuzzy; x.<caret>"))).doesNotContain("siValue");
    }

    @Test
    void unitsThatAreImported_areNoErrors() {
        String text = TIME + "class A { void a() { var wait = 10min; var more = 5#sec; wait.siValue(); } }";
        assertThat(TypeErrors.of(text, new ProjectClasses(List.of(), List.of()))).isEmpty();
    }
}
