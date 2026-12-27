package org.mvel3.completion;

import static org.mvel3.completion.CompletionFixture.labelsOfKind;
import static org.mvel3.completion.CompletionFixture.itemsAt;
import com.github.javaparser.symbolsolver.javaparsermodel.TypeExtractor;
import org.eclipse.lsp4j.CompletionItemKind;
import org.eclipse.lsp4j.CompletionItem;
import java.util.List;
import java.util.ArrayList;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mvel3.completion.CompletionFixture.inClinic;
import static org.mvel3.completion.CompletionFixture.inUnfinishedClinic;
import static org.mvel3.completion.CompletionFixture.labelsAt;

/**
 * Type names, where MVEL expects a type.
 * <ul>
 * <li>{@code value#Type#} is an inline cast</li>
 * <li>{@code [Type]}, {@code {Type}} and {@code (Type, Type)} are MVEL's array, lazy iterable
 * and tuple types</li>
 * </ul>
 */
class TypeCompletionTest {

    @Test
    void membersThatAreNotPublic_inTheDocument() {
        assertThat(labelsAt("class A { private int f; void m() { this.<caret> } }")).contains("f", "m");
        assertThat(labelsAt("class A { private int f; int g; } class B { void m(A a) { a.<caret> } }")).contains("g").doesNotContain("f");
    }

    @Test
    void inTheFirstOfTwoTypes() {
        assertThat(labelsAt("class A { String s; void m() { this.<caret> } }\nclass B { }")).contains("s");
        assertThat(labelsAt("class A { String s; void m() { s.<caret> } }\nclass B { }")).contains("length");
    }

    @Test
    void inlineCast_offersImportedTypes() {
        assertThat(labelsAt(inClinic("waiting#<caret>"))).contains("Person", "Address", "List", "String");
    }

    @Test
    void inlineCast_offersNoStatementKeywords() {
        assertThat(labelsAt(inClinic("waiting#<caret>"))).doesNotContain("modify", "return", "if");
    }

    @Test
    void afterInlineCast_offersMembersOfTheCastType() {
        assertThat(labelsAt(inClinic("waiting#java.util.ArrayList#.<caret>"))).contains("trimToSize", "ensureCapacity");
    }

    /** At the start of the server JavaParser's own type extractor is registered, which knows nothing of MVEL. */
    @Test
    void afterInlineCast_inTheFirstQuestionToTheServer() {
        TypeExtractor.setFactory(TypeExtractor::new);
        Mvel3CompletionHelper helper = new Mvel3CompletionHelper(new ProjectClasses(List.of(), List.of()));

        assertThat(labelsAt(helper, inClinic("waiting#java.util.ArrayList#.<caret>"))).contains("trimToSize", "ensureCapacity");
    }

    @Test
    void afterInlineCast_atEndOfAnUnfinishedDocument() {
        assertThat(labelsAt(inUnfinishedClinic("waiting#java.util.ArrayList#.<caret>"))).contains("trimToSize");
    }

    @Test
    void afterInlineCastOfAnImportedType() {
        Mvel3CompletionHelper helper = new Mvel3CompletionHelper();
        helper.addImportedClass(ArrayList.class);

        assertThat(labelsAt(helper, inClinic("waiting#ArrayList#.<caret>"))).contains("trimToSize");
    }

    @Test
    void arrayType_offersTypes() {
        assertThat(labelsAt(inClinic("[<caret>] names = null;"))).contains("Person", "String", "int");
    }

    @Test
    void iterableType_offersTypes() {
        assertThat(labelsAt(inClinic("{String} first = null; {<caret>} names = null;"))).contains("Person", "String");
    }

    @Test
    void tupleType_offersTypesForEachElement() {
        assertThat(labelsAt(inClinic("(String, <caret>) nameAndAge = null;"))).contains("Person", "String", "int");
    }

    @Test
    void parameterType_offersTypes() {
        String unit = """
                import org.mvel3.domain.Person;

                class Clinic {
                    void treat(<caret>
                """;

        assertThat(labelsAt(unit)).contains("Person", "String", "int");
    }

    @Test
    void afterNew_offersTypes() {
        assertThat(labelsAt(inClinic("var next = new <caret>"))).contains("Person", "Address");
    }

    @Test
    void whereAValueStarts_offersTypes() {
        // Math.max(...), Person.class
        assertThat(labelsAt(inClinic("var next = <caret>"))).contains("Person", "String");
    }

    @Test
    void afterAValue_offersNoTypes() {
        assertThat(labelsAt(inClinic("var name = patient.name <caret>"))).doesNotContain("Person", "String");
    }

    @Test
    void types_areMarkedAsClasses() {
        List<CompletionItem> items = itemsAt(inClinic("waiting#<caret>"));
        assertThat(labelsOfKind(items, CompletionItemKind.Class)).contains("Person", "List");
        assertThat(items).filteredOn(item -> item.getLabel().equals("Person"))
                .extracting(CompletionItem::getDetail).containsExactly("org.mvel3.domain.Person");
    }
}
