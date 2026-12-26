package org.mvel3.completion;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mvel3.completion.CompletionFixture.PERSON_MEMBERS;
import static org.mvel3.completion.CompletionFixture.inClinic;
import static org.mvel3.completion.CompletionFixture.labelsAt;

/**
 * Members of MVEL's collection literals and collection types.
 * <ul>
 * <li>{@code [a, b]} is a list, {@code [k: v]} a map and {@code [:]} an empty map</li>
 * <li>{@code {a, b}} is a lazy iterable</li>
 * <li>{@code [T]} is the array type {@code T[]}, and {@code var[]} infers an array</li>
 * <li>{@code {T}} is a lazy iterable of {@code T}; {@code {T+}} is one that is not empty</li>
 * </ul>
 */
class CollectionLiteralCompletionTest {

    private static final String[] LAZY_ITERABLE_MEMBERS = {"filter", "map", "takeWhile", "memoize", "toList"};

    @Test
    void listLiteral_offersListMembers() {
        assertThat(labelsAt(inClinic("[5, 10, 20].<caret>"))).contains("size", "stream", "contains");
    }

    @Test
    void variableAssignedFromListLiteral_offersListMembers() {
        String statements = """
                var doses = [5, 10, 20];
                doses.<caret>
                """;

        assertThat(labelsAt(inClinic(statements))).contains("size", "stream");
    }

    @Test
    void mapLiteral_offersMapMembers() {
        assertThat(labelsAt(inClinic("[\"aspirin\": 100, \"ibuprofen\": 200].<caret>"))).contains("keySet", "entrySet", "get");
    }

    @Test
    void emptyMapLiteral_offersMapMembers() {
        assertThat(labelsAt(inClinic("[:].<caret>"))).contains("keySet", "put");
    }

    @Test
    void elementOfList_offersMembersOfTheElement() {
        assertThat(labelsAt(inClinic("waiting[0].<caret>"))).contains(PERSON_MEMBERS);
    }

    @Test
    void valueOfMap_offersMembersOfTheValue() {
        String statements = """
                var byName = ["Ann": patient];
                byName["Ann"].<caret>
                """;

        assertThat(labelsAt(inClinic(statements))).contains(PERSON_MEMBERS);
    }

    @Test
    void iterableLiteral_offersLazyIterableMembers() {
        assertThat(labelsAt(inClinic("{5, 10, 20}.<caret>"))).contains(LAZY_ITERABLE_MEMBERS);
    }

    @Test
    void variableOfIterableType_offersLazyIterableMembers() {
        String statements = """
                {String} names = {"Ann", "Bob"};
                names.<caret>
                """;

        assertThat(labelsAt(inClinic(statements))).contains(LAZY_ITERABLE_MEMBERS);
    }

    @Test
    void variableOfNonEmptyIterableType_offersLazyIterableMembers() {
        String statements = """
                {String+} names = {"Ann", "Bob"};
                names.<caret>
                """;

        assertThat(labelsAt(inClinic(statements))).contains(LAZY_ITERABLE_MEMBERS);
    }

    @Test
    void variableOfMvelArrayType_offersLength() {
        String statements = """
                [int] doses = [5, 10, 20];
                doses.<caret>
                """;

        assertThat(labelsAt(inClinic(statements))).contains("length");
    }

    @Test
    void varArray_offersLength() {
        String statements = """
                var[] doses = [5, 10, 20];
                doses.<caret>
                """;

        assertThat(labelsAt(inClinic(statements))).contains("length");
    }

    @Test
    void primitiveArray_offersMvelCollectionMethods() {
        String statements = """
                [int] doses = [5, 10, 20];
                doses.<caret>
                """;

        // MVEL lets an array be used as a collection: doses.filter(d -> d > 5).sum()
        assertThat(labelsAt(inClinic(statements)))
                .contains("filter", "map", "sorted", "distinct", "sum", "average", "min", "max", "anyMatch", "forEach");
    }

    @Test
    void objectArray_offersMvelCollectionMethods() {
        String statements = """
                [String] names = ["Ann", "Bob"];
                names.<caret>
                """;

        assertThat(labelsAt(inClinic(statements)))
                .contains("length", "filter", "sorted", "distinct", "count", "anyMatch", "forEach")
                .doesNotContain("sum", "average"); // numbers only
    }

    @Test
    void javaArray_offersTheSameMembers() {
        String statements = """
                int[] doses = new int[] {5, 10, 20};
                doses.<caret>
                """;

        assertThat(labelsAt(inClinic(statements))).contains("length", "filter", "sum");
    }
}
