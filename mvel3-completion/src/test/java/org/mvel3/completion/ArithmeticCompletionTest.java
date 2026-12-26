package org.mvel3.completion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mvel3.completion.CompletionFixture.inClinic;
import static org.mvel3.completion.CompletionFixture.labelsAt;

import org.junit.jupiter.api.Test;

/**
 * Completion on the results of MVEL's arithmetic: the uncertainty operator {@code ±} and the
 * literals for {@code BigDecimal} ({@code 19.99B}) and {@code BigInteger} ({@code 12I}).
 */
class ArithmeticCompletionTest {

    @Test
    void uncertainty_offersUncertainQuantityMembers() {
        assertThat(labelsAt(inClinic("(120 ± 5).<caret>"))).contains("add", "subtract", "unit");
    }

    @Test
    void variableAssignedFromUncertainty_offersUncertainQuantityMembers() {
        String statements = """
                var reading = 120 ± 5;
                reading.<caret>
                """;
        assertThat(labelsAt(inClinic(statements))).contains("add", "subtract", "unit");
    }

    @Test
    void bigDecimalLiteral_offersBigDecimalMembers() {
        String statements = """
                var price = 19.99B;
                price.<caret>
                """;
        assertThat(labelsAt(inClinic(statements))).contains("setScale", "multiply", "precision");
    }

    @Test
    void bigIntegerLiteral_offersBigIntegerMembers() {
        String statements = """
                var count = 12I;
                count.<caret>
                """;
        assertThat(labelsAt(inClinic(statements))).contains("bitLength", "multiply", "gcd");
    }

    @Test
    void afterPower_offersOperatorsNotMembers() {
        assertThat(labelsAt(inClinic("var area = 3 ** 2 <caret>"))).contains("instanceof", "in").doesNotContain("return");
    }
}
