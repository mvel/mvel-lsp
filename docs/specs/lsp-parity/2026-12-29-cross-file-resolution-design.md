# Cross-File Type Resolution, References, and Rename

**Issue:** mvel/mvel-lsp#16
**Branch:** lsp-parity
**Date:** 2026-12-29

## Problem

The LSP operates on single documents. References, go-to-definition, and rename
all stop at document boundaries. MVEL files use package + import to reference
types, functions, and variables declared in other `.mvel` files, but the LSP has
zero awareness of sibling files in the workspace.

## Scope

- Cross-file type resolution: resolve types (classes, enums, records) declared
  in other `.mvel` files
- Cross-file function and variable resolution: resolve top-level functions and
  variables imported from other `.mvel` files
- Cross-file go-to-definition: navigate to declarations in other files
- Cross-file find-references: find all uses across `.mvel` files in the workspace
- Cross-file rename: rename a symbol and update all references across files
- File watchers: already in place (`*.mvel` watched by VS Code client)

## Architecture

### New Component: MvelWorkspaceIndex

A workspace-level declaration index in `mvel3-lsp-server`, owned by
`Mvel3LspServer`. It maintains a per-file record of every `.mvel` file in the
workspace.

```
MvelWorkspaceIndex
  ├── Map<String/*uri*/, MvelFileIndex> files
  ├── Map<String/*fqn*/, FileDeclaration> declarations
  └── TypeSolver mvelTypeSolver
```

#### MvelFileIndex (per file)

- URI and file path
- Package name
- Declarations: each with kind (type/function/variable), name, FQN, location range
- Imports: what this file imports from other `.mvel` files
- Parsed JavaParser `CompilationUnit` AST

#### Lifecycle

| Event | Action |
|-------|--------|
| Workspace open | Scan all `.mvel` files in workspace folders, parse each, build index |
| `didChangeWatchedFiles` (`.mvel`) | Re-parse changed file, update its entry |
| `didOpen` / `didChange` | Open documents: in-memory text takes precedence over disk |
| File create | Add to index |
| File delete | Remove from index |

#### Parsing

Each `.mvel` file is parsed via the existing MVEL→JavaParser AST translation
pipeline (same path as `SemanticAnalyzer.parse()`). Full AST translation is
required because the SymbolResolver operates on JavaParser ASTs. The
javaparser-mvel symbol resolver's caching and incremental resolution keeps
re-analysis on file change cheap.

### TypeSolver Integration

The workspace index exposes a `TypeSolver` implementation that resolves types
declared in `.mvel` files. This follows the same pattern as
`MvelSourceTypeSolver` in mvel-core but is owned by the LSP.

The solver plugs into `ProjectClasses.createTypeSolver()`:

```
CombinedTypeSolver
  ├── JavaParserTypeSolver (Java source roots)        ← existing
  ├── MvelWorkspaceTypeSolver (types from .mvel files) ← NEW
  ├── ClassFileTypeSolver (classpath)                  ← existing
  └── ClassLoaderTypeSolver (JDK + MVEL)               ← existing
```

`ProjectClasses` gains an optional `TypeSolver` parameter for MVEL-declared
types. When the workspace index is available, it provides this solver.

### Cross-File Definition

`Mvel3Document.definition()` currently resolves:
1. Local declarations (variables, parameters) → location in same file
2. Java types/members → location via `Sources.locationOf()`

New fallback path:
3. If the name resolves to an import from another `.mvel` file → workspace index
   lookup by FQN → return location of declaration in that file

The workspace index provides `Optional<Location> declarationOf(String fqn)`.

### Cross-File References

Currently `Mvel3Document.uses()` only searches the current document.

Cross-file references flow:
1. Identify the declaration at the cursor, resolve to its FQN
2. Query the workspace index for all files that import (or wildcard-import) that
   FQN's package
3. For each candidate file, scan its AST for uses of that name
4. Return locations across all files

This is orchestrated by `Mvel3LspDocumentService.references()`, not by
`Mvel3Document` — the document stays single-file, the service fans out.

### Cross-File Rename

Same as references but produces edits:
1. `prepareRename` validates in the declaring document (unchanged)
2. Find all references across files (same as above)
3. Build a `WorkspaceEdit` with `TextEdit` entries per URI
4. If the renamed symbol is a type or function, also update import statements
   in all importing files

`Mvel3LspDocumentService.rename()` orchestrates the multi-file edit.

## Changes by File

### New Files

| File | Purpose |
|------|---------|
| `MvelWorkspaceIndex.java` | Workspace-level declaration index |
| `MvelFileIndex.java` | Per-file index record (declarations, imports, AST) |
| `FileDeclaration.java` | Declaration record (kind, name, FQN, location) |
| `MvelWorkspaceTypeSolver.java` | TypeSolver backed by the workspace index |

### Modified Files

| File | Change |
|------|--------|
| `Mvel3LspServer.java` | Create and own `MvelWorkspaceIndex`, wire to `Projects` and document service |
| `ProjectClasses.java` | Accept optional `TypeSolver` for MVEL-declared types in `createTypeSolver()` |
| `Mvel3LspDocumentService.java` | `references()` and `rename()` delegate to workspace index for cross-file results; `definition()` gains cross-file fallback |
| `Mvel3LspWorkspaceService.java` | Forward `.mvel` file change notifications to workspace index |
| `Mvel3Document.java` | `definition()` accepts a cross-file resolver for fallback |

### Unchanged

- `SemanticAnalyzer.java` — no changes; it already resolves types through
  `TypeSolver`, which now includes MVEL-declared types via the chain
- `Elements.java` — no changes; element resolution uses the TypeSolver chain
- VS Code client (`extension.ts`, `package.json`) — already watches `*.mvel`
  files; no client changes needed
- `Sources.java` — Java source navigation unchanged

## Server Capabilities

No new capabilities to declare. The server already advertises
`referencesProvider`, `definitionProvider`, and `renameProvider`. Cross-file
results are returned through the existing protocol — the LSP spec supports
multi-file `Location` lists and multi-file `WorkspaceEdit` natively.

## Dependency

No new Maven dependency on `mvel3-compiler`. The workspace index builds its own
`TypeSolver` from parsed ASTs, same approach as `MvelSourceTypeSolver` but owned
by the LSP. The separation keeps the LSP independent of the compiler's batch
compilation model.

## Not In Scope

- **IR layer:** Evaluated and rejected — the JavaParser AST provides everything
  the LSP needs without an intermediate representation.
- **Cross-language resolution:** `.mvel` files referencing types in `.java`
  files already works (via `ProjectClasses` and Java source roots). This issue
  is about `.mvel`→`.mvel` cross-file resolution.
- **Workspace symbols for MVEL declarations:** Currently `workspaceSymbols`
  searches open documents only. Extending it to search the workspace index is a
  natural follow-on but not in this scope.

## References

- `Mvel3Document.java:136-197` — current definition/uses implementation
- `Mvel3LspDocumentService.java:159-180` — current references/definition wiring
- `ProjectClasses.java:62-100` — TypeSolver creation chain
- `Sources.java` — Java source declaration navigation
- `TwoPassCompiler.java` — mvel-core's cross-file compilation (informed but not reused)
- `MvelSourceTypeSolver.java` — mvel-core's TypeSolver for MVEL types (pattern reference)
- `Projects.java` — workspace folder and build file management
- `extension.ts:86-89` — VS Code file watchers already include `*.mvel`
