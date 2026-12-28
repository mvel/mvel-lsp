package org.mvel3.completion;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.eclipse.lsp4j.Diagnostic;
import org.eclipse.lsp4j.DiagnosticSeverity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mvel3.completion.CompletionFixture.inClinic;

/** What MVEL's compiler does not accept in a document that parses: where it is underlined, and what is said. */
class TypeErrorsTest {

    /** A project that has nothing but the JDK, and that is known to have nothing else. */
    private static final ProjectClasses EMPTY_PROJECT = new ProjectClasses(List.of(), List.of());

    private static List<Diagnostic> errorsOf(String text) {
        return TypeErrors.of(text, EMPTY_PROJECT);
    }

    /** Each error as {@code underlined text: message}. */
    private static List<String> describe(String text, List<Diagnostic> errors) {
        Positions positions = new Positions(text);
        return errors.stream().map(error -> text.substring(positions.offsetOf(error.getRange().getStart()),
                positions.offsetOf(error.getRange().getEnd())) + ": " + error.getMessage()).toList();
    }

    private static List<String> errorsIn(String statements) {
        String text = inClinic(statements);
        return describe(text, errorsOf(text));
    }

    private static List<String> errorsInScript(String script) {
        return describe(script, errorsOf(script));
    }

    static Stream<String> statementsThatCompile() {
        return NewSyntaxResilienceTest.statements().filter(statement -> !statement.contains("±"));
    }

    @Test
    void anUncertainValueIsMadeOfQuantities() {
        // the generated Java calls UncertainQuantity.of(Quantity, Quantity)
        assertThat(errorsIn("var reading = 120 ± 5;")).containsExactly("120 ± 5: The types do not fit this operation");
    }

    // ---- what MVEL accepts ----------------------------------------------------------------------

