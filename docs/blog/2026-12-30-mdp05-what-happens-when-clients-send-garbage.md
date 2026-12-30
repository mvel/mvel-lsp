---
layout: post
title: "What Happens When Clients Send Garbage"
date: 2026-12-30
entry_type: note
subtype: diary
projects: [mvel/mvel-lsp]
tags: [lsp, testing, robustness, error-handling]
series: lsp-parity
---

# What Happens When Clients Send Garbage

The MVEL3 LSP server had extensive feature tests — completion, hover, definition, cross-file resolution — but nothing that asked: what happens when a client sends garbage?

I wrote `RobustnessTest` to answer that question across seven dimensions: document lifecycle sequences (open, change, close, re-open), invalid input (unknown URIs, negative positions, positions past the end of a file), initialization edge cases (null everything), error recovery (malformed documents followed by valid ones), large documents (1000-field classes), shutdown behaviour, and the `didSave` no-op.

The interesting finding wasn't a crash. It was that the server already handles most of this correctly — and understanding *why* required reading the two protective patterns already in the codebase.

## Two guards, two philosophies

The first is the `ask()` method in `Mvel3LspDocumentService`. Every read operation — hover, definition, references, symbols, folding, formatting — routes through it. Its first line checks whether the document exists in the source map. If not, the future completes with `null`. That single guard means every unknown-URI request returns cleanly for free. No test should ever see the `ask()` path crash on a missing document, because the guard is upstream of the document parsing.

The second is `attempt()`, which wraps completion. Where `ask()` guards by checking, `attempt()` guards by catching — it swallows any exception from the completion pipeline and reports it to the client as a `showMessage` error. This is a looser contract (the error is logged, not structured), but it means completion can't crash the server either.

![Two protective patterns in the LSP document service](images/robustness-guard-patterns.svg)

## What the tests actually verified

What the tests actually verified was that *nothing outside these two patterns* breaks. Negative line numbers passed to `Mvel3Document` methods. Positions past the end of a line. Empty documents. A syntactically absurd document (`{{{{ }}}} class { void !!!@@@###}`) followed by a valid one. Double-close on a document that was already removed from the source map. Three consecutive `initialize()` calls with null capabilities.

Every one of these completed — either returning null, returning an empty result, or completing the future exceptionally (which the LSP protocol translates to an error response the client handles). The server stayed responsive after each.

The review did surface two real gaps. `resolveCompletionItem` with no document data — the pattern-match fallback to an empty URI was unexercised. And nine additional endpoints (signatureHelp, rename, formatting, codeAction, and others) that go through `ask()` but whose `Mvel3Document` methods might not handle negative positions gracefully. These are filed as [#39](https://github.com/mvel/mvel-lsp/issues/39) and [#40](https://github.com/mvel/mvel-lsp/issues/40).

## What "robustness" means for a language server

A web server that returns 500 on bad input is a bug. A language server that returns `null` on bad input is correct — the LSP protocol expects it, the client handles it, the user never sees it. The real failure mode isn't a crash; it's a hang. That's why every test assertion is ultimately about completion within a timeout, not about the specific return value. A server that hangs on bad input is worse than one that throws, because the editor freezes with it.
