package org.mvel3.completion;

import java.util.Comparator;
import java.util.List;

import org.eclipse.lsp4j.CompletionItem;
import org.eclipse.lsp4j.CompletionItemKind;
import org.eclipse.lsp4j.InsertTextFormat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mvel3.completion.CompletionFixture.inClinic;
import static org.mvel3.completion.CompletionFixture.itemsAt;

/** The order in which an editor shows the items, and the items that bring a whole statement. */
class OrderAndSnippetsTest {

    /** As the editor sorts them before anything of the name is typed. */
    private static List<String> shownAt(String text) {
        return itemsAt(text).stream()
                .sorted(Comparator.comparing(item -> item.getSortText() == null ? item.getLabel() : item.getSortText()))
                .map(CompletionItem::getLabel).toList();
    }

    @Test
    void propertiesComeFirst_andTheMethodsOfObjectLast() {
        List<String> shown = shownAt(inClinic("patient.<caret>"));

        assertThat(shown).containsSubsequence("address", "age", "name", "getAddress", "getName", "setName", "equals", "wait");
        assertThat(shown.subList(shown.indexOf("equals"), shown.size()))
                .containsExactly("equals", "getClass", "hashCode", "notify", "notifyAll", "toString", "wait");
    }

    @Test
    void theRestIsInAlphabeticalOrder() {
        List<String> shown = shownAt(inClinic("waiting.<caret>"));

        assertThat(shown).containsSubsequence("empty", "add", "addAll", "size", "stream", "toString");
    }

    private static List<CompletionItem> snippetsAt(String text) {
        return itemsAt(text).stream().filter(item -> item.getInsertTextFormat() == InsertTextFormat.Snippet).toList();
    }

    @ParameterizedTest
    @ValueSource(strings = {"<caret>", "mod<caret>", "wi<caret>"})
    void aStatement_canBeABlockSnippet(String statement) {
        assertThat(snippetsAt(inClinic(statement))).extracting(CompletionItem::getInsertText)
                .containsExactlyInAnyOrder(
                        "modify (${1:target}) {\n\t$0\n}",
                        "with (${1:target}) {\n\t$0\n}",
                        "match (${1:target}) {\n\t{${2:field}: ${3:value}}$0\n}");
        assertThat(snippetsAt(inClinic(statement))).allSatisfy(item -> {
            assertThat(item.getKind()).isEqualTo(CompletionItemKind.Snippet);
            assertThat(item.getLabel()).startsWith(item.getFilterText());
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"var x = <caret>;", "patient.<caret>", "mod<caret> (patient) { age = 3; }", "modify (<caret>) { }"})
    void elsewhereNoSnippetIsOffered(String statement) {
        assertThat(snippetsAt(inClinic(statement))).isEmpty();
    }
}
