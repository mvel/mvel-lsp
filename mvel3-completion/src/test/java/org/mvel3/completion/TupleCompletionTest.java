package org.mvel3.completion;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mvel3.completion.CompletionFixture.PERSON_MEMBERS;
import static org.mvel3.completion.CompletionFixture.inClinic;
import static org.mvel3.completion.CompletionFixture.labelsAt;

/**
 * Members of MVEL tuples.
 * <ul>
 * <li>{@code (a, b)} creates a tuple</li>
 * <li>{@code (int, String) t} declares a variable of a tuple type</li>
 * <li>{@code var (a, b) = t} destructures a tuple into variables</li>
 * </ul>
 * A tuple of two is a {@code Tuple2} with the elements {@code a} and {@code b}.
 */
class TupleCompletionTest {

    @Test
    void tupleLiteral_offersTupleMembers() {
        assertThat(labelsAt(inClinic("(patient.name, patient.age).<caret>")))
                .contains("a", "b", "getA", "getB", "size", "map");
    }

    @Test
    void tupleOfThree_offersTheThirdElement() {
        assertThat(labelsAt(inClinic("(patient.name, patient.age, patient.address).<caret>")))
                .contains("a", "b", "c", "getC");
    }

    @Test
    void tupleOfTwo_hasNoThirdElement() {
        assertThat(labelsAt(inClinic("(patient.name, patient.age).<caret>"))).doesNotContain("c", "getC");
    }

    @Test
    void variableAssignedFromTuple_offersTupleMembers() {
        String statements = """
                var vitals = (patient.name, 37.2, 120);
                vitals.<caret>
                """;

        assertThat(labelsAt(inClinic(statements))).contains("a", "b", "c", "size");
    }

    @Test
    void variableOfTupleType_offersTupleMembers() {
        String statements = """
                (String, int) nameAndAge = (patient.name, patient.age);
                nameAndAge.<caret>
                """;

        assertThat(labelsAt(inClinic(statements))).contains("a", "b", "getA", "getB");
    }

    @Test
    void elementOfTuple_offersMembersOfTheElement() {
        assertThat(labelsAt(inClinic("(patient, patient.age).a.<caret>"))).contains(PERSON_MEMBERS);
    }

    @Test
    void destructuredVariable_hasTheTypeOfItsElement() {
        String statements = """
                var (who, age) = (patient, patient.age);
                who.<caret>
                """;

        assertThat(labelsAt(inClinic(statements))).contains(PERSON_MEMBERS);
    }

    @Test
    void destructuredVariable_secondElement() {
        String statements = """
                var (who, label) = (patient, "urgent");
                label.<caret>
                """;

        assertThat(labelsAt(inClinic(statements))).contains("toUpperCase", "length");
    }
}