    @ParameterizedTest
    @MethodSource("statementsThatCompile")
    void noErrorIn(String statement) {
        assertThat(errorsIn(statement)).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("statementsThatCompile")
    void noErrorInAScriptOf(String statement) {
        assertThat(errorsInScript(statement)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "patient.name = \"Ann\";",
            "patient.address.city = \"Tokyo\";",
            "patient.age += 2;",
            "patient.age = 3B;",
            "patient.age++;",
            "var age = patient.age = 42;",
            "waiting[0].age += 1;",
            "waiting[^1] = patient;",
            "var names = waiting.map(p -> p.name).toList();",
            "var x = patient.address?.city.length();",
            "patient.name;",
            "patient = new Person(\"Ann\", 41); patient.age = 42;",
            "waiting = [patient]; waiting.add(patient);",
            "total = 5; total = total + 1;",
            "int count = 0; count = 5; count++;",
            "int age = \"41\";",
            "patient.setAge(\"41\");",
            "patient.name = 41;",
            "String text = 'x';",
            "var total = 1.5B * 2; var more = total > 2;",
            "java.util.Map m = null;",
            "List<Integer> ages = [1, 2]; ages[0] = 5; int first = ages[0];",
            "for (Person each : waiting) { each.name.length(); }",
            "for (int i = 0; i < 3; i++) { patient.age = i; }",
            "while (patient.age < 3) { patient.age = patient.age + 1; }",
            "waiting.forEach(each -> each.setAge(2));",
            "waiting.stream().map(each -> each.getName()).toList();",
            "if (patient.name == \"Ann\") { return; }",
            "try { patient.age = 1; } catch (RuntimeException e) { e.getMessage(); } finally { }",
            "Object it = patient; var name = it#Person#.name;",
            "java.time.LocalDate day = java.time.LocalDate.now(); day.getYear();",
            "Math.max(1, patient.age);",
            "java.math.BigDecimal dose = 1.5B; var more = dose * 2;",
            "var city = patient?.address?.city; city.length();",
            "patient.name startsLike \"A\";",
            "var same = patient.name startsLike \"A\"; if (same) { }",
    })
    void noErrorInOrdinary(String statements) {
        assertThat(errorsIn(statements)).isEmpty();
    }

    @Test
    void noErrorInTheOtherPartsOfAClass() {
        assertThat(errorsOf("""
                package org.clinic;

                import java.util.ArrayList;
                import java.util.List;
                import org.mvel3.domain.Person;

                public class Clinic {
                    private final List<Person> waiting = new ArrayList<>();
                    private Person next;
                    private String label = next.name;
                    static int count;

                    static { count = 3; }

                    Clinic(Person next) {
                        this.next = next;
                    }

                    String admit(Person patient) {
                        waiting.add(patient);
                        next = patient;
                        count = waiting.size();
                        return patient.name;
                    }

                    int beds() {
                        return Ward.BEDS.size() + new Bed(1).number() + Kind.OPEN.ordinal();
                    }

                    enum Kind { OPEN, CLOSED }

                    record Bed(int number) { }
                }

                class Ward {
                    static final List<String> BEDS = List.of("a");
                    String first() { return BEDS[0]; }
                }
                """)).isEmpty();
    }

    @Test
    void noErrorInCallsOfMethodsThatAreDeclaredElsewhere() {
        assertThat(errorsOf("""
                import static java.lang.Math.max;
                import static java.util.stream.Collectors.*;

                class Base { int inherited(int i) { return i; } }

                class A extends Base {
                    int own() { return inherited(1) + max(1, 2); }
                    static int shared(int... numbers) { return numbers.length; }
                    void all() {
                        own();
                        shared(1, 2, own());
                        this.own();
                        super.inherited(2);
                        java.util.List.of("a").stream().collect(toList());
                        Runnable later = () -> own();
                        Runnable other = new Runnable() { public void run() { own(); mine(); } void mine() { } };
                    }
                    class Inner { int inner() { return own(); } }
                }
                """)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "// nothing", "package org.clinic;", "patient.age > 18", "1 + 2", "var a = 1;\na", "return 5;", "\"a\""})
    void noErrorIn_aDocumentOfTheSmallestKind(String text) {
        assertThat(errorsOf(text)).isEmpty();
    }

    /** MVEL 3 makes Java of these that does not compile. That is not a mistake of who wrote them. */
    @ParameterizedTest
    @ValueSource(strings = {
            "for (int i = 0; i < 3; i++) { i = 2; }",
            "for (int i = 0; i < 3; i++) { if (i > 1) { i = patient.age; } }",
            "for (Person each : waiting) { each = patient; each.age = 3; }",
            "char c, previous = '?'; previous = 'a'; c = previous;",
            "Object it = patient; if (it instanceof Person other) { other = patient; }",
            "try { patient.age = 1; } catch (RuntimeException e) { e = null; }",
            "java.util.Deque<String> names = null; names.peek();",
            "java.util.Map<String, String> m = null; m.entrySet().stream().map(java.util.Map.Entry::getKey).toList();",
            "var total = 1.5B * 2 + 3;",
            "var total = 3 + 1.5B * 2 + patient.age;",
    })
    void aDefectOfTheCompilerIsNoError(String statements) {
        assertThat(errorsIn(statements)).isEmpty();
    }

    @Test
    void aDefectOfTheCompilerIsNoError_inTheOtherPartsOfAClass() {
        assertThat(errorsOf("""
                import java.util.List;
                import java.util.Map;
                import com.lib.Node;

                class A {
                    private final Map<String, Integer> index;
                    private final java.util.function.Function<Map.Entry<String, String>, String> key = Map.Entry::getKey;

                    A(Map<String, Integer> index) { this.index = index; }

                    Node a(Node root) { return build(root); }
                    static Node build(Node node) { return node; }

                    record Names(List<String> names) {
                        Names { names = List.copyOf(names); }
                    }
                }
                """.replace("import com.lib.Node;", "import org.mvel3.domain.Ward;").replace("Node", "Ward"))).isEmpty();
    }

    @Test
    void ownMethodsWithTypesThatAreNotKnown_areStillKnown() {
        String text = "import com.lib.Node;\nclass A { Node a(Node root) { return build(root); } static Node build(Node node) { return node; } }";

        assertThat(describe(text, TypeErrors.of(text, ProjectClasses.NONE))).isEmpty();
    }

    // ---- names ----------------------------------------------------------------------------------

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "patient.nmae = \"Ann\";                | nmae    | 'nmae' is not a member of Person",
            "var x = patient.nmae;                  | nmae    | 'nmae' is not a member of Person",
            "var x = patient.address.nmae.length(); | nmae    | 'nmae' is not a member of Address",
            "var x = patient?.nmae;                 | nmae    | 'nmae' is not a member of Person",
            "var x = patient!.nmae;                 | nmae    | 'nmae' is not a member of Person",
            "patient.discharge();                   | discharge | 'discharge' is not a method of Person",
            "modify (patient) { nmae = \"Ann\"; }   | nmae    | 'nmae' is not a member of Person",
            "patient{nmae = \"Ann\"};               | nmae    | 'nmae' is not a member of Person",
            "var x = waiting[0].nmae;               | nmae    | 'nmae' is not a member of Person",
            "waiting.forEach(p -> p.discharge());   | discharge | 'discharge' is not a method of Person",
            "var x = pateint.name;                  | pateint | Cannot find 'pateint'",
            "var x = pateint[0];                    | pateint | Cannot find 'pateint'",
            "var x = 2B * pateint;                  | pateint | Cannot find 'pateint'",
            "var (a, b) = (pateint, 2);             | pateint | Cannot find 'pateint'",
            "var x = [pateint, 1];                  | pateint | Cannot find 'pateint'",
            "if (pateint) { }                       | pateint | Cannot find 'pateint'",
            "discharge(patient);                    | discharge | Cannot find the method 'discharge'",
            "Pateint other = null;                  | Pateint | Cannot find the type 'Pateint'",
            "List<Pateint> others = null;           | Pateint | Cannot find the type 'Pateint'",
            "new Pateint();                         | Pateint | Cannot find the type 'Pateint'",
            "patient.address.nmae;                  | nmae    | 'nmae' is not a member of Address",
    })
    void unknownName(String statement, String underlined, String message) {
        assertThat(errorsIn(statement)).containsExactly(underlined + ": " + message);
    }

    // ---- types ----------------------------------------------------------------------------------

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "Person other = waiting;      | waiting        | List<Person> cannot be converted to Person",
            "patient.address = \"Ann\";   | \"Ann\"        | String cannot be converted to Address",
            "patient.address = patient;   | patient        | Person cannot be converted to Address",
            "waiting.add(\"Ann\");        | \"Ann\"        | String cannot be converted to Person",
            "boolean b = \"yes\";         | \"yes\"        | String cannot be converted to boolean",
            "if (patient.age) { }         | patient.age    | int cannot be converted to boolean",
            "int i = 3.5;                 | 3.5            | Possible lossy conversion from double to int",
            "patient.age = 3.7;           | 3.7            | Possible lossy conversion from double to int",
            "return 1;                    | 1              | Unexpected return value",
            "for (var e : patient.age) { } | patient.age   | for-each needs an array or an Iterable, not int",
            "var d = patient * 2;         | patient * 2    | '*' cannot be applied to Person and int",
            "var d = -patient;            | -patient       | '-' cannot be applied to Person",
            "patient.setAge(1, 2);        | setAge         | setAge(int) cannot be applied to (int,int)",
            "patient.getName(1);          | getName        | getName() cannot be applied to (int)",
            "var x = 1; var x = 2;        | x              | 'x' is already defined",
            "int y; y++;                  | y              | 'y' might not have been initialized",
            "1 + 2; patient.age = 1;      | 1 + 2          | Not a statement",
    })
    void wrongType(String statement, String underlined, String message) {
        assertThat(errorsIn(statement)).containsExactly(underlined + ": " + message);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "var d = 2 * 3 * patient;          | 2 * 3 * patient    | '*' cannot be applied to int and Person",
            "var d = 2 * patient * 3;          | 2 * patient        | '*' cannot be applied to int and Person",
            "var d = 1 + (patient - 1);        | patient - 1        | '-' cannot be applied to Person and int",
            "var b = patient > 3;              | patient > 3        | '>' cannot be applied to Person and int",
            "var b = patient == 3;             | patient == 3       | Incomparable types: Person and int",
            "patient.age += true;              | patient.age += true | '+' cannot be applied to int and boolean",
            "var d = patient ** 2;             | patient ** 2       | '**' cannot be applied to Person and int",
            "var d = patient.address * 2B;     | patient.address * 2B | '*' cannot be applied to Address and BigDecimal",
            "if (patient * 2 > 1) { }          | patient * 2        | '*' cannot be applied to Person and int",
            "waiting.forEach(p -> { var d = p * 2; }); | p * 2      | '*' cannot be applied to Person and int",
            "waiting.stream().map(p -> { return p * 2; }).toList(); | p * 2 | '*' cannot be applied to Person and int",
            "waiting.map(p -> p * 2);          | p * 2              | '*' cannot be applied to Person and int",
    })
    void operatorThatTheTypesDoNotHave(String statement, String underlined, String message) {
        assertThat(errorsIn(statement)).containsExactly(underlined + ": " + message);
        assertThat(errorsIn("if (patient != null) { " + statement + " patient.nmae = 1; }")).containsExactly(
                underlined + ": " + message, "nmae: 'nmae' is not a member of Person");
    }

    /** Java has no {@code List.map}, so it cannot say whether these are valid Java. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "waiting.map(p -> { return p.discharge(); });     | discharge | 'discharge' is not a method of Person",
            "waiting.map(p -> { return p * 2; });             | p * 2     | '*' cannot be applied to Person and int",
            "waiting.map(p -> { int i = 3.5; return i; });    | 3.5       | Possible lossy conversion from double to int",
            "waiting.map(p -> { if (p.age > 1) { p.nmae = 1; } return p; }); | nmae | 'nmae' is not a member of Person",
    })
    void inALambdaForAMethodThatOnlyMvelHas(String statement, String underlined, String message) {
        assertThat(errorsIn(statement)).containsExactly(underlined + ": " + message);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "waiting.map(p -> { return p.name; }).toList();",
            "waiting.map(p -> { var age = p.age; age = age + 1; p.age = 3B; return age * 2B + 1; }).toList();",
            "waiting.map(p -> { for (int i = 0; i < 3; i++) { p.age += i; } return p; }).filter(p -> { return p.age > 2; }).toList();",
    })
    void noErrorInALambdaForAMethodThatOnlyMvelHas(String statement) {
        assertThat(errorsIn(statement)).isEmpty();
    }

    @Test
    void anOperatorThatTheTypesDoNotHave_hidesNoOtherMistakeInItsBlock() {
        assertThat(errorsIn("""
                for (Person each : waiting) {
                    total = 1;
                    var d = each * 2;
                    d.foo();
                    total = total + 1;
                    each.nmae = 1;
                    if (each - 1 > 2) { return; }
                    int i = 3.5;
                }
                patient.nmae = 2;
                """)).containsExactly(
                "each * 2: '*' cannot be applied to Person and int",
                "nmae: 'nmae' is not a member of Person",
                "each - 1: '-' cannot be applied to Person and int",
                "3.5: Possible lossy conversion from double to int",
                "nmae: 'nmae' is not a member of Person");
    }

    @Test
    void anOperatorThatTheTypesDoNotHave_inAFieldAndAReturn() {
        String text = """
                import org.mvel3.domain.Person;
                class A {
                    Person patient;
                    int twice = patient * 2;
                    int a() { return patient * 2; }
                    int b(boolean c) { if (c) { return patient - 2; } return 1; }
                }
                """;

        assertThat(describe(text, errorsOf(text))).containsExactly(
                "patient * 2: '*' cannot be applied to Person and int",
                "patient * 2: '*' cannot be applied to Person and int",
                "patient - 2: '-' cannot be applied to Person and int");
    }

    @Test
    void anOperatorThatTheTypesDoNotHave_namesATypeOfTheDocument() {
        String text = "class Bed { int size; } class A { boolean a(Bed bed) { return bed == 3; } }";

        assertThat(describe(text, errorsOf(text))).containsExactly("bed == 3: Incomparable types: Bed and int");
    }

    @Test
    void anOperatorThatTheTypesDoNotHave_inAScript() {
        assertThat(errorsInScript("var on = true;\nif (on) { var d = on * 2; }\nint i = 3.5;")).containsExactly(
                "on * 2: '*' cannot be applied to boolean and int",
                "3.5: Possible lossy conversion from double to int");
    }

    @Test
    void callsOfTheDocumentsOwnMethodsAreChecked() {
        String text = "class A { static int sum(int... all) { return 1; } void b(int i) { } void a() { sum(1, true); b(true); b(1, 2); this.b(1, 2); } }";

        assertThat(describe(text, errorsOf(text))).hasSize(4);
    }

    @Test
    void missingReturn_isShownAtTheEndOfTheMethod() {
        String text = "class A {\n  int age() {\n    var x = 1;\n  }\n}";

        assertThat(errorsOf(text)).singleElement().satisfies(error -> {
            assertThat(error.getMessage()).isEqualTo("Missing return statement");
            assertThat(error.getRange()).isEqualTo(new Positions(text).range(text.indexOf("}"), text.indexOf("}") + 1));
        });
    }

    @Test
    void theDiagnosticIsAnErrorFromMvel() {
        assertThat(errorsOf(inClinic("patient.nmae = 1;"))).singleElement().satisfies(error -> {
            assertThat(error.getSeverity()).isEqualTo(DiagnosticSeverity.Error);
            assertThat(error.getSource()).isEqualTo("mvel");
        });
    }

    @Test
    void everyMistakeIsReported_inTheOrderOfTheText() {
        assertThat(errorsIn("patient.nmae = 1;\nint i = 3.5;\npatient.age = 2;\nwaiting.add(\"Ann\");\nvar x = patient.nmae;"))
                .extracting(error -> error.substring(0, error.indexOf(':')))
                .containsExactly("nmae", "3.5", "\"Ann\"", "nmae");
    }

    @Test
    void mistakesInFieldsAndConstructors() {
        String text = """
                import org.mvel3.domain.Person;
                class A {
                    Person patient = "Ann";
                    A() { patient.nmae = 1; }
                }
                class B { int b() { return "x".size(); } }
                """;

        assertThat(describe(text, errorsOf(text))).containsExactly(
                "\"Ann\": String cannot be converted to Person",
                "nmae: 'nmae' is not a member of Person",
                "size: 'size' is not a method of String");
    }

    @Test
    void positionsHoldAfterCharactersOutsideTheBasicPlane() {
        assertThat(errorsIn("var s = \"\uD83D\uDE00\"; int i = 3.5; patient.nmae = 1;")).containsExactly(
                "3.5: Possible lossy conversion from double to int",
                "nmae: 'nmae' is not a member of Person");
    }

    // ---- what cannot be checked is not an error -------------------------------------------------

    @Test
    void aSyntaxErrorIsEnough() {
        assertThat(errorsIn("patient.nmae = ; ")).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "patient.age > 18 && ward.open",
            "total = price * quantity; discount(total);",
            "var ward = hospital.wards[0]; ward.patients.size();",
            "Patient other = new Patient(); other.name = 1;",
            "modify (patient) { age = 3; }",
            "for (var each : waiting) { each.name; }",
    })
    void aScriptGetsItsVariablesTypesAndFunctionsFromTheApplication(String script) {
        assertThat(errorsInScript(script)).isEmpty();
    }

    @Test
    void aScriptIsCheckedWhereItsTypesAreKnown() {
        assertThat(errorsInScript("var name = \"Ann\";\nname.size();\nint i = 3.5;\nname.nmae;")).containsExactly(
                "size: 'size' is not a method of String",
                "3.5: Possible lossy conversion from double to int",
                "nmae: 'nmae' is not a member of String");
    }

    @Test
    void anUnknownVariableIsReportedOnce_notEverythingThatIsMadeOfIt() {
        assertThat(errorsIn("var x = pateint.name; var y = x.length(); y.foo = x + 1; if (y) { }"))
                .containsExactly("pateint: Cannot find 'pateint'");
    }

    @Test
    void afterAStatementThatCannotBeChecked_theRestStillIs() {
        assertThat(errorsIn("var same = patient.name startsLike \"A\"; if (same) { } same.foo(); patient.nmae = 1;"))
                .containsExactly("nmae: 'nmae' is not a member of Person");
    }

    @Test
    void anImportThatIsNotFound_isTheOnlyErrorAboutThatType() {
        String text = "import com.acme.Order;\nclass A { Order order; void a(Order o) { o.total = 1; Order.of(); } }";

        assertThat(describe(text, errorsOf(text))).containsExactly("com.acme.Order: Cannot find the type 'com.acme.Order'");
    }

    @Test
    void aPackageThatIsNotFound_mayHoldEveryTypeThatIsNotFound() {
        String text = "import com.acme.*;\nclass A { Order order; int i = 3.5; }";

        assertThat(describe(text, errorsOf(text))).containsExactly(
                "com.acme: Cannot find the package 'com.acme'",
                "3.5: Possible lossy conversion from double to int");
    }

    @Test
    void typesThatMayBeInAnUnknownLibrary_areNoErrors() {
        String text = "package com.acme;\nimport com.lib.Order;\nimport com.other.*;\n"
                + "class A extends Base { Order order; Same same; void a(Order o) { o.total = 1; Order.of(); own(); int i = 3.5; } }";

        assertThat(describe(text, TypeErrors.of(text, ProjectClasses.NONE)))
                .containsExactly("3.5: Possible lossy conversion from double to int");
    }

    // ---- the project ----------------------------------------------------------------------------

    @Test
    void typesOfTheProjectAreKnown(@TempDir Path sources) throws IOException {
        Path file = sources.resolve("com/acme/Order.java");
        Files.createDirectories(file.getParent());
        Files.writeString(file, """
                package com.acme;
                public class Order {
                    private int total;
                    public int getTotal() { return total; }
                    public void setTotal(int total) { this.total = total; }
                    NotThere broken;
                }
                """);
        String text = "import com.acme.Order;\nclass A { void a(Order o) { o.total = 1; o.totl = 2; } }";

        List<Diagnostic> errors = TypeErrors.of(text, new ProjectClasses(List.of(sources), List.of()));

        assertThat(describe(text, errors)).containsExactly("totl: 'totl' is not a member of Order");
    }

    @Test
    void propertiesOfAClassOfTheProject(@TempDir Path sources) throws IOException {
        Path file = sources.resolve("com/acme/Order.java");
        Files.createDirectories(file.getParent());
        Files.writeString(file, """
                package com.acme;
                public class Order {
                    private int total;
                    private int hidden;
                    public int getTotal() { return total; }
                    public void setTotal(int total) { this.total = total; }
                    int getHidden() { return hidden; }
                }
                """);
        String text = "import com.acme.Order;\nclass A { void a(Order o) {"
                + " o.total = 1; o.total += 2; o.total++; int i = o.total; var o2 = new Order(); o2.total = o.total; i = o.hidden; } }";

        List<Diagnostic> errors = TypeErrors.of(text, new ProjectClasses(List.of(sources), List.of()));

        assertThat(describe(text, errors)).singleElement().asString().startsWith("hidden: ");
    }

    private static String longMethod(int pairs) {
        return IntStream.range(0, pairs)
                .mapToObj(i -> "var v" + i + " = patient.age + " + i + "; patient.name = \"n\" + v" + i + ";")
                .collect(Collectors.joining("\n"));
    }

    @Test
    void aTypeOfTheProjectWithAnUnknownSupertype_mayHaveAnyMember(@TempDir Path sources) throws IOException {
        Path file = sources.resolve("com/acme/Order.java");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "package com.acme; public class Order extends com.lib.Entity { public int total; }");
        String text = "import com.acme.Order;\nclass A { void a(Order o) { o.total = 1; o.save(); o.id = 2; int i = 3.5; } }";

        assertThat(describe(text, TypeErrors.of(text, new ProjectClasses(List.of(sources), List.of(), false))))
                .containsExactly("3.5: Possible lossy conversion from double to int");
    }

    @Test
    void aLongMethodIsCheckedToItsEnd() {
        assertThat(errorsIn(longMethod(50) + "\npatient.nmae = 1;")).containsExactly("nmae: 'nmae' is not a member of Person");
    }

    @Test
    void aVeryLongMethodIsCheckedAsFarAsTimeAllows() {
        long start = System.nanoTime();

        assertThat(errorsIn("patient.nmae = 1;\n" + longMethod(1000))).containsExactly("nmae: 'nmae' is not a member of Person");

        assertThat((System.nanoTime() - start) / 1_000_000).isLessThan(20_000); // over a minute without a limit
    }

    @Test
    void theCheckStopsWhenItsResultIsNotWantedAnymore() {
        assertThat(TypeErrors.of(inClinic("patient.nmae = 1;"), ProjectClasses.NONE, () -> false)).isEmpty();
    }
}
