package org.mvel3.completion;

import java.util.List;

import org.eclipse.lsp4j.Position;
import org.eclipse.lsp4j.Range;
import org.eclipse.lsp4j.TextEdit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class FormattingTest {

    private static String fmt(String text) {
        return Formatting.reformat(text, 4, true);
    }

    // ---- spacing ------------------------------------------------------------------------------------

    @Test
    void spacesAroundAssignment() {
        assertThat(fmt("x=1;")).isEqualTo("x = 1;");
    }

    @Test
    void spacesAroundArithmetic() {
        assertThat(fmt("x=1+2*3;")).isEqualTo("x = 1 + 2 * 3;");
    }

    @Test
    void spacesAroundComparison() {
        assertThat(fmt("x==1&&y!=2||z>=3")).isEqualTo("x == 1 && y != 2 || z >= 3");
    }

    @Test
    void noSpaceInMethodCall() {
        assertThat(fmt("foo ( x , y );")).isEqualTo("foo(x, y);");
    }

    @Test
    void noSpaceAroundDot() {
        assertThat(fmt("a . b . c()")).isEqualTo("a.b.c()");
    }

    @Test
    void noSpaceInArrayAccess() {
        assertThat(fmt("arr [ 0 ]")).isEqualTo("arr[0]");
    }

    @Test
    void spaceAfterComma() {
        assertThat(fmt("foo(a,b,c)")).isEqualTo("foo(a, b, c)");
    }

    // ---- blocks -------------------------------------------------------------------------------------

    @Test
    void ifBlock() {
        assertThat(fmt("if(x>1){y=2;}")).isEqualTo("if (x > 1) {\n    y = 2;\n}");
    }

    @Test
    void elseBlock() {
        assertThat(fmt("if(a){x=1;}else{x=2;}")).isEqualTo(
                "if (a) {\n    x = 1;\n} else {\n    x = 2;\n}");
    }

    @Test
    void nestedBlocks() {
        assertThat(fmt("if(a){if(b){c=1;}}")).isEqualTo(
                "if (a) {\n    if (b) {\n        c = 1;\n    }\n}");
    }

    @Test
    void tryCatchFinally() {
        assertThat(fmt("try{x=1;}catch(Exception e){y=2;}finally{z=3;}")).isEqualTo(
                "try {\n    x = 1;\n} catch (Exception e) {\n    y = 2;\n} finally {\n    z = 3;\n}");
    }

    @Test
    void doWhile() {
        assertThat(fmt("do{x=1;}while(y);")).isEqualTo(
                "do {\n    x = 1;\n} while (y);");
    }

    // ---- loops --------------------------------------------------------------------------------------

    @Test
    void forLoop() {
        assertThat(fmt("for(int i=0;i<10;i++){x=i;}")).isEqualTo(
                "for (int i = 0; i < 10; i++) {\n    x = i;\n}");
    }

    @Test
    void forEach() {
        assertThat(fmt("for(var x:list){x.foo();}")).isEqualTo(
                "for (var x : list) {\n    x.foo();\n}");
    }

    // ---- MVEL-specific ------------------------------------------------------------------------------

    @Test
    void modifyBlock() {
        assertThat(fmt("modify(patient){age=3;}")).isEqualTo(
                "modify (patient) {\n    age = 3;\n}");
    }

    @Test
    void mvelListLiteral() {
        assertThat(fmt("var x=[1,2,3];")).isEqualTo("var x = [1, 2, 3];");
    }

    @Test
    void nullSafeAccess() {
        assertThat(fmt("x?.foo()")).isEqualTo("x?.foo()");
    }

    @Test
    void nonNullAccess() {
        assertThat(fmt("x!.foo()")).isEqualTo("x!.foo()");
    }

    @Test
    void lambda() {
        assertThat(fmt("list.map(x->x+1)")).isEqualTo("list.map(x -> x + 1)");
    }

    @Test
    void typeCastHash() {
        assertThat(fmt("it#Person#.name")).isEqualTo("it#Person#.name");
    }

    @Test
    void elvisOperator() {
        assertThat(fmt("x?:y")).isEqualTo("x ?: y");
    }

    // ---- declarations -------------------------------------------------------------------------------

    @Test
    void classDeclaration() {
        assertThat(fmt("class A{int x;void foo(){y=1;}}")).isEqualTo(
                "class A {\n    int x;\n    void foo() {\n        y = 1;\n    }\n}");
    }

    @Test
    void multipleStatements() {
        assertThat(fmt("x=1;y=2;z=3;")).isEqualTo("x = 1;\ny = 2;\nz = 3;");
    }

    @Test
    void importStatements() {
        assertThat(fmt("import java.util.List;import java.util.Map;")).isEqualTo(
                "import java.util.List;\nimport java.util.Map;");
    }

    // ---- comments -----------------------------------------------------------------------------------

    @Test
    void inlineLineComment() {
        assertThat(fmt("x=1;// comment\ny=2;")).isEqualTo("x = 1; // comment\ny = 2;");
    }

    @Test
    void standaloneLineComment() {
        assertThat(fmt("// comment\nx=1;")).isEqualTo("// comment\nx = 1;");
    }

    @Test
    void inlineBlockComment() {
        assertThat(fmt("int/* type */x=1;")).isEqualTo("int /* type */ x = 1;");
    }

    // ---- edge cases ---------------------------------------------------------------------------------

    @Test
    void emptyText() {
        assertThat(fmt("")).isEqualTo("");
    }

    @Test
    void whitespaceOnly() {
        assertThat(fmt("   \n  \n")).isEqualTo("   \n  \n");
    }

    @Test
    void trailingNewlinePreserved() {
        assertThat(fmt("x=1;\n")).isEqualTo("x = 1;\n");
    }

    @Test
    void trailingNewlineNotAdded() {
        assertThat(fmt("x=1;")).isEqualTo("x = 1;");
    }

    @Test
    void alreadyFormatted() {
        String text = "if (a) {\n    x = 1;\n}";
        assertThat(Formatting.format(text, 4, true)).isEmpty();
    }

    // ---- indentation options ------------------------------------------------------------------------

    @Test
    void tabIndentation() {
        assertThat(Formatting.reformat("if(a){x=1;}", 1, false)).isEqualTo(
                "if (a) {\n\tx = 1;\n}");
    }

    @Test
    void twoSpaceIndentation() {
        assertThat(Formatting.reformat("if(a){x=1;}", 2, true)).isEqualTo(
                "if (a) {\n  x = 1;\n}");
    }

    // ---- TextEdit API -------------------------------------------------------------------------------

    @Test
    void formatReturnsEdits() {
        List<TextEdit> edits = Formatting.format("x=1;", 4, true);
        assertThat(edits).hasSize(1);
        assertThat(edits.get(0).getNewText()).isEqualTo("x = 1;");
    }

    @Test
    void rangeFormattingReturnsSameAsFullFormat() {
        String text = "x=1;\ny=2;";
        assertThat(Formatting.formatRange(text, new Range(new Position(0, 0), new Position(0, 4)), 4, true))
                .isEqualTo(Formatting.format(text, 4, true));
    }
}
