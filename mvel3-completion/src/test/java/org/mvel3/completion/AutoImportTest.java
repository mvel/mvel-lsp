package org.mvel3.completion;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.eclipse.lsp4j.CompletionItem;
import org.eclipse.lsp4j.CompletionItemKind;
import org.eclipse.lsp4j.CompletionList;
import org.eclipse.lsp4j.TextEdit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mvel3.completion.CompletionFixture.CARET;
import static org.mvel3.completion.CompletionFixture.inClinic;
import static org.mvel3.completion.CompletionFixture.itemsAt;
import static org.mvel3.completion.CompletionFixture.labelsAt;
import static org.mvel3.completion.CompletionFixture.positionOf;

/** Types that the document does not import yet: they are offered, and accepting one imports it. */
class AutoImportTest {

    private static List<CompletionItem> itemsFor(String type, String textWithCaret) {
        return itemsAt(textWithCaret).stream().filter(item -> type.equals(item.getDetail())).toList();
    }

    private static CompletionItem itemFor(String type, String textWithCaret) {
        List<CompletionItem> items = itemsFor(type, textWithCaret);
        assertThat(items).as(type).hasSize(1);
        return items.get(0);
    }

    /** The document after the item was accepted. */
    static String accepted(CompletionItem item, String textWithCaret) {
        int caret = textWithCaret.indexOf(CARET);
        String text = textWithCaret.replace(CARET, "");
        int start = caret;
        while (start > 0 && Character.isJavaIdentifierPart(text.charAt(start - 1))) {
            start--;
        }
        String result = text.substring(0, start) + item.getInsertText() + text.substring(caret);
        if (item.getAdditionalTextEdits() != null) {
            for (TextEdit edit : item.getAdditionalTextEdits()) {
                assertThat(edit.getRange().getStart()).isEqualTo(edit.getRange().getEnd());
                int offset = new Positions(text).offsetOf(edit.getRange().getStart());
                assertThat(offset).isLessThanOrEqualTo(start);
                result = result.substring(0, offset) + edit.getNewText() + result.substring(offset);
            }
        }
        return result;
    }

    @Test
    void afterTheLastImport() {
        String text = "package a;\n\nimport java.util.List;\nimport java.util.Map;\n\nclass C { void m() { LocalDa<caret> } }";
        CompletionItem item = itemFor("java.time.LocalDate", text);
        assertThat(item.getLabel()).isEqualTo("LocalDate");
        assertThat(item.getKind()).isEqualTo(CompletionItemKind.Class);
        assertThat(accepted(item, text)).isEqualTo(
                "package a;\n\nimport java.util.List;\nimport java.util.Map;\nimport java.time.LocalDate;\n\nclass C { void m() { LocalDate } }");
    }

    @Test
    void afterThePackage() {
        String text = "package a;\n\nclass C { LocalDa<caret> }";
        assertThat(accepted(itemFor("java.time.LocalDate", text), text)).isEqualTo("package a;\n\nimport java.time.LocalDate;\n\nclass C { LocalDate }");
    }

    @Test
    void atTheTop() {
        String text = "// a clinic\nclass C { LocalDa<caret> }";
        assertThat(accepted(itemFor("java.time.LocalDate", text), text)).isEqualTo("import java.time.LocalDate;\n\n// a clinic\nclass C { LocalDate }");
    }

    @Test
    void aScriptHasNoImports_soTheNameIsQualified() {
        String text = "var today = LocalDa<caret>";
        CompletionItem item = itemFor("java.time.LocalDate", text);
        assertThat(accepted(item, text)).isEqualTo("var today = java.time.LocalDate");
        assertThat(item.getFilterText()).isEqualTo("LocalDate");
    }

    @Test
    void aTypeThatNeedsNoImport() {
        assertThat(itemFor("java.lang.StringBuilder", inClinic("StringBui<caret>")).getAdditionalTextEdits()).isNull();
        String onDemand = "import java.time.*;\nclass C { LocalDa<caret> }";
        assertThat(itemFor("java.time.LocalDate", onDemand).getAdditionalTextEdits()).isNull();
        // it is there already, once
        assertThat(itemsFor("java.util.List", inClinic("Lis<caret>"))).singleElement()
                .satisfies(item -> assertThat(item.getAdditionalTextEdits()).isNull());
    }

    @Test
    void aTypeWhoseNameIsTaken_isQualified() {
        String imported = "import java.util.Date;\nclass C { Dat<caret> }";
        assertThat(accepted(itemFor("java.sql.Date", imported), imported)).isEqualTo("import java.util.Date;\nclass C { java.sql.Date }");
        String declared = "class Optional { Option<caret> }";
        assertThat(accepted(itemFor("java.util.Optional", declared), declared)).isEqualTo("class Optional { java.util.Optional }");
    }

