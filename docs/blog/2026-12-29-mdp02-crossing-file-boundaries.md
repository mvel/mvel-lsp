---
layout: post
title: "Crossing File Boundaries"
date: 2026-12-29
entry_type: note
subtype: diary
projects: [mvel/mvel-lsp]
tags: [lsp, cross-file, type-resolution, workspace-index, mvel]
series: lsp-parity
---

# Crossing File Boundaries

The MVEL LSP has been a single-document server since day one. Every feature — definition, references, hover, completion, rename — stops at the edge of the file you're editing. That's fine for scripting, but MVEL supports compilation units with packages and imports. When `Prescription.mvel` imports `org.pharmacy.Dose`, clicking "Go to Definition" on `Dose` should land you in `Dose.mvel`. Until today it landed you nowhere.

## The Design Choice: LSP-Side Index vs Reusing the Compiler

The mvel core library already has a `TwoPassCompiler` that handles cross-file type resolution. Pass 1 registers type signatures from all `.mvel` files into a `MvelSourceTypeSolver`; pass 2 re-parses with a symbol solver that can see them all. I considered reusing it.

I decided against it. The compiler is batch-oriented — give it all files, get back all results. An LSP needs incremental updates: a file changes, re-index that file, invalidate dependents. The compiler's model doesn't bend to that. And the LSP needs more than types — it needs functions and variables too, plus location tracking for navigation features the compiler doesn't care about.

So we built a workspace-level index from scratch inside the LSP. `MvelWorkspaceIndex` scans every `.mvel` file in the workspace folders, parses each one, and maintains a declaration map keyed by fully qualified name. Types, functions, variables — all indexed with their locations.

![Before and after: single-document vs cross-file architecture](images/cross-file-architecture.svg)

## Plugging Into the TypeSolver Chain

The LSP already resolves Java types through JavaParser's `CombinedTypeSolver` — a chain that checks Java source roots, then classpath, then the JDK. For MVEL-declared types, we added a `MvelWorkspaceTypeSolver` that plugs into this chain between source roots and classpath. `ProjectClasses` gained a constructor parameter for it. From the perspective of `SemanticAnalyzer`, types from other `.mvel` files resolve the same way as types from Java sources — the solver chain is transparent.

## Where the Visitor Drops Imports

The first surprise was imports. The workspace index needs to know what each file imports — that's how `filesImporting("org.pharmacy.Dose")` finds the files that reference `Dose`. The ANTLR parse tree has the import declarations. `CompilationUnitConverter` has code to transfer them to the JavaParser `CompilationUnit`. But the resulting `CompilationUnit` had an empty imports list. Every time.

I confirmed the ANTLR tree was correct. I confirmed `addImport()` works on a fresh `CompilationUnit`. But the visitor's output had zero imports, and I couldn't pin down why.

![Expected vs actual import handling](images/antlr-import-workaround.svg)

The workaround was straightforward: extract imports directly from the ANTLR parse tree before running the visitor. The ANTLR `CompilationunitContext` exposes `importDeclaration()` with the full qualified names. The visitor still produces the AST for type and declaration extraction — it just doesn't get to handle imports anymore.

## Text Search for References

The second surprise was `findAll(SimpleName.class)`. JavaParser's `findAll` traverses all descendant nodes of a `CompilationUnit`. For ASTs produced by `SemanticAnalyzer`, this works because `SourceNames.mark()` and `SourceNames.restore()` set up the name-to-position mappings. The workspace index can't use `SourceNames` — it's package-private in `mvel3-completion`.

Without `SourceNames`, `findAll(SimpleName.class)` returned names for the type declarations themselves but couldn't find type references in field declarations or method signatures. The workaround: text-based search with word-boundary checking. For each file that imports a given FQN, scan the source text for whole-word occurrences of the simple name. It catches matches in comments and strings — a known limitation filed as #34 — but it finds every real reference reliably.

## The FQN Collision

The last catch came from Claude's code review. Methods and fields were being stored in the declaration map as `package.memberName` — so two classes in the same package each declaring a `defaultDose` field would collide. The fix was to include the containing type: `package.ClassName.memberName`. A three-line change, but one that would have produced wrong results the moment a real project had two classes in the same package with an overlapping member name.

## Cross-File Navigation

With the index in place, the cross-file features compose from existing pieces.

![How cross-file definition resolves](images/cross-file-definition-flow.svg)

**Definition** tries the local path first (declaration in the same file, or Java source via `Sources`). When that returns empty, `resolveAtCursor` extracts the identifier at the cursor, checks imports and same-package declarations, and looks up the FQN in the workspace index.

**References** merges local uses from `Mvel3Document.uses()` with cross-file results from `MvelWorkspaceIndex.referencesOf()`. The index checks every file that imports the target FQN — explicit imports, wildcard imports, and same-package files.

**Rename** extends references to produce a multi-file `WorkspaceEdit`. Each reference becomes a text edit. Import statements get their FQN updated too — `import org.pharmacy.Dose` becomes `import org.pharmacy.Medication` when you rename `Dose`.

## What's Next

The workspace index parses MVEL files using the ANTLR-to-JavaParser visitor pipeline, but without `SourceNames` position mapping. This means the AST has types and their members, but fine-grained name positions aren't tracked. Making `SourceNames` public — or providing a public parsing API in `mvel3-completion` — would let the index use AST-based reference search instead of text search, eliminating the false positives in comments and strings.

The cross-file features currently handle explicit imports, wildcard imports, and same-package visibility. Static imports (`import static org.pharmacy.Utils.formatDose`) aren't handled yet — they'd need the import resolver to check static member declarations, not just type declarations.
