package org.mvel3.completion;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import com.github.javaparser.ast.AccessSpecifier;
import com.github.javaparser.resolution.declarations.HasAccessSpecifier;
import com.github.javaparser.resolution.declarations.ResolvedReferenceTypeDeclaration;
import com.github.javaparser.resolution.model.SymbolReference;
import org.eclipse.lsp4j.CompletionItem;
import org.eclipse.lsp4j.CompletionItemKind;
import org.eclipse.lsp4j.Position;
import org.eclipse.lsp4j.Range;
import org.eclipse.lsp4j.TextEdit;
import org.mvel3.completion.CaretContext.DocumentKind;
import org.mvel3.parser.antlr4.Mvel3Lexer;

/**
 * Completion with types that the document does not import: by a simple name, where accepting the
 * item adds the import, and by a qualified name in an import that is being typed.
 */
final class ImportableTypes {

    /** More than this are no help in a list; the editor asks again when more of the name is typed. */
    private static final int LIMIT = 50;

    private final ProjectClasses project;
    private final String text;
    private final CaretContext caret;
    private boolean complete = true;

    ImportableTypes(ProjectClasses project, String text, CaretContext caret) {
        this.project = project;
        this.text = text;
        this.caret = caret;
    }

    /** Whether nothing was left out of the last answer. */
    boolean isComplete() {
        return complete;
    }

    // ---- by a simple name -----------------------------------------------------------------------

    /** @param known the qualified names of the types that are offered already */
    List<CompletionItem> matching(Set<String> known) {
        String typed = text.substring(caret.nameStartOffset(), caret.caretOffset());
        if (typed.isEmpty()) {
            complete = false;
            return List.of();
        }
        List<CompletionItem> items = new ArrayList<>();
        Naming naming = new Naming(known);
        for (String name : project.typeIndex().startingWith(typed)) {
            if (known.contains(name) || naming.isDeclaredHere(name)) {
                continue;
            }
            Optional<CompletionItemKind> kind = kindOf(name);
            if (kind.isEmpty()) {
                continue;
            }
            if (items.size() == LIMIT) {
                complete = false;
                break;
            }
            CompletionItem item = item(name, kind.get());
            naming.apply(item, name);
            items.add(item);
        }
        return items;
    }

    /** The import of each type with a simple name, the likeliest first. */
    Map<String, TextEdit> importsOf(String simpleName) {
        Map<String, TextEdit> imports = new LinkedHashMap<>();
        for (String name : project.typeIndex().named(simpleName)) {
            if (imports.size() < LIMIT && kindOf(name).isPresent()) {
                imports.put(name, importOf(name));
            }
        }
        return imports;
    }

    private CompletionItem item(String name, CompletionItemKind kind) {
        String simpleName = TypeIndex.simpleName(name);
        CompletionItem item = Mvel3CompletionHelper.createCompletionItem(simpleName, kind);
        item.setDetail(name);
        // behind everything that needs no import
        item.setSortText("~" + project.typeIndex().rank(name) + simpleName);
        new Member(name, null, null).describe(item);
        return item;
    }

    /** What a type is, or nothing if the document cannot use it. */
    private Optional<CompletionItemKind> kindOf(String name) {
        try {
            SymbolReference<ResolvedReferenceTypeDeclaration> type = project.typeSolver().tryToSolveType(name);
            if (!type.isSolved()) {
                return Optional.empty();
            }
            ResolvedReferenceTypeDeclaration declaration = type.getCorrespondingDeclaration();
            boolean usable = !(declaration instanceof HasAccessSpecifier access) || access.accessSpecifier() == AccessSpecifier.PUBLIC
                    || packageOf(name).equals(caret.packageName());
            return usable ? Optional.of(kindOf(declaration)) : Optional.empty();
        } catch (RuntimeException | LinkageError e) {
            return Optional.empty(); // a source that does not parse, or a class that needs one that is missing
        }
    }

    private static CompletionItemKind kindOf(ResolvedReferenceTypeDeclaration type) {
        return type.isInterface() ? CompletionItemKind.Interface : type.isEnum() ? CompletionItemKind.Enum : CompletionItemKind.Class;
    }

    private static String packageOf(String qualifiedName) {
        int dot = qualifiedName.lastIndexOf('.');
        return dot < 0 ? "" : qualifiedName.substring(0, dot);
    }

    /** How the document has to write a type that it does not import. */
    private final class Naming {

