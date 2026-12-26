package org.mvel3.completion;

import java.util.List;

import org.eclipse.lsp4j.Diagnostic;
import org.eclipse.lsp4j.DiagnosticSeverity;
import org.eclipse.lsp4j.Position;
import org.eclipse.lsp4j.Range;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mvel3.completion.CompletionFixture.inClinic;

/** The syntax errors of a document: where the editor underlines, and what it says. */
class SyntaxErrorsTest {

    private static List<Diagnostic> errorsOf(String text) {
        return SyntaxErrors.of(text);
    }

    private static List<String> messagesOf(String text) {
        return errorsOf(text).stream().map(diagnostic -> diagnostic.getMessage()).toList();
    }

    private static Range range(int startLine, int startCharacter, int endLine, int endCharacter) {
        return new Range(new Position(startLine, startCharacter), new Position(endLine, endCharacter));
    }

    // ---- documents without an error -------------------------------------------------------------

    @ParameterizedTest
    @MethodSource("org.mvel3.completion.NewSyntaxResilienceTest#statements")
    void noErrorIn(String statement) {
        assertThat(errorsOf(inClinic(statement))).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("org.mvel3.completion.NewSyntaxResilienceTest#statements")
    void noErrorInAScriptOf(String statement) {
        assertThat(errorsOf(statement)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "  \n\n",
            "// nothing here yet\n",
            "/* nothing here yet */",
            "patient.age > 18",
            "{ var a = 1; }",
            "package org.clinic;",
            "import java.util.List;",
    })
    void noErrorIn_aDocumentOfTheSmallestKind(String text) {
        assertThat(errorsOf(text)).isEmpty();
    }

    // ---- where and what -------------------------------------------------------------------------

    @Test
    void missingSemicolon_isMarkedWhereItBelongs() {
        // not on the next line, where the parser notices it
        List<Diagnostic> errors = errorsOf("var age = 41\nvar name = \"Ann\";\n");

        assertThat(errors).singleElement().satisfies(error -> {
            assertThat(error.getMessage()).isEqualTo("Missing ';'");
            assertThat(error.getRange()).isEqualTo(range(0, 11, 0, 12));
            assertThat(error.getSeverity()).isEqualTo(DiagnosticSeverity.Error);
            assertThat(error.getSource()).isEqualTo("mvel");
        });
    }

    @Test
    void missingSemicolon_atTheEndOfABlock() {
        assertThat(messagesOf(inClinic("var age = 41"))).containsExactly("Missing ';'");
    }

    @ParameterizedTest
    @ValueSource(strings = {"age = 41\nheight = 180;", "admit(patient)\nnotify(ward)\nclose();"})
    void nextLineReadAsAnOperatorOrAUnit_isAWarning(String text) {
        // MVEL accepts it: '41 height' is a quantity, 'admit(patient) notify(ward) close()' an operator
        assertThat(errorsOf(text)).first().satisfies(error -> {
            assertThat(error.getMessage()).startsWith("Is a ';' missing?");
            assertThat(error.getSeverity()).isEqualTo(DiagnosticSeverity.Warning);
            assertThat(error.getRange().getStart().getLine()).isZero();
        });
    }

    @Test
    void definedOperatorAtTheStartOfALine_isNoMistake() {
        assertThat(errorsOf("var known = names\n    contains name;")).isEmpty();
    }

    @Test
    void errorInABody_isNotBlamedOnTheParameters() {
        assertThat(errorsOf(inClinic("if (patient.age > 3 { waiting.clear(); }")))
                .allSatisfy(error -> assertThat(error.getRange().getStart().getLine()).isGreaterThan(7));
    }

    @Test
    void errorInTheParameters_isReported() {
        assertThat(errorsOf("class Clinic {\n    void treat(int, String name) {\n        foo bar;\n    }\n}")).first()
                .satisfies(error -> assertThat(error.getRange()).isEqualTo(range(1, 18, 1, 19)));
    }

    @Test
    void missingClosingParenthesis() {
        assertThat(messagesOf(inClinic("if (patient.age > 3 { waiting.clear(); }"))).first().asString().contains("')'");
    }

    @Test
    void unexpectedToken_isUnderlinedAsAWhole() {
        List<Diagnostic> errors = errorsOf("var class = 1;");

        assertThat(errors).first().satisfies(error -> {
            assertThat(error.getMessage()).startsWith("Unexpected 'class'");
            assertThat(error.getRange()).isEqualTo(range(0, 4, 0, 9));
        });
    }

    @Test
    void unfinishedMemberAccess() {
        assertThat(errorsOf(inClinic("patient.;"))).first().satisfies(error -> {
            assertThat(error.getMessage()).startsWith("Unexpected ';'");
            assertThat(error.getRange()).isEqualTo(range(8, 16, 8, 17));
        });
    }

    @Test
    void unclosedString() {
        assertThat(errorsOf("var name = \"Ann;\nvar age = 41;")).first().satisfies(error -> {
            assertThat(error.getMessage()).isEqualTo("The string is not closed");
            assertThat(error.getRange()).isEqualTo(range(0, 11, 0, 16));
        });
    }

    @Test
    void unclosedComment() {
        assertThat(errorsOf("var age = 41;\n/* the rest\nvar name = 1;")).singleElement().satisfies(error -> {
            assertThat(error.getMessage()).isEqualTo("The comment is not closed");
            assertThat(error.getRange()).isEqualTo(range(1, 0, 1, 2));
        });
    }

    @Test
    void unknownCharacter() {
        assertThat(errorsOf("var age = 41 \\ 2;")).first().satisfies(error -> {
            assertThat(error.getMessage()).isEqualTo("Unexpected character '\\'");
            assertThat(error.getRange()).isEqualTo(range(0, 13, 0, 14));
        });
    }

    @Test
    void missingBraceAtTheEnd_isMarkedOnTheLastToken() {
        assertThat(errorsOf("class Clinic {\n    int beds;\n\n")).singleElement().satisfies(error -> {
            assertThat(error.getMessage()).startsWith("Unexpected end of the document");
            assertThat(error.getRange()).isEqualTo(range(1, 12, 1, 13));
        });
    }

    @Test
    void positionsCountAsTheEditorDoes() {
        // the emoji is one character for ANTLR and two for the editor
        assertThat(errorsOf("var a = \"\uD83D\uDE00\" class;")).first().satisfies(error ->
                assertThat(error.getRange()).isEqualTo(range(0, 13, 0, 18)));
    }

    @Test
    void messagesDoNotListTheWholeGrammar() {
        assertThat(messagesOf(inClinic("var age = ;\n if () { }\n for (;;"))).isNotEmpty()
                .allSatisfy(message -> assertThat(message).hasSizeLessThan(80).doesNotContain("{'", "<EOF>", "IDENTIFIER"));
    }

    @Test
    void aLineIsReportedOnce() {
        List<Diagnostic> errors = errorsOf(inClinic("var = = = 4 class ) ];"));
        assertThat(errors.stream().map(error -> error.getRange().getStart().getLine()).toList()).doesNotHaveDuplicates();
    }
}