    @Test
    void whereATypeCanStand_andNowhereElse() {
        assertThat(itemsFor("java.time.LocalDate", inClinic("new LocalDa<caret>"))).hasSize(1);
        assertThat(itemsFor("java.time.LocalDate", inClinic("patient#LocalDa<caret>#"))).hasSize(1);
        assertThat(itemsFor("java.time.LocalDate", inClinic("patient.LocalDa<caret>"))).isEmpty();
        assertThat(itemsFor("java.time.LocalDate", inClinic("// LocalDa<caret>"))).isEmpty();
    }

    @Test
    void byItsCapitals() {
        assertThat(itemsFor("java.time.LocalDate", inClinic("new LoDa<caret>"))).hasSize(1);
        assertThat(itemsFor("java.util.concurrent.ConcurrentHashMap", inClinic("new CHM<caret>"))).hasSize(1);
    }

    @Test
    void onlyWhatIsPublic() {
        // java.util.ImmutableCollections is in the package, but nobody else can use it
        assertThat(itemsFor("java.util.ImmutableCollections", inClinic("new ImmutableColl<caret>"))).isEmpty();
        assertThat(itemsAt(inClinic("new Unsaf<caret>")).stream().map(CompletionItem::getDetail)).doesNotContain("jdk.internal.misc.Unsafe");
    }

    @Test
    void theEditorAsksAgain_whileThereIsTooLittleToGoBy() {
        assertThat(listAt("L<caret>").isIncomplete()).isTrue();
        assertThat(listAt("LocalDa<caret>").isIncomplete()).isFalse();
        assertThat(listAt("patient.<caret>").isIncomplete()).isFalse();
    }

    private static CompletionList listAt(String statement) {
        String text = inClinic(statement);
        return new Mvel3CompletionHelper().getCompletion(text.replace(CARET, ""), positionOf(text, text.indexOf(CARET)));
    }

    @Test
    void theyComeAfterWhatIsThereAlready() {
        List<CompletionItem> items = itemsAt(inClinic("Hos<caret>"));
        CompletionItem imported = items.stream().filter(item -> "org.mvel3.domain.Hospital".equals(item.getDetail())).findFirst().orElseThrow();
        assertThat(items.stream().filter(item -> item.getAdditionalTextEdits() != null))
                .allSatisfy(item -> assertThat(item.getSortText()).isGreaterThan(imported.getLabel()));
    }

    @Test
    void ofTheProject(@TempDir Path folder) throws IOException {
        Path file = folder.resolve("org/pharmacy/Dosage.java");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "package org.pharmacy; public class Dosage { }");
        Mvel3CompletionHelper helper = new Mvel3CompletionHelper(new ProjectClasses(List.of(folder), List.of()));

        assertThat(itemsAt(helper, "class C { Dosa<caret> }")).anySatisfy(item -> {
            assertThat(item.getDetail()).isEqualTo("org.pharmacy.Dosage");
            assertThat(item.getAdditionalTextEdits().get(0).getNewText()).isEqualTo("import org.pharmacy.Dosage;\n\n");
        });
        // in the same package it can be used as it is
        assertThat(itemsAt(helper, "package org.pharmacy; class C { Dosa<caret> }")).anySatisfy(item -> {
            assertThat(item.getDetail()).isEqualTo("org.pharmacy.Dosage");
            assertThat(item.getAdditionalTextEdits()).isNull();
        });
        assertThat(labelsAt(helper, "import org.<caret>;\nclass C { }")).contains("pharmacy");
        assertThat(labelsAt(helper, "import org.pharmacy.<caret>;\nclass C { }")).containsExactly("Dosage", "*");
    }

    @Test
    void inAnImport() {
        assertThat(labelsAt("import java.<caret>\nclass C { }")).contains("util", "time", "math").doesNotContain("List");
        assertThat(labelsAt("import java.util.<caret>")).contains("List", "concurrent", "*");
        assertThat(labelsAt("import java.util.Li<caret>;\nclass C { }")).contains("List");
        assertThat(labelsAt("import static java.util.Map.<caret>")).contains("Entry", "of");
        assertThat(labelsAt("import <caret>\nclass C { }")).contains("java", "static");
        assertThat(labelsAt("import static java.lang.<caret>;")).contains("Math");
        assertThat(labelsAt("import static java.lang.Math.<caret>;")).contains("max", "PI", "*");
    }
}
