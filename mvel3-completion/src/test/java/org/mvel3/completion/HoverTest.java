package org.mvel3.completion;

import java.util.List;

import org.eclipse.lsp4j.Hover;
import org.eclipse.lsp4j.Range;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mvel3.completion.CompletionFixture.CARET;
import static org.mvel3.completion.CompletionFixture.inClinic;
import static org.mvel3.completion.CompletionFixture.positionOf;

/** What is shown for the name under the mouse. */
class HoverTest {

    private static Hover hoverAt(String textWithCaret) {
        int offset = textWithCaret.indexOf(CARET);
        String text = textWithCaret.replace(CARET, "");
        return new Mvel3Document(text, ProjectClasses.NONE).hover(positionOf(text, offset)).orElse(null);
    }

    /** The code that the hover shows, without the fence around it. */
    private static String codeAt(String textWithCaret) {
        Hover hover = hoverAt(textWithCaret);
        if (hover == null) {
            return null;
        }
        String markdown = hover.getContents().getRight().getValue();
        assertThat(markdown).startsWith("```java\n");
        return markdown.substring("```java\n".length(), markdown.indexOf("\n```", 8));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            // variables, with the type that they turn out to have
            "var total = 1.5; tot<caret>al + 1;                             | double total",
            "var to<caret>tal = 1.5;                                        | double total",
            "pat<caret>ient.name;                                           | Person patient",
            "var (who, age) = (patient.name, 1); wh<caret>o.length();       | String who",
            "var (wh<caret>o, age) = (patient.name, 1);                     | String who",
            "var[] doses = [1, 2]; do<caret>ses[0];                         | int[] doses",
            "for (Person each : waiting) { ea<caret>ch.name; }              | Person each",
            "waiting.forEach(one -> on<caret>e.getName());                  | Person one",
            "waiting.forEach(on<caret>e -> one.getName());                  | Person one",
            "Object o = null; if (o instanceof Person p && <caret>p.age > 1) { } | Person p",
            // properties are what reads or writes them
            "patient.na<caret>me;                                           | String Person.getName()",
            "patient?.addr<caret>ess!.city;                                 | Address Person.getAddress()",
            "patient?.address!.ci<caret>ty;                                 | String Address.getCity()",
            "patient.na<caret>me = 'x';                                     | void Person.setName(String)",
            "modify (patient) { a<caret>ge = 3; }                           | void Person.setAge(int)",
            "with (patient) { a<caret>ge = 3; }                             | void Person.setAge(int)",
            "patient{ a<caret>ge = 3 };                                     | void Person.setAge(int)",
            "with (patient) { set<caret>Name('z'); }                        | void Person.setName(String)",
            "Object o = patient; o#Person#.na<caret>me;                     | String Person.getName()",
            "waiting./addr<caret>ess/city;                                  | Address Person.getAddress()",
            "waiting./address/ci<caret>ty;                                  | String Address.getCity()",
            "waiting[0].na<caret>me;                                        | String Person.getName()",
            // members
            "patient.get<caret>Name();                                      | String Person.getName()",
            "Math.P<caret>I;                                                | double Math.PI",
            "waiting.si<caret>ze();                                         | int List.size()",
            // types
            "Per<caret>son other = null;                                    | class org.mvel3.domain.Person",
            "Li<caret>st<Person> others = null;                             | interface java.util.List<E>",
            "Ma<caret>th.abs(1);                                            | class java.lang.Math",
            "java.util.Li<caret>st.of(1);                                   | interface java.util.List<E>",
            "Object o = patient; o#Per<caret>son#.name;                     | class org.mvel3.domain.Person",
    })
    void inAMethod(String statement, String expected) {
        assertThat(codeAt(inClinic(statement.replace('\'', '"')))).isEqualTo(expected);
    }

    @Test
    void theTypesOfAGenericMethod_areThoseOfTheCall() {
        assertThat(codeAt(inClinic("waiting.g<caret>et(0);"))).startsWith("Person List.get(int");
        assertThat(codeAt(inClinic("waiting.stream().fil<caret>ter(p -> p.age > 1);"))).startsWith("Stream<Person> Stream.filter(Predicate<");
    }

    @Test
    void theOverloadThatIsCalled() {
        assertThat(codeAt(inClinic("\"abc\".substr<caret>ing(1);"))).startsWith("String String.substring(int").doesNotContain(",");
        assertThat(codeAt(inClinic("\"abc\".substr<caret>ing(1, 2);"))).startsWith("String String.substring(int").contains(", int");
    }

    @Test
    void aConstructor() {
        assertThat(codeAt(inClinic("new Per<caret>son(\"Ann\", 41);"))).startsWith("Person(String").contains(", int").doesNotContain("Address");
        assertThat(codeAt(inClinic("new Per<caret>son();"))).isEqualTo("Person()");
    }

    @Test
    void membersOfTheDocument() {
        String document = """
                class Clinic {
                    int beds;
                    enum Level { LOW, HIGH }
                    int free(int used) { return beds - used; }
                    void report() { %s }
                }
                """;
        assertThat(codeAt(document.formatted("be<caret>ds + 1;"))).isEqualTo("int Clinic.beds");
        assertThat(codeAt(document.formatted("this.be<caret>ds = 1;"))).isEqualTo("int Clinic.beds");
        assertThat(codeAt(document.formatted("fr<caret>ee(3);"))).isEqualTo("int Clinic.free(int used)");
        assertThat(codeAt(document.formatted("this.fr<caret>ee(3);"))).isEqualTo("int Clinic.free(int used)");
        assertThat(codeAt(document.formatted("Level.HI<caret>GH;"))).isEqualTo("Level Level.HIGH");
        assertThat(codeAt(document.formatted("Le<caret>vel.HIGH;"))).isEqualTo("enum Clinic.Level");
        assertThat(codeAt(document.formatted("").replace("int free", "int fr<caret>ee"))).isEqualTo("int Clinic.free(int used)");
        assertThat(codeAt(document.formatted("").replace("int beds", "int be<caret>ds"))).isEqualTo("int Clinic.beds");
        assertThat(codeAt(document.formatted("").replace("int used", "int us<caret>ed"))).isEqualTo("int used");
        assertThat(codeAt(document.formatted("").replace("class Clinic", "class Cli<caret>nic"))).isEqualTo("class Clinic");
    }

    @Test
    void anImport() {
        assertThat(codeAt("import java.uti<caret>l.*;\nclass C { }")).isNull();
        assertThat(codeAt("import static java.lang.Math.ma<caret>x;\nclass C { }")).contains("Math.max(");
        assertThat(codeAt("import java.util.Li<caret>st;\nclass C { }")).isEqualTo("interface java.util.List<E>");
    }

    @Test
    void inAScript() {
        assertThat(codeAt("var names = [\"a\"];\nna<caret>mes.size();")).isEqualTo("List<String> names");
        assertThat(codeAt("[1, 2].si<caret>ze()")).isEqualTo("int List.size()");
    }

    @Test
    void whileAnotherStatementIsBroken() {
        assertThat(codeAt("var dose = 1;\n do<caret>se")).isEqualTo("int dose");
        assertThat(codeAt(inClinic("var a = patient; a\n var b = patient; <caret>b"))).isEqualTo("Person b");
        assertThat(codeAt(inClinic("var broken = = ;\n pat<caret>ient.name;"))).isEqualTo("Person patient");
        assertThat(codeAt(inClinic("patient.name = \"x\"\n var a = 1\n pat<caret>ient.name;"))).isEqualTo("Person patient");
    }

    @Test
    void theRangeIsTheName() {
        assertThat(hoverAt("var total = 1;\n  tot<caret>al + 1;").getRange())
                .isEqualTo(new Range(positionOf("var total = 1;\n  ", 17), positionOf("var total = 1;\n  total", 22)));
        // also after characters that are two in a Java string and one for ANTLR, and after an inserted ';'
        assertThat(hoverAt("var s = \"\uD83D\uDE00\"\nvar total = 1;\n<caret>total + 1;").getRange().getStart().getCharacter()).isZero();
    }

    @Test
    void theEndOfAName_isStillTheName() {
        assertThat(codeAt("var total = 1; total<caret> + 1;")).isEqualTo("int total");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"var a =<caret>  1;", "va<caret>r a = 1;", "nothing<caret>Known + 1;", "\"te<caret>xt\".length();", "// com<caret>ment"})
    void nothingToSay(String text) {
        assertThat(hoverAt(text)).isNull();
    }

    @Test
    void emptyDocument() {
        assertThat(hoverAt("<caret>")).isNull();
        assertThat(List.of(")<caret>", "class {<caret>", "a.<caret>")).allSatisfy(text -> assertThat(hoverAt(text)).isNull());
    }
}
