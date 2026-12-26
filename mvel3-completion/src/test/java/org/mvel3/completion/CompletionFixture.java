package org.mvel3.completion;

import java.util.List;

import org.eclipse.lsp4j.CompletionItem;
import org.eclipse.lsp4j.CompletionItemKind;
import org.eclipse.lsp4j.Position;

/**
 * Test support: completion at a caret that is marked in the text.
 * <p>
 * Tests write the place where the user is typing as {@value #CARET}, which reads better
 * than a line and a column:
 * <pre>
 *     labelsAt(inClinic("patient?.&lt;caret&gt;"))
 * </pre>
 */
final class CompletionFixture {

    static final String CARET = "<caret>";

    /** Members of {@code org.mvel3.domain.Person}, as fields or as MVEL property names. */
    static final String[] PERSON_MEMBERS = {"name", "getName", "age", "address", "getAddress"};

    /** Members of {@code org.mvel3.domain.Address}. */
    static final String[] ADDRESS_MEMBERS = {"city", "getCity", "setCity"};

    private CompletionFixture() {
    }

    /**
     * A document that is a compilation unit: a clinic with one method, whose body is the
     * given statements. The method declares a patient, a waiting list and a hospital.
     */
    static String inClinic(String statements) {
        return """
                import org.mvel3.domain.Address;
                import org.mvel3.domain.Hospital;
                import org.mvel3.domain.Person;
                import org.mvel3.domain.Ward;
                import java.util.List;

                class Clinic {
                    void treat(Person patient, List<Person> waiting, Hospital hospital) {
                        %s
                    }
                }
                """.formatted(statements);
    }

    /** The same clinic, but the user has not typed anything after the caret: no closing braces. */
    static String inUnfinishedClinic(String statements) {
        String text = inClinic(statements);
        int caret = text.indexOf(CARET);
        if (caret < 0) {
            throw new IllegalArgumentException("No " + CARET + " in: " + statements);
        }
        return text.substring(0, caret + CARET.length());
    }

    static List<CompletionItem> itemsAt(String textWithCaret) {
        return itemsAt(new Mvel3CompletionHelper(), textWithCaret);
    }

    static List<CompletionItem> itemsAt(Mvel3CompletionHelper helper, String textWithCaret) {
        int offset = textWithCaret.indexOf(CARET);
        if (offset < 0) {
            throw new IllegalArgumentException("No " + CARET + " in: " + textWithCaret);
        }
        String text = textWithCaret.substring(0, offset) + textWithCaret.substring(offset + CARET.length());
        if (text.contains(CARET)) {
            throw new IllegalArgumentException("More than one " + CARET + " in: " + textWithCaret);
        }
        return helper.getCompletionItems(text, positionOf(text, offset));
    }

    static List<String> labelsAt(String textWithCaret) {
        return labels(itemsAt(textWithCaret));
    }

    static List<String> labelsAt(Mvel3CompletionHelper helper, String textWithCaret) {
        return labels(itemsAt(helper, textWithCaret));
    }

    static List<String> labels(List<CompletionItem> items) {
        return items.stream().map(CompletionItem::getLabel).toList();
    }

    static List<String> labelsOfKind(List<CompletionItem> items, CompletionItemKind kind) {
        return items.stream().filter(item -> item.getKind() == kind).map(CompletionItem::getLabel).toList();
    }

    static Position positionOf(String text, int offset) {
        int line = 0;
        int lineStart = 0;
        for (int i = 0; i < offset; i++) {
            if (text.charAt(i) == '\n') {
                line++;
                lineStart = i + 1;
            }
        }
        return new Position(line, offset - lineStart);
    }
}
