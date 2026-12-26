package org.mvel3.completion;

import java.util.ArrayList;
import java.util.List;

import org.eclipse.lsp4j.DocumentSymbol;
import org.eclipse.lsp4j.Range;
import org.eclipse.lsp4j.SymbolKind;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** What a document declares, as the outline of the editor shows it. */
class OutlineTest {

    private static List<DocumentSymbol> symbolsOf(String text) {
        List<DocumentSymbol> symbols = new Mvel3Document(text, ProjectClasses.NONE).symbols();
        symbols.forEach(symbol -> checkRanges(symbol, text));
        return symbols;
    }

    /** An editor refuses a symbol whose name is not inside of it. */
    private static void checkRanges(DocumentSymbol symbol, String text) {
        Positions positions = new Positions(text);
        assertThat(offsets(positions, symbol.getSelectionRange())).allSatisfy(offset ->
                assertThat(offset).isBetween(positions.offsetOf(symbol.getRange().getStart()), positions.offsetOf(symbol.getRange().getEnd())));
        List<Integer> name = offsets(positions, symbol.getSelectionRange());
        assertThat(symbol.getName()).startsWith(text.substring(name.get(0), name.get(1)));
        symbol.getChildren().forEach(child -> checkRanges(child, text));
    }

    private static List<Integer> offsets(Positions positions, Range range) {
        return List.of(positions.offsetOf(range.getStart()), positions.offsetOf(range.getEnd()));
    }

    /** One line for each symbol, indented as they are nested. */
    private static List<String> outlineOf(String text) {
        List<String> lines = new ArrayList<>();
        symbolsOf(text).forEach(symbol -> print(symbol, "", lines));
        return lines;
    }

    private static void print(DocumentSymbol symbol, String indent, List<String> lines) {
        lines.add(indent + symbol.getKind() + " " + symbol.getName() + (symbol.getDetail() == null ? "" : " : " + symbol.getDetail()));
        symbol.getChildren().forEach(child -> print(child, indent + "  ", lines));
    }

    @Test
    void aClass() {
        assertThat(outlineOf("""
                package org.clinic;
                import java.util.*;
                @Deprecated
                public class Clinic {
                    private final String name = "a", town;
                    static { }
                    Clinic(String name) { this.name = name; }
                    <T> void treat(List<? extends T> waiting, int... doses) { int local = 1; }
                    enum Level { HIGH, LOW { int f; }; int rank() { return 1; } }
                    record Dose(String drug, int amount) { Dose { } }
                    interface Payer { int MAX = 3; void pay(); default int limit() { return 1; } }
                }
                """)).containsExactly(
                "Class Clinic",
                "  Field name : String",
                "  Field town : String",
                "  Constructor Clinic(String)",
                "  Method treat(List<? extends T>, int...) : void",
                "  Enum Level",
                "    EnumMember HIGH",
                "    EnumMember LOW",
                "      Field f : int",
                "    Method rank() : int",
                "  Struct Dose",
                "    Field drug : String",
                "    Field amount : int",
                "    Constructor Dose",
                "  Interface Payer",
                "    Constant MAX : int",
                "    Method pay() : void",
                "    Method limit() : int");
    }

    @Test
    void aScript_hasTheVariablesOfItsOuterStatements() {
        assertThat(outlineOf("""
                var total = 1;
                List<String> names = [], others = null;
                var (who, age) = ("a", 1);
                var[] doses = [1];
                if (total > 0) { var inner = 1; }
                for (int i = 0; i < 1; i++) { }
                record Dose(int amount) { }
                total
                """)).containsExactly(
                "Variable total", "Variable names : List<String>", "Variable others : List<String>",
                "Variable who", "Variable age", "Variable doses", "Struct Dose", "  Field amount : int");
        assertThat(outlineOf("1 + 2")).isEmpty();
        assertThat(outlineOf("")).isEmpty();
    }

    @Test
    void theRangeIsTheWholeDeclaration() {
        String text = "/* a */ class C {\n  @Deprecated public int f = 1;\n}\n";
        DocumentSymbol type = symbolsOf(text).get(0);
        assertThat(type.getRange()).isEqualTo(new Positions(text).range(8, text.length() - 1));
        assertThat(type.getChildren().get(0).getRange()).isEqualTo(new Positions(text).range(20, 49));
    }

    @Test
    void whileTheUserIsTyping() {
        assertThat(outlineOf("class C { void a() { int x = ; } void b() { } }"))
                .containsExactly("Class C", "  Method a() : void", "  Method b() : void");
        assertThat(outlineOf("class C { void a() { foo. } int f; void b() { } }"))
                .containsExactly("Class C", "  Method a() : void", "  Field f : int", "  Method b() : void");
        assertThat(outlineOf("class C { void a() { } void ")).contains("Class C", "  Method a() : void");
        assertThat(outlineOf("class ")).isEmpty();
        assertThat(outlineOf("class C { enum { A } int ; }")).contains("Class C");
    }

    @Test
    void kinds() {
        assertThat(symbolsOf("@interface Marker { }")).extracting(DocumentSymbol::getKind).containsExactly(SymbolKind.Interface);
    }
}
