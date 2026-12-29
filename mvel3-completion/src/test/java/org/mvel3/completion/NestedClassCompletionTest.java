package org.mvel3.completion;

import org.eclipse.lsp4j.CompletionItem;
import org.eclipse.lsp4j.CompletionItemKind;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mvel3.completion.CompletionFixture.inClinic;
import static org.mvel3.completion.CompletionFixture.itemsAt;
import static org.mvel3.completion.CompletionFixture.labelsAt;
import static org.mvel3.completion.CompletionFixture.labelsOfKind;

/**
 * Completion for nested classes: static inner classes, member interfaces and enums
 * declared inside a compilation unit's types, and nested types of imported classes.
 */
class NestedClassCompletionTest {

    // ---- nested types from imported classes (classpath) ------------------------------------------------

    @Test
    void qualifiedAccess_offersNestedTypesOfImportedClass() {
        String unit = """
                import java.util.Map;
                class Clinic {
                    void m(Map<String, String> data) { Map.<caret> }
                }
                """;
        assertThat(labelsAt(unit)).contains("Entry");
    }

    @Test
    void nestedType_isMarkedAsClassOrInterface() {
        String unit = """
                import java.util.Map;
                class Clinic {
                    void m(Map<String, String> data) { Map.<caret> }
                }
                """;
        List<CompletionItem> items = itemsAt(unit);
        assertThat(labelsOfKind(items, CompletionItemKind.Interface)).contains("Entry");
    }

    // ---- nested types declared in the same document ---------------------------------------------------

    @Test
    void nestedClass_appearsInTypeCompletion() {
        String unit = """
                class Outer {
                    static class Inner { String name; }
                    void m() { Inner x = new <caret> }
                }
                """;
        assertThat(labelsAt(unit)).contains("Inner");
    }

    @Test
    void qualifiedAccess_offersNestedClassFromSameDocument() {
        String unit = """
                class Outer {
                    static class Inner { String name; }
                }
                class User {
                    void m() { Outer.<caret> }
                }
                """;
        assertThat(labelsAt(unit)).contains("Inner");
    }

    @Test
    void nestedEnum_appearsAfterDot() {
        String unit = """
                class Hospital {
                    enum Status { OPEN, CLOSED }
                    Status status;
                }
                class User {
                    void m(Hospital h) { Hospital.<caret> }
                }
                """;
        assertThat(labelsAt(unit)).contains("Status");
    }

    @Test
    void nestedInterface_appearsAfterDot() {
        String unit = """
                class Registry {
                    interface Listener { void onEvent(); }
                }
                class User {
                    void m() { Registry.<caret> }
                }
                """;
        assertThat(labelsAt(unit)).contains("Listener");
    }

    @Test
    void membersOfNestedType_resolveAfterQualifiedNew() {
        String unit = """
                import java.util.Map;
                class Clinic {
                    static class Room { String floor; int capacity; }
                    void m() { var r = new Clinic.Room(); r.<caret> }
                }
                """;
        assertThat(labelsAt(unit)).contains("floor", "capacity");
    }
}
