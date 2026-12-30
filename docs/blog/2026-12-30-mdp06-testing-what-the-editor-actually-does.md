---
layout: post
title: "Testing What the Editor Actually Does"
date: 2026-12-30
entry_type: note
subtype: diary
projects: [mvel/mvel-lsp]
tags: [testing, vscode, lsp, e2e, infrastructure]
series: lsp-parity
---

# Testing What the Editor Actually Does

The MVEL3 VS Code extension had four E2E tests. All four tested completion. The server supports seventeen LSP features. That gap had been bothering me since the robustness tests showed the server handles edge cases well at the protocol level — but nothing verified that a developer opening a `.mvel` file in VS Code actually gets hover tooltips, go-to-definition, rename, diagnostics, or any of the other thirteen features the server advertises.

## The Sleep Problem

The existing test infrastructure had a deeper issue than coverage. The `helper.ts` file that every E2E test imported did this:

```typescript
await ext.activate();
await sleep(2000); // Wait for server activation
```

Two seconds of prayer. Sometimes the server starts faster, and you waste a second. Sometimes it starts slower — on a loaded CI runner, say — and your tests fail for reasons that have nothing to do with correctness. The completion tests added another second on top: `await new Promise(resolve => setTimeout(resolve, 1000))` before every assertion.

That's three seconds of fixed delays per test, and the number was chosen by someone who ran it a few times and picked a value that worked on their machine. It's the kind of thing that rots — every flaky CI run tempts someone to bump it to four seconds, then five.

## Event-Based Readiness

`vscode-languageclient` v9 made this straightforward. `languageClient.start()` returns a promise that resolves after the LSP initialize/initialized handshake completes. The server is genuinely ready when that promise resolves — not "probably ready if two seconds have passed."

The production change was small. `extension.ts` now returns `{ ready }` from `activate()`:

```typescript
const ready = languageClient.start();
context.subscriptions.push(languageClient);
return { ready };
```

Tests await it:

```typescript
const { ready } = await ext.activate();
await ready;
```

That handles server startup. But some assertions need to wait for things that happen *after* the server is running — diagnostics arriving after an edit, for instance. For those, we poll with named timeouts:

```typescript
const diagnostics = await waitForDiagnostics(docUri,
    d => d.length === 0,  // predicate: errors cleared
    15000                  // timeout with a message that says what we waited for
);
```

![Readiness layers](images/readiness-layers.svg)

No fixed sleeps anywhere in the test suite. If a test times out, the error message tells you what it was waiting for and how long it waited.

## Covering the Full Surface

The server declares seventeen capabilities in its `ServerCapabilities` response. Each one maps to a VS Code command that tests can invoke programmatically:

| Feature | VS Code Command |
|---------|----------------|
| Completion | `vscode.executeCompletionItemProvider` |
| Hover | `vscode.executeHoverProvider` |
| Definition | `vscode.executeDefinitionProvider` |
| Type Definition | `vscode.executeTypeDefinitionProvider` |
| References | `vscode.executeReferenceProvider` |
| Document Highlight | `vscode.executeDocumentHighlights` |
| Rename | `vscode.executeDocumentRenameProvider` |
| Diagnostics | `vscode.languages.getDiagnostics` |
| Signature Help | `vscode.executeSignatureHelpProvider` |
| Code Actions | `vscode.executeCodeActionProvider` |
| Document Symbols | `vscode.executeDocumentSymbolProvider` |
| Workspace Symbols | `vscode.executeWorkspaceSymbolProvider` |
| Folding | `vscode.executeFoldingRangeProvider` |
| Selection Range | `vscode.executeSelectionRangeProvider` |
| Formatting | `vscode.executeFormatDocumentProvider` |
| Range Formatting | `vscode.executeFormatRangeProvider` |
| Inlay Hints | `vscode.executeInlayHintProvider` |
| Semantic Tokens | `vscode.provideDocumentSemanticTokens` |

Each feature gets its own test file with fixtures designed to exercise it. `types.mvel` is a Patient class with fields, methods, imports, and enough structure to test hover, definition, symbols, folding, and semantic tokens. `errors.mvel` has intentional type mismatches for diagnostics. `rename-target.mvel` has a variable used four times for rename and reference tests.

![E2E coverage map](images/e2e-coverage-map.svg)

## The Workflow Test

The most interesting test doesn't test a single feature — it tests the developer experience. Open a file with a type error. Wait for the red squiggly. Fix the error. Wait for the squiggly to disappear. Rename a variable. Save. Assert nothing broke.

```typescript
test('Full edit cycle: open, see errors, fix, errors clear, rename', async () => {
    await activate(docUri);
    const errors = await waitForDiagnostics(docUri);
    // ... fix the error via WorkspaceEdit ...
    const cleared = await waitForDiagnostics(docUri, d => d.length === 0);
    // ... rename via executeDocumentRenameProvider ...
    const afterRename = await waitForDiagnostics(docUri, d => d.length === 0);
    await doc.save();
});
```

This is the test that would catch the class of bug where individual features work in isolation but break each other in sequence — a rename that reintroduces a diagnostic, or a fix that breaks type resolution.

## macOS CI

The E2E tests had been disabled on macOS since `@vscode/test-electron` 2.5.2 couldn't find the Electron binary on newer VS Code releases. The package.json already had `@vscode/test-electron` at 4.0.0 — someone upgraded the dependency but left the CI step disabled. Re-enabling it was a one-line change: `if: false` → `if: runner.os == 'macOS'`.

## What the Review Caught

Claude reviewed the full diff and found real problems. Position (0,0) in `types.mvel` is the `p` of `package`, not whitespace — the "hover on whitespace" test was actually testing hover on a keyword. The type-definition test targeted column 24, which lands on a space between `>` and `allergies`. The post-rename diagnostic assertion was a one-shot read instead of polling — a race condition waiting to happen.

All fixed. The `waitForResult` helper also got a final-chance check after its timeout loop, matching the pattern `waitForDiagnostics` already had.

The suite went from 4 completion-only tests to 27 tests across all 17 server features, with no fixed sleeps and named timeouts throughout. Next up in the queue: the small items that the robustness review surfaced — a `didChange` guard and expanded endpoint coverage.
