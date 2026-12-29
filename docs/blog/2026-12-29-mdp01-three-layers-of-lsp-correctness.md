---
layout: post
title: "Three Layers of LSP Correctness"
date: 2026-12-29
entry_type: note
subtype: diary
projects: [mvel/mvel-lsp]
tags: [lsp, type-checking, formatting, concurrency, mvel]
---

# Three Layers of LSP Correctness

Today's session hit three different kinds of correctness in the MVEL LSP — a type-checker bug that reported phantom errors, a formatter that had to work without an AST, and a concurrency model that had never been tested. Each problem lived at a different altitude, and fixing them required thinking at that altitude.

## The Phantom Type Error

The MVEL type checker translates MVEL to Java via `MvelToJava`, then feeds the generated Java to `javac`. When `javac` can't resolve a name — say, `pateint` misspelled — it reports `cant.resolve`. That's the error we want. But when that unknown name sits inside a larger expression like `var x = [pateint, 1]`, `javac` also fails type inference on the whole `List.of(pateint, 1)` call and reports `cant.apply.diamond.1`. That second error is noise — it disappears the moment the typo is fixed.

The existing code already had a mechanism for this: `notUnderstood`, a set of statement numbers where names couldn't be resolved. But MVEL's statement numbering is coarser than you'd expect. All statements inside a `for` loop share the loop's statement number, because `MvelToJava.numberStatements()` only numbers top-level statements in each method body. A `notUnderstood` check at the statement level would suppress legitimate errors in sibling statements:

```java
for (Person each : waiting) {
    each.nmae = 1;    // adds for-loop to notUnderstood
    int i = 3.5;      // would be wrongly suppressed
}
```

The fix was to work at the expression level instead. I track the generated-Java ranges of unknown names, then suppress a non-name error only when its range *contains* an unknown name's range. The type inference error on `List.of(pateint, 1)` contains the unknown `pateint` — suppressed. The `3.5` lossy conversion in a sibling statement doesn't contain any unknown name — reported.

![Range containment for follow-on error suppression](images/unknown-name-suppression.svg)

Three lines of real logic. The hard part was understanding why the obvious fix (statement-level check) broke two other tests before arriving at the right abstraction.

## Formatting Without a Parser

The formatter needed to handle everything the MVEL grammar can throw at it — `modify` blocks, `?.` null-safe access, `#` type casts, `?:` elvis, `..` ranges, list literals — without any of these constructs being present in a Java AST. Using JavaParser for formatting would lose every MVEL extension. Using the MVEL parser would work but couples formatting to grammar rule changes.

The token stream was the right level. `Mvel3Lexer` already tokenizes every MVEL construct correctly — that's its job. The formatter walks the tokens, tracks brace depth for indentation, and decides the whitespace between each pair of consecutive visible tokens. Comments on the hidden channel are preserved and re-positioned.

![Token-stream formatting architecture](images/formatting-architecture.svg)

The tricky part is distinguishing what needs space from what doesn't. A `(` after an identifier is a method call (no space), but a `(` after `if` is a condition (space). A `[` after an identifier is array access (no space), but a `[` after `=` is a list literal (space comes from the operator rule). The `needsSpace` function is a priority-ordered chain: no-space rules first, then space rules, with specific cases beating general ones.

There's a known gap: `<` and `>` get spaces around them even in generics, producing `List < String >` instead of `List<String>`. Distinguishing generics from comparisons requires parser context the token stream doesn't have. I left this for a future version — it's cosmetically imperfect but functionally correct.

## Concurrency by Accident

The LSP server uses `CompletableFuture.supplyAsync()` for every request, meaning any two requests can execute on different threads simultaneously. The existing synchronization looked deliberate:

- `SemanticAnalyzer.exclusively()` — a `static synchronized` method that serializes all JavaParser analysis
- `ConcurrentHashMap` for document storage and the document cache
- A single-threaded `ScheduledExecutorService` in `DocumentChecker` for diagnostics

![Thread safety layers in the MVEL LSP](images/thread-safety-layers.svg)

But there were zero tests verifying any of this. The `Mvel3Document` class has a lazily-initialized `tree` field — not synchronized, but protected incidentally by `exclusively()` since every method that touches it runs inside that lock. Methods that bypass the lock (`foldingRanges`, `selectionRanges`, `format`, `semanticTokensFull`) don't touch `tree` — they use the lexer directly.

I wrote tests for concurrent hover, concurrent completion, document changes during analysis, mixed operations across documents, rapid-fire edits, and a 16-thread contention test with a 60-second deadlock timeout. Everything passed on the first run. The architecture is sound — the serialization was designed, not accidental. But "designed" and "tested" are different things, and now we have both.

## What's Next

Five items remain in the queue. The next substantial one is cross-file type resolution — the LSP currently resolves types within a single document only. That needs its own design session before implementation: multi-document type solving, cross-file references, cross-file rename. The token-stream formatter and the thread safety tests both needed to land first, because cross-file work adds shared mutable state that the formatter will format and the concurrent requests will race on.
