---
layout: post
title: "The Tests That Tested Nothing"
date: 2026-12-30
entry_type: note
subtype: diary
projects: [mvel/mvel-lsp]
tags: [testing, diagnostics, type-coercion, mvel]
---

# The Tests That Tested Nothing

Four VS Code E2E tests had been failing since they were written. All four waited for type error diagnostics that never arrived. The server produced zero. The obvious hypothesis: something in the headless test environment breaks the diagnostics pipeline — a missing JDK compiler, a classpath gap, a timing race.

The obvious hypothesis was wrong.

## Chasing the wrong bug

I started where you'd start: tracing the diagnostics code path. `DocumentChecker` schedules a background check on `didOpen`. That check calls `SyntaxErrors.of()`, then `TypeErrors.of()`. `TypeErrors` translates MVEL to Java via `MvelToJava`, compiles the generated Java with `javac` via `JavaCheck`, and maps the compiler errors back to MVEL positions.

The JUnit tests for all of this pass — 151 of them. So I built a standalone test: a Python script that starts the server JAR as a child process, sends raw LSP messages over stdin/stdout, and captures the `publishDiagnostics` notification. Same zero diagnostics. That ruled out VS Code as the culprit — the server itself wasn't producing them.

![Investigation path — narrowing from VS Code to server to specific error types](images/diagnostics-investigation-path.svg)

Then I tested a script-style document (`var name = "Ann"; name.size();`). One diagnostic, immediately. The class-style documents from the test fixtures? Zero.

Then I tested different error types inside class methods. `int i = 3.5` — lossy conversion — produced a diagnostic. `boolean b = "yes"` — type mismatch — produced a diagnostic. But `int count = "not a number"` — the exact error from the test fixture — produced nothing.

## The root cause: MVEL coerces String ↔ numeric

I used reflection to inspect what `MvelToJava.print()` actually generates. The answer was right there in the output:

```java
// What the test fixture says:
int count = "not a number";

// What MvelToJava generates for javac:
int count = Integer.parseInt("not a number");
```

MVEL supports implicit type coercion at runtime. When you assign a String to an int, MVEL's compiler will attempt to parse it. `MvelToJava` mirrors this by wrapping the assignment in `Integer.parseInt()`. The generated Java compiles cleanly — there's nothing for `javac` to report.

The same applies to `String name = 42`, which becomes `String.valueOf(42)`. And `double d = "3.14"` becomes `Double.parseDouble("3.14")`.

![MvelToJava type coercion — which assignments are rewritten and which pass through unchanged](images/mvel-type-coercion-flow.svg)

The coercion only applies to String ↔ numeric primitives inside method bodies. `boolean`, arrays, and object types pass through unchanged — `javac` catches those. And field initialisers aren't coerced either, which is why `int i = "hello"` at field level produces a diagnostic but the same assignment inside a method body doesn't.

The existing JUnit test `noErrorInOrdinary` explicitly lists `int age = "41"` as something that should produce **no** error. The server was working exactly as designed. The test fixtures were using "errors" that MVEL intentionally accepts.

## The fix

I changed the test fixtures to use type errors that MVEL actually rejects:

- `boolean valid = "not a boolean"` — String cannot be converted to boolean (no coercion for boolean)
- `name.size()` — 'size' is not a method of String

I also added a local `Address` class to `types.mvel` so the type-definition test could resolve a type defined in the same file, rather than trying to find JDK source for `java.util.List`.

All 27 VS Code E2E tests pass. All 151 JUnit tests still pass.

## What made this hard to see

The failing tests had been there since the test suite was created. They failed consistently and silently — `waitForDiagnostics` polling for 15 seconds, finding zero, timing out. When every run looks the same, it reads as an environment problem, not a logic error.

The real tell was the asymmetry between error types. Once I saw `int i = 3.5` produce a diagnostic but `int i = "hello"` not, the question changed from "why doesn't the server produce diagnostics?" to "what does the server do with this specific assignment?" That question has a concrete answer in `MvelToJava.print()`.

A language server that compiles a translated representation of its source language will have blind spots wherever the translation legitimately differs from the source. Those blind spots don't show up in unit tests that test the translator directly — they show up in integration tests that assume the source-level semantics are preserved.
