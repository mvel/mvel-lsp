package org.mvel3.completion;

import java.util.Comparator;
import java.util.List;

import org.eclipse.lsp4j.PrepareRenameResult;
import org.eclipse.lsp4j.TextEdit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mvel3.completion.CompletionFixture.CARET;
import static org.mvel3.completion.CompletionFixture.positionOf;

/** Renaming what is declared in the document. A rename that could change the meaning is refused. */
class RenameTest {

    private static String renamed(String textWithCaret, String newName) {
        String text = textWithCaret.replace(CARET, "");
        List<TextEdit> edits = new Mvel3Document(text, ProjectClasses.NONE)
                .rename(positionOf(text, textWithCaret.indexOf(CARET)), newName);
        Positions positions = new Positions(text);
        StringBuilder result = new StringBuilder(text);
        edits.stream().sorted(Comparator.comparing((TextEdit edit) -> positions.offsetOf(edit.getRange().getStart())).reversed())
                .forEach(edit -> result.replace(positions.offsetOf(edit.getRange().getStart()),
                        positions.offsetOf(edit.getRange().getEnd()), edit.getNewText()));
        return result.toString();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "var a<caret> = 1; a + a;                              | var x = 1; x + x;",
            "var a = 1; { a = a<caret> + 1; }                      | var x = 1; { x = x + 1; }",
            "var a = \"a\"; // a\\na<caret>.length();              | var x = \"a\"; // a\\nx.length();",
            "var (a, b) = (1, 2); a<caret> + b;                    | var (x, b) = (1, 2); x + b;",
            "[1].forEach(a<caret> -> a + 1); var a = 1;            | [1].forEach(x -> x + 1); var a = 1;",
            "for (var a<caret> : [1]) { a; } var a = 2; a;         | for (var x : [1]) { x; } var a = 2; a;",
            "class C { int a; int m(int a<caret>) { return a + this.a; } }     | class C { int a; int m(int x) { return x + this.a; } }",
            "class C { int a<caret>; int m(int a) { return a + this.a; } }     | class C { int x; int m(int a) { return a + this.x; } }",
            "class C { void a<caret>() { a(); this.a(); } void a(int i) { } }  | class C { void x() { x(); this.x(); } void a(int i) { } }",
            "class A<caret> { A() { } A(int i) { this(); } Object o = new A(); static A a; }  | class x { x() { } x(int i) { this(); } Object o = new x(); static x a; }",
            "class A { A<caret>() { } Object o = new A(); }        | class x { x() { } Object o = new x(); }",
            "class C { enum L { A, B } Object o = L.A<caret>; }    | class C { enum L { x, B } Object o = L.x; }",
            "class C { enum L { A, B } int m(L l) { return switch (l) { case A<caret> -> 1; default -> 2; }; } } | class C { enum L { x, B } int m(L l) { return switch (l) { case x -> 1; default -> 2; }; } }",
            "class C { record R(int a) { } int m(R r) { return r.a<caret>() + r.a; } }  | class C { record R(int x) { } int m(R r) { return r.x() + r.x; } }",
            "interface I { void a(); } class C implements I { public void a<caret>() { } void m(I i) { i.a(); } } | interface I { void x(); } class C implements I { public void x() { } void m(I i) { i.x(); } }",
    })
    void everyUse(String before, String after) {
        assertThat(renamed(before.replace("\\n", "\n"), "x")).isEqualTo(after.replace("\\n", "\n"));
    }

    @Test
    void theEditorAsksFirst() {
        String text = "var total = 1; total.length();";
        Mvel3Document document = new Mvel3Document(text, ProjectClasses.NONE);
        PrepareRenameResult result = document.prepareRename(positionOf(text, 17));
        assertThat(result.getPlaceholder()).isEqualTo("total");
        assertThat(result.getRange()).isEqualTo(new Positions(text).range(15, 20));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "var a = 1; 1 +<caret> a;                              | There is no name",
            "\"a\".len<caret>gth();                                | not declared in this document",
            "St<caret>ring a = null;                               | not declared in this document",
            "unkno<caret>wn + 1;                                   | not known",
            "var a<caret> = ; a + 1;                               | syntax error",
            "class C { public String to<caret>String() { return null; } } | overrides",
            // as a property, a getter has another name
            "class P { int getA<caret>() { return 1; } } class C { int m(P p) { return p.a; } }  | property",
            "class P { private int a<caret>; int getA() { return a; } } class C { int m(P p) { return p.a; } }  | property",
            // it could be the one that is renamed
            "class P { int a<caret>; } class C { int m(Unknown u) { return u.a; } }  | not known",
    })
    void whatCannotBeRenamed(String textWithCaret, String reason) {
        assertThatThrownBy(() -> renamed(textWithCaret, "x")).isInstanceOf(RenameException.class).hasMessageContaining(reason);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "var a<caret> = 1;                           | 1x     | not a name",
            "var a<caret> = 1;                           | class  | not a name",
            "var a<caret> = 1;                           | a b    | not a name",
            "var a<caret> = 1;                           | ``     | not a name",
            "var a<caret> = 1; var x = 2;                | x      | 'x'",
            "var x = 1; { var a<caret> = 2; x; }         | x      | 'x'",
            "var a<caret> = 1; { var x = 2; }            | x      | 'x'",
            "class C { int x; int m(int a<caret>) { return a + x; } }          | x | 'x'",
            "class C { int a<caret>; int m(int x) { return a + x; } }          | x | 'x'",
            "class C { int a<caret>; int x; }                                  | x | 'x'",
            "class C { void a<caret>(int i) { } void x(int i) { } }            | x | 'x'",
            "class C { enum L { A<caret>, B } }                                | B | 'B'",
            "class A<caret> { } class B { }                                    | B | 'B'",
            "import java.util.List; class A<caret> { List l; }                 | List | 'List'",
    })
    void whatItCannotBeCalled(String textWithCaret, String newName, String reason) {
        assertThatThrownBy(() -> renamed(textWithCaret, newName)).isInstanceOf(RenameException.class).hasMessageContaining(reason);
    }

    @Test
    void aNameThatIsUsedElsewhereIsFree() {
        assertThat(renamed("{ var x = 1; } { var a<caret> = 2; a; }", "x")).isEqualTo("{ var x = 1; } { var x = 2; x; }");
        assertThat(renamed("class C { void a<caret>(int i) { } void x() { } }", "x")).isEqualTo("class C { void x(int i) { } void x() { } }");
        assertThat(renamed("var a<caret> = 1; a;", "a")).isEqualTo("var a = 1; a;");
    }
}