        private final Set<String> onDemand = new HashSet<>(caret.packagesImportedOnDemand());
        private final Set<String> declared = new HashSet<>(caret.declaredTypeNames());
        private final Set<String> taken = new HashSet<>(declared);

        Naming(Set<String> known) {
            onDemand.add("java.lang");
            onDemand.add(caret.packageName());
            known.forEach(name -> taken.add(TypeIndex.simpleName(name)));
        }

        boolean isDeclaredHere(String name) {
            return declared.contains(TypeIndex.simpleName(name)) && packageOf(name).equals(caret.packageName());
        }

        void apply(CompletionItem item, String name) {
            String simpleName = TypeIndex.simpleName(name);
            boolean free = !taken.contains(simpleName);
            if (free && onDemand.contains(packageOf(name))) {
                return;
            }
            boolean hidesJavaLang = project.typeIndex().contains("java.lang." + simpleName);
            if (free && !hidesJavaLang && caret.documentKind() == DocumentKind.UNIT) {
                item.setAdditionalTextEdits(List.of(importOf(name)));
            } else {
                // a script cannot import, and one name cannot mean two types
                item.setInsertText(name);
                item.setFilterText(simpleName);
            }
        }
    }

    /** The edit that imports a type: after the last import, or else after the package, or else at the top. */
    private TextEdit importOf(String name) {
        String statement = "import " + name + ";";
        String newLine = text.contains("\r\n") ? "\r\n" : "\n";
        int afterImports = caret.endOfLast(Mvel3Lexer.IMPORT);
        int afterPackage = caret.endOfLast(Mvel3Lexer.PACKAGE);
        int place = afterImports >= 0 ? afterImports : Math.max(afterPackage, 0);
        String newText = afterImports >= 0 ? newLine + statement
                : afterPackage >= 0 ? newLine + newLine + statement
                : statement + newLine + newLine;
        Position position = new Positions(text).positionOf(place);
        return new TextEdit(new Range(position, position), newText);
    }

    // ---- in an import ---------------------------------------------------------------------------

    /** What can come next in an import, after the names and the dots that are there. */
    List<CompletionItem> inImport(CaretContext.ImportPath path) {
        Map<String, CompletionItem> items = new LinkedHashMap<>();
        boolean types = false;
        for (Map.Entry<String, Boolean> child : project.typeIndex().childrenOf(path.qualifier()).entrySet()) {
            String name = path.qualifier().isEmpty() ? child.getKey() : path.qualifier() + "." + child.getKey();
            if (!child.getValue()) {
                items.put(child.getKey(), Mvel3CompletionHelper.createCompletionItem(child.getKey(), CompletionItemKind.Module));
                continue;
            }
            Optional<CompletionItemKind> kind = kindOf(name);
            if (kind.isPresent()) {
                CompletionItem item = item(name, kind.get());
                item.setSortText(null);
                items.put(child.getKey(), item);
                types = true;
            }
        }
        if (!types && !path.qualifier().isEmpty()) {
            types = addMembers(items, path);
        }
        if (path.qualifier().isEmpty() && !path.isStatic()) {
            items.put("static", Mvel3CompletionHelper.createCompletionItem("static", CompletionItemKind.Keyword));
        }
        if (types) {
            items.put("*", Mvel3CompletionHelper.createCompletionItem("*", CompletionItemKind.Keyword));
        }
        return new ArrayList<>(items.values());
    }

    /** The types in a type, and its static members in a static import. */
    private boolean addMembers(Map<String, CompletionItem> items, CaretContext.ImportPath path) {
        SymbolReference<ResolvedReferenceTypeDeclaration> type = project.typeSolver().tryToSolveType(path.qualifier());
        if (!type.isSolved()) {
            return false;
        }
        if (path.isStatic()) {
            new MemberItems(project.typeSolver()).ofType(type.getCorrespondingDeclaration())
                    .forEach(item -> items.putIfAbsent(item.getLabel(), item));
        }
        for (ResolvedReferenceTypeDeclaration nested : type.getCorrespondingDeclaration().internalTypes()) {
            kindOf(nested.getQualifiedName()).ifPresent(kind -> {
                CompletionItem item = item(nested.getQualifiedName(), kind);
                item.setSortText(null);
                items.putIfAbsent(item.getLabel(), item);
            });
        }
        return !items.isEmpty();
    }
}
