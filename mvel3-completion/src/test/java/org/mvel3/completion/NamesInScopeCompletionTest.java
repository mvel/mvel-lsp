package org.mvel3.completion;

import java.time.Duration;
import java.util.List;

import org.eclipse.lsp4j.CompletionItem;
import org.eclipse.lsp4j.CompletionItemKind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeout;
import static org.mvel3.completion.CompletionFixture.inClinic;
import static org.mvel3.completion.CompletionFixture.inUnfinishedClinic;
import static org.mvel3.completion.CompletionFixture.itemsAt;
import static org.mvel3.completion.CompletionFixture.labelsAt;

/** The variables, parameters, fields and methods that can be named without a qualifier. */
class NamesInScopeCompletionTest {

    private static CompletionItem item(String textWithCaret, String label) {
        return itemsAt(textWithCaret).stream().filter(item -> item.getLabel().equals(label)).findFirst()
                .orElseThrow(() -> new AssertionError("No '" + label + "' in " + labelsAt(textWithCaret)));
    }

    // ---- where a name can stand -----------------------------------------------------------------

    @ParameterizedTest
    @ValueSource(strings = {
            "<caret>",
            "pat<caret>",
            "var next = <caret>",
            "var next = pat<caret>;",
            "waiting.add(<caret>);",
            "waiting.add(<caret>",
            "var older = 18 + <caret>;",
            "if (<caret>) { }",
            "if (<caret>",
            "return <caret>",
            "var both = [<caret>];",
            "var both = [1, <caret>];",
            "var names = [\"a\": <caret>];",
            "var pair = (1, <caret>);",
            "var first = waiting[<caret>];",
            "var first = waiting[1..<caret>];",
            "var name = null ?: <caret>;",
            "var known = 1 in <caret>;",
            "with (<caret>) { }",
            "modify (<caret>) { }",
            "patient{name = <caret>};",
            "modify (patient) { age = <caret>; }",
            "waiting.forEach(each -> <caret>);",
            "waiting.forEach(each -> { <caret> });",
            "for (var each : <caret>) { }",
            "switch (<caret>) { }",
    })
    void parametersAreOffered_where(String statement) {
        assertThat(labelsAt(inClinic(statement))).contains("patient", "waiting", "hospital");
        assertThat(labelsAt(inUnfinishedClinic(statement))).contains("patient", "waiting", "hospital");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "patient.<caret>",
            "patient?.<caret>",
            "var next = patient.age <caret>",
            "waiting#<caret>",
            "var <caret>",
            "// <caret>",
            "var name = \"<caret>\";",
    })
    void namesAreNotOffered_where(String statement) {
        assertThat(labelsAt(inClinic(statement))).doesNotContain("patient", "waiting", "hospital");
    }

    // ---- which names ----------------------------------------------------------------------------

    @Test
    void variablesBeforeTheCaret_notAfterIt() {
        List<String> labels = labelsAt(inClinic("var before = 1; <caret>\n var after = 2;"));
        assertThat(labels).contains("before").doesNotContain("after");
    }

    @Test
    void aVariableIsNotInItsOwnInitializer() {
        assertThat(labelsAt(inClinic("int first = 1, second = <caret>, third = 3;")))
                .contains("first").doesNotContain("second", "third");
    }

    @Test
    void variablesOfABlockThatHasEnded_areGone() {
        assertThat(labelsAt(inClinic("{ var inner = 1; } for (var i = 0; i < 3; i++) { } <caret>")))
                .doesNotContain("inner", "i");
    }

    @Test
    void variablesOfTheBlocksAround() {
        assertThat(labelsAt(inClinic("var outer = 1; if (true) { var inner = 2; while (true) { <caret> } }")))
                .contains("outer", "inner", "patient");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "for (var each : waiting) { <caret> }                                          | each",
            "for (int i = 0; <caret>; i++) { }                                             | i",
            "for (int i = 0; i < 3; i++) { <caret> }                                       | i",
            "try { } catch (RuntimeException failure) { <caret> }                          | failure",
            "try (var in = open()) { <caret> }                                             | in",
            "waiting.forEach(each -> { <caret> });                                         | each",
            "waiting.forEach(each -> each.equals(<caret>));                                | each",
            "waiting.forEach((Person each) -> { <caret> });                                | each",
            "if (patient instanceof Person other) { <caret> }                              | other",
            "if (patient instanceof Person other && <caret>) { }                           | other",
            "var name = patient instanceof Person other ? <caret> : null;                  | other",
            "if (!(patient instanceof Person other)) { return; } <caret>                   | other",
            "switch (patient) { case Person other -> { <caret> } default -> { } }          | other",
            "var (who, age) = (patient, 41); <caret>                                       | who",
            "var (who, age) = (patient, 41); <caret>                                       | age",
            "(String, int) nameAndAge = (\"Ann\", 41); <caret>                             | nameAndAge",
            "var[] doses = [5, 10]; <caret>                                                | doses",
            "[int] doses = [5, 10]; <caret>                                                | doses",
            "{String} names = {\"Ann\"}; <caret>                                           | names",
    })
    void declaredBy(String statement, String name) {
        assertThat(labelsAt(inClinic(statement))).contains(name);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "if (patient instanceof Person other) { } else { <caret> }   | other",
            "if (patient instanceof Person other) { } <caret>            | other",
            "if (!(patient instanceof Person other)) { } <caret>         | other",
            "try { } catch (RuntimeException failure) { } <caret>        | failure",
            "for (var each : <caret>) { }                                | each",
            "var (who, _) = (patient, 41); <caret>                       | _",
    })
    void notDeclaredBy(String statement, String name) {
        assertThat(labelsAt(inClinic(statement))).doesNotContain(name);
    }

    @Test
    void namesThatOnlyTheCompilerKnows_areNotOffered() {
        assertThat(labelsAt(inClinic("var (who, age) = (patient, 41); <caret>")))
                .noneMatch(label -> label.startsWith("__"));
    }

    // ---- fields and methods ---------------------------------------------------------------------

    private static final String WARD = """
            import java.util.ArrayList;
            import java.util.List;

            class Ward extends ArrayList<String> {
                private int beds = 12;
                static String city = "Tokyo";

                void open(String name) {
                    <instance>
                }

                static void inspect(int year) {
                    <static>
                }

                private boolean isFull() { return beds == 0; }

                class Bed {
                    int number;
                    void make() { <inner> }
                }

                static class Log {
                    int size;
                    void write() { <nested> }
                }
            }
            """;

    private static String inWard(String place, String statement) {
        return WARD.replace("<" + place + ">", statement).replaceAll("<(instance|static|inner|nested)>", "");
    }

    @Test
    void fieldsAndMethodsOfTheClass() {
        assertThat(labelsAt(inWard("instance", "<caret>")))
                .contains("name", "beds", "city", "open", "inspect", "isFull");
    }

    @Test
    void inheritedMethods() {
        assertThat(labelsAt(inWard("instance", "<caret>"))).contains("size", "stream");
    }

    @Test
    void aStaticMethodSeesStaticMembersOnly() {
        assertThat(labelsAt(inWard("static", "<caret>")))
                .contains("year", "city", "inspect")
                .doesNotContain("beds", "open", "isFull", "stream", "name");
    }

    @Test
    void anInnerClassSeesTheMembersAroundIt() {
        assertThat(labelsAt(inWard("inner", "<caret>"))).contains("number", "make", "beds", "isFull", "city");
    }

    @Test
    void aStaticNestedClassSeesOnlyTheStaticMembersAroundIt() {
        assertThat(labelsAt(inWard("nested", "<caret>"))).contains("size", "write", "city").doesNotContain("beds", "isFull");
    }

    @Test
    void anInitializerOfAFieldSeesTheFields() {
        assertThat(labelsAt("class Ward { int beds = 12; int free = <caret>; }")).contains("beds");
    }

    @Test
    void theComponentsOfARecord() {
        assertThat(labelsAt("record Dose(String drug, int mg) { String label() { return <caret>; } }"))
                .contains("drug", "mg", "label");
    }

    @Test
    void theTypesOfTheDocument() {
        assertThat(labelsAt(inWard("instance", "<caret>"))).contains("Ward", "Bed", "Log");
        assertThat(labelsAt(inWard("instance", "waiting#<caret>"))).contains("Ward", "Bed", "Log");
    }

    // ---- in a script ----------------------------------------------------------------------------

    @Test
    void variablesOfAScript() {
        List<String> labels = labelsAt("var patient = 1;\nvar waiting = [patient];\n<caret>");
        assertThat(labels).contains("patient", "waiting").doesNotContain("run__", "Script__");
    }

    // ---- what is said about a name --------------------------------------------------------------

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "<caret>                                                    | patient | Person",
            "<caret>                                                    | waiting | List<Person>",
            "int beds = 3; <caret>                                      | beds    | int",
            "var city = patient?.address?.city; <caret>                 | city    | String",
            "var stock = [\"aspirin\": 100]; <caret>                    | stock   | Map<String, Integer>",
            "var (who, age) = (patient, patient.age); <caret>           | who     | Person",
            "for (var each : waiting) { <caret> }                       | each    | Person",
            "waiting.forEach(each -> { <caret> });                      | each    | Person",
            "if (patient instanceof Person other) { <caret> }           | other   | Person",
    })
    void aVariableHasItsTypeAsDetail(String statement, String name, String type) {
        CompletionItem item = item(inClinic(statement), name);
        assertThat(item.getKind()).isEqualTo(CompletionItemKind.Variable);
        assertThat(item.getDetail()).isEqualTo(type);
    }

    @Test
    void fieldsAndMethodsHaveTheirKindAndDetail() {
        String text = inWard("instance", "<caret>");
        assertThat(item(text, "beds")).satisfies(beds -> {
            assertThat(beds.getKind()).isEqualTo(CompletionItemKind.Field);
            assertThat(beds.getDetail()).isEqualTo("int");
        });
        assertThat(item(text, "open")).satisfies(open -> {
            assertThat(open.getKind()).isEqualTo(CompletionItemKind.Method);
            assertThat(open.getDetail()).isEqualTo("(String) : void");
        });
    }

    @Test
    void theNearestDeclarationWins() {
        CompletionItem beds = item(inWard("instance", "String beds = null; <caret>"), "beds");
        assertThat(beds.getKind()).isEqualTo(CompletionItemKind.Variable);
        assertThat(beds.getDetail()).isEqualTo("String");
    }

    @Test
    void namesComeBeforeKeywords() {
        String text = inClinic("var city = patient?.address?.city; <caret>");
        assertThat(item(text, "city").getSortText()).isLessThan(item(text, "waiting").getSortText());
        assertThat(item(text, "waiting").getSortText()).isLessThan("abstract");
    }

    // ---- code that is being typed ---------------------------------------------------------------

    @Test
    void brokenCodeAfterTheCaret() {
        assertThat(labelsAt(inClinic("var ready = true; <caret>\n if (patient. { ) ;"))).contains("ready", "patient");
    }

    @Test
    void brokenCodeBeforeTheCaret() {
        assertThat(labelsAt(inClinic("var ready = true;\n patient.;\n <caret>"))).contains("ready", "patient");
    }

    @Test
    void aLongMethod() {
        StringBuilder statements = new StringBuilder();
        for (int i = 0; i < 400; i++) {
            statements.append("var city").append(i).append(" = patient?.address?.city ?: \"none\";\n");
        }
        String text = inClinic(statements + "<caret>");
        assertTimeout(Duration.ofSeconds(10), () -> assertThat(labelsAt(text)).contains("city0", "city399", "patient"));
    }
}
