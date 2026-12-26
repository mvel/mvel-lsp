package org.mvel3.lsp.server;

import java.util.ArrayList;
import java.util.List;

import org.eclipse.lsp4j.CompletionItem;
import org.eclipse.lsp4j.CompletionOptions;
import org.eclipse.lsp4j.CompletionParams;
import org.eclipse.lsp4j.InitializeParams;
import org.eclipse.lsp4j.MessageParams;
import org.eclipse.lsp4j.Position;
import org.eclipse.lsp4j.TextDocumentIdentifier;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mvel3.completion.Mvel3CompletionHelper.completionItemStrings;
import static org.mvel3.lsp.server.TestHelperMethods.getMvel3LspDocumentService;
import static org.mvel3.lsp.server.TestHelperMethods.getMvel3LspServerForDocument;

/**
 * The MVEL 3 syntax that Java does not have, asked for through the server as an editor does:
 * the document is opened, then completion is requested at a position.
 */
class Mvel3LanguageCompletionTest {

    private static final String CARET = "<caret>";

    /** The labels that the server offers where the text has {@code <caret>}. */
    private static List<String> labelsAt(String textWithCaret) {
        int offset = textWithCaret.indexOf(CARET);
        assertThat(offset).as("the text has a <caret>").isNotNegative();
        String text = textWithCaret.substring(0, offset) + textWithCaret.substring(offset + CARET.length());
        String before = text.substring(0, offset);
        int line = (int) before.chars().filter(c -> c == '\n').count();
        int character = offset - (before.lastIndexOf('\n') + 1);

        Mvel3LspDocumentService service = getMvel3LspDocumentService(text);
        CompletionParams params = new CompletionParams();
        params.setTextDocument(new TextDocumentIdentifier("myDocument"));
        params.setPosition(new Position(line, character));
        List<CompletionItem> items = service.getCompletionItems(params);
        return completionItemStrings(items);
    }

    private static String inWork(String statements) {
        return """
                import java.util.List;
                import java.math.BigDecimal;

                public class Foo {
                    public void work(BigDecimal price, List<String> names) {
                        %s
                    }
                }
                """.formatted(statements);
    }

    @Test
    void capabilities_completionIsTriggeredByMemberAndCastCharacters() throws Exception {
        CompletionOptions completion = new Mvel3LspServer().initialize(new InitializeParams()).get()
                .getCapabilities().getCompletionProvider();
        // '.' also ends '?.' and '!.'; '#' starts an inline cast
        assertThat(completion.getTriggerCharacters()).containsExactlyInAnyOrder(".", "#");
    }

    @Test
    void namesInScope_areOffered() {
        assertThat(labelsAt(inWork("var total = price; <caret>"))).contains("total", "price", "names", "work");
    }

    @Test
    void namesInAScript_areOffered() {
        assertThat(labelsAt("var (who, age) = (\"Ann\", 41);\n<caret>")).contains("who", "age");
    }

    @Test
    void nullSafeNavigation_offersMembers() {
        assertThat(labelsAt(inWork("var scale = price?.<caret>"))).contains("scale", "setScale", "precision");
    }

    @Test
    void nonNullAssertion_offersMembers() {
        assertThat(labelsAt(inWork("var scale = price!.<caret>"))).contains("scale", "setScale", "precision");
    }

    @Test
    void elvis_offersMembersOfTheResult() {
        assertThat(labelsAt(inWork("var first = names[0] ?: \"none\";\n        first.<caret>")))
                .contains("length", "toUpperCase");
    }

    @Test
    void listLiteral_offersListMembers() {
        assertThat(labelsAt(inWork("var codes = [\"a\", \"b\"];\n        codes.<caret>"))).contains("add", "size", "stream");
    }

    @Test
    void mapLiteral_offersMapMembers() {
        assertThat(labelsAt(inWork("var ages = [\"ann\": 41];\n        ages.<caret>"))).contains("put", "keySet", "entrySet");
    }

    @Test
    void tuple_offersItsElements() {
        assertThat(labelsAt(inWork("var pair = (\"ann\", 41);\n        pair.<caret>"))).contains("a", "b");
    }

    @Test
    void range_offersRangeMembers() {
        assertThat(labelsAt(inWork("var doses = 1..10;\n        doses.<caret>"))).contains("contains", "begin", "end");
    }

    @Test
    void inlineCast_offersTypes() {
        assertThat(labelsAt(inWork("names#<caret>"))).contains("List", "BigDecimal", "String");
    }

    @Test
    void statementStart_offersMvelStatements() {
        // 'foreach' is a word of the lexer that no statement of the grammar uses
        assertThat(labelsAt(inWork("<caret>"))).contains("modify", "with", "var", "for").doesNotContain("foreach");
    }

    @Test
    void afterAValue_offersNamedOperators() {
        assertThat(labelsAt(inWork("var known = names[0] <caret>")))
                .contains("in", "contains", "matches", "soundslike", "strsim", "instanceof");
    }

    @Test
    void modifyBlock_offersPropertiesOfTheTarget() {
        assertThat(labelsAt("""
                import java.util.Date;

                public class Foo {
                    public void work(Date due) {
                        modify (due) { <caret> }
                    }
                }
                """)).contains("time", "hours");
    }

    @Test
    void scriptDocument_offersStatementsAndMembers() {
        assertThat(labelsAt("var names = [\"ann\", \"bob\"];\n<caret>")).contains("modify", "with", "var", "return");
        assertThat(labelsAt("var names = [\"ann\", \"bob\"];\nnames.<caret>")).contains("add", "size");
    }

    @Test
    void commentsAndStrings_offerNothing() {
        assertThat(labelsAt(inWork("// price.<caret>"))).isEmpty();
        assertThat(labelsAt(inWork("var text = \"price.<caret>\";"))).isEmpty();
    }

    @Test
    void completion_showsNoMessageToTheUser() {
        // completion is asked for at every dot: a message per request would bury the editor in pop-ups
        List<MessageParams> shown = new ArrayList<>();
        Mvel3LspDocumentService service = getMvel3LspServerForDocument(inWork("price."), shown).getTextDocumentService();
        CompletionParams params = new CompletionParams();
        params.setTextDocument(new TextDocumentIdentifier("myDocument"));
        params.setPosition(new Position(5, 14));

        assertThat(completionItemStrings(service.getCompletionItems(params))).contains("scale");
        assertThat(shown).isEmpty();
    }
}
