package org.mvel3.completion;

import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mvel3.completion.CompletionFixture.PERSON_MEMBERS;
import static org.mvel3.completion.CompletionFixture.inClinic;
import static org.mvel3.completion.CompletionFixture.inUnfinishedClinic;
import static org.mvel3.completion.CompletionFixture.labelsAt;

/**
 * Completion keeps working in a document that uses MVEL's newer syntax.
 * <p>
 * Each statement below uses one construct. It stands before the place where the user is
 * typing, so completion there has to parse it, convert it and resolve types past it.
 */
class NewSyntaxResilienceTest {

    /** One statement for each construct that MVEL has and older Java has not. */
    static Stream<String> statements() {
        return Stream.of(
            // null handling
            "var city = patient?.address?.city;",
            "var city = patient!.address!.city;",
            "var city = patient?.address?.city ?: \"unknown\";",
            // arithmetic
            "var area = 3 ** 2;",
            "var cube = 2 ** 3 ** 2;",
            "var reading = 120 ± 5;",
            // literals
            "var price = 19.99B;",
            "var count = 12I;",
            "var distance = 10km;",
            "var dose = 2.5mg;",
            // hash tags and inline casts
            "var total = 100#EUR;",
            "var first = waiting#java.util.ArrayList#.get(0);",
            // collections
            "var doses = [5, 10, 20];",
            "var stock = [\"aspirin\": 100, \"ibuprofen\": 200];",
            "var empty = [:];",
            "var lazy = {5, 10, 20};",
            "[int] counts = [1, 2, 3];",
            "var[] counts = [1, 2, 3];",
            "{String} names = {\"Ann\", \"Bob\"};",
            "{String+} names = {\"Ann\", \"Bob\"};",
            // tuples
            "var vitals = (patient.name, 37.2, 120);",
            "(String, int) nameAndAge = (patient.name, patient.age);",
            "var (who, age) = (patient, patient.age);",
            "var (who, _) = (patient, patient.age);",
            // ranges and slices
            "var adults = 18..65;",
            "var beds = 0..<12;",
            "var evens = 0..100 step 2;",
            "var isAdult = patient.age in 18..65;",
            "var firstTwo = waiting[0..2];",
            "var allButFirst = waiting[1..];",
            "var last = waiting[^1];",
            "var tail = waiting[1..$];",
            "var everyOther = waiting[.. step 2];",
            "var initials = patient.name[0..<2];",
            // named infix operators
            "var known = patient.name in [\"Ann\", \"Bob\"];",
            "var has = waiting contains patient;",
            "var valid = patient.name matches \"[A-Z].*\";",
            "var alike = patient.name soundslike \"Anne\";",
            // statements
            "modify (patient) { name = \"Ann\"; age = 41; }",
            "with (patient) { name = \"Ann\"; }",
            "with (patient.address) { city = \"Tokyo\"; }",
            "with (new Person()) { name = \"Ann\"; }",
            "patient{name = \"Ann\", age = 41};",
            // OOPath
            "var cities = patient./address/city;",
            "var patients = hospital./wards/patients;",
            "var adults = hospital./wards/patients[age > 18];",
            "var everything = (hospital./*).size();",
            // Java 17 to 23
            "var label = switch (patient.age) { case 0 -> \"newborn\"; default -> \"other\"; };",
            "if (patient instanceof Person other) { other.getName(); }",
            "var note = \"\"\"\n        admitted\n        \"\"\";",
            // structural pattern matching
            "var result = match(patient) { { name: \"Ann\" } };",
            "var result = match(patient) { { name: \"Ann\" } where patient.age > 18 };");
    }

    @ParameterizedTest
    @MethodSource("statements")
    void membersAreOfferedAfter(String statement) {
        List<String> labels = labelsAt(inClinic(statement + "\n        patient.<caret>"));

        assertThat(labels).contains(PERSON_MEMBERS);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "var city = patient?.address?.city ?: \"unknown\";",
            "var reading = 120 ± 5;",
            "var distance = 10km;",
            "var vitals = (patient.name, 37.2, 120);",
            "var (who, age) = (patient, patient.age);",
            "var evens = 0..100 step 2;",
            "var last = waiting[^1];",
            "var known = patient.name in [\"Ann\", \"Bob\"];",
            "modify (patient) { name = \"Ann\"; age = 41; }",
            "patient{name = \"Ann\", age = 41};",
            "var patients = hospital./wards/patients;",
    })
    void membersAreOfferedAfter_whenTheDocumentEndsAtTheCaret(String statement) {
        List<String> labels = labelsAt(inUnfinishedClinic(statement + "\n        patient.<caret>"));

        assertThat(labels).contains(PERSON_MEMBERS);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "var city = patient?.address?.city ?: \"unknown\";",
            "var reading = 120 ± 5;",
            "var vitals = (patient.name, 37.2, 120);",
            "var evens = 0..100 step 2;",
            "var known = patient.name in [\"Ann\", \"Bob\"];",
            "modify (patient) { name = \"Ann\"; age = 41; }",
            "var patients = hospital./wards/patients;",
            "var result = match(patient) { { name: \"Ann\" } };",
    })
    void keywordsAreOfferedAfter(String statement) {
        List<String> labels = labelsAt(inClinic(statement + "\n        <caret>"));

        assertThat(labels).contains("modify", "with", "var", "return");
    }
}
