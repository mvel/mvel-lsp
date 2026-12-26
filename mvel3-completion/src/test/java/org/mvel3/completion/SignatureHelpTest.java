package org.mvel3.completion;

import java.util.List;

import org.eclipse.lsp4j.SignatureHelp;
import org.eclipse.lsp4j.SignatureInformation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mvel3.completion.CompletionFixture.CARET;
import static org.mvel3.completion.CompletionFixture.inClinic;
import static org.mvel3.completion.CompletionFixture.inUnfinishedClinic;
import static org.mvel3.completion.CompletionFixture.positionOf;

/** The parameters that a call takes, while its arguments are typed. */
class SignatureHelpTest {

    private static SignatureHelp helpAt(String textWithCaret) {
        int offset = textWithCaret.indexOf(CARET);
        String text = textWithCaret.replace(CARET, "");
        return new Mvel3CompletionHelper().getSignatureHelp(text, positionOf(text, offset));
    }

    /** The active signature with the types only: {@code substring(int, int) : String}. */
    private static String activeAt(String textWithCaret) {
        SignatureHelp help = helpAt(textWithCaret);
        return help == null ? null : typesOnly(help.getSignatures().get(help.getActiveSignature()));
    }

    private static String typesOnly(SignatureInformation signature) {
        return signature.getLabel().replaceAll("(?<=[\\w>\\].]) \\w+(?=[,)])", "");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "patient.setName(<caret>);              | setName(String) : void       | 0",
            "patient.setName(<caret>                | setName(String) : void       | 0",
            "patient.setName('An<caret>n');         | setName(String) : void       | 0",
            "patient.setName('Ann'<caret>);         | setName(String) : void       | 0",
            "patient.setName(pat<caret>);           | setName(String) : void       | 0",
            "patient.setName(patient.<caret>);      | setName(String) : void       | 0",
            "'abc'.substring(1, <caret>);           | substring(int, int) : String | 1",
            "'abc'.substring(1, 2<caret>);          | substring(int, int) : String | 1",
            "new Person('Ann', <caret>);            | Person(String, int)          | 1",
            "new Person('Ann', 1, <caret>);         | Person(String, int, Address) | 2",
            "patient?.setAge(<caret>);              | setAge(int) : void           | 0",
            "with (patient) { setAge(<caret>); }    | setAge(int) : void           | 0",
            "waiting.set(0, <caret>);               | set(int, Person) : Person    | 1",
            "Math.max(1.5, <caret>);                | max(double, double) : double | 1",
            "Math.max(1, <caret>);                  | max(int, int) : int          | 1",
            "treat(patient, <caret>);               | treat(Person, List<Person>, Hospital) : void | 1",
            "patient.setAge(Math.abs(<caret>));     | abs(int) : int               | 0",
            "patient.setAge(Math.abs(1)<caret>);    | setAge(int) : void           | 0",
            "String.format('%s %s', 1, 2, <caret>); | format(String, Object...) : String | 1",
    })
    void inACall(String statement, String signature, int parameter) {
        String text = statement.replace('\'', '"');
        assertThat(activeAt(inClinic(text))).isEqualTo(signature);
        assertThat(helpAt(inClinic(text)).getActiveParameter()).isEqualTo(parameter);
        assertThat(activeAt(inUnfinishedClinic(text))).isEqualTo(signature);
    }

    @Test
    void theArgumentsBehindTheCaretCount() {
        assertThat(activeAt(inClinic("\"abc\".substring(1<caret>, 2);"))).isEqualTo("substring(int, int) : String");
        assertThat(activeAt(inUnfinishedClinic("\"abc\".substring(1<caret>"))).isEqualTo("substring(int) : String");
    }

    @Test
    void allOverloadsAreListed() {
        List<String> signatures = helpAt(inClinic("\"abc\".substring(<caret>")).getSignatures().stream().map(SignatureHelpTest::typesOnly).toList();
        assertThat(signatures).containsExactly("substring(int) : String", "substring(int, int) : String");
    }

    @Test
    void theParametersAreMarkedInTheLabel() {
        SignatureInformation signature = helpAt(inClinic("waiting.set(<caret>")).getSignatures().get(0);
        assertThat(signature.getParameters()).hasSize(2).allSatisfy(parameter ->
                assertThat(signature.getLabel()).contains(parameter.getLabel().getLeft()));
    }

    @Test
    void inAScript() {
        assertThat(activeAt("var names = [\"a\"];\nnames.add(<caret>")).isEqualTo("add(String) : boolean");
    }

    @ParameterizedTest
    @ValueSource(strings = {"<caret>", "patient.<caret>", "patient.getName()<caret>;", "waiting.forEach(p -> { <caret> });", "if (<caret>", "nothingKnown(<caret>"})
    void outsideOfACall(String statement) {
        assertThat(helpAt(inClinic(statement))).isNull();
    }
}
