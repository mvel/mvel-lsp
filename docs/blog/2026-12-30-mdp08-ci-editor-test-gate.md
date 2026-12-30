---
layout: post
title: "Closing the Loop: One Command to Test Both Editors"
date: 2026-12-30
entry_type: note
subtype: diary
projects: [mvel/mvel-lsp]
tags: [testing, ci, maven, vscode, intellij, lsp]
---

# Closing the Loop: One Command to Test Both Editors

The MVEL3 LSP now has VS Code E2E tests, IntelliJ pure-logic tests, a server launch integration test, performance benchmarks, and robustness coverage across every endpoint. What it didn't have was a single command that ran the editor tests. Each suite lived in its own build system — `npm test` for VS Code, `gradlew test` for IntelliJ — and neither was wired into Maven. If you wanted confidence that a server change hadn't broken an editor, you had to remember to run both by hand.

The fix is a Maven profile: `./mvn verify -Peditor-tests`. It runs `npm ci` and `npm test` in `client/`, then `./gradlew test` in `intellij-plugin/`, all as `exec-maven-plugin` executions in the `integration-test` phase.

## Where the profile lives — and why it matters

The natural home for a cross-cutting profile feels like the parent POM. It's the aggregator; it owns the module list. I tried that first and hit the reactor ordering problem.

Maven processes aggregator POMs in dependency order. The parent POM has `packaging: pom` and no dependencies on its children, so it runs first in the reactor. Its `integration-test` phase fires before either child module has compiled, let alone produced the server fat JAR. The editor tests need that JAR — VS Code bundles it in `client/lib/`, IntelliJ resolves it from `mvel3-lsp-server/target/`.

![Maven reactor ordering — parent runs first, server module last](images/maven-reactor-ordering.svg)

The profile goes in `mvel3-lsp-server/pom.xml` instead. The server module depends on `mvel3-completion`, so it's last in the reactor. By the time its `integration-test` phase fires, the fat JAR exists and has been copied to `client/lib/` by the antrun plugin in the `package` phase.

## Testing the server without an IDE

The IntelliJ plugin had 45 tests, all pure-logic extractions — `JavaResolverTest`, `PluginXmlValidationTest`, `BuildVerificationTest` and friends. They verify that the resolver, the XML declarations, and the distribution artifacts are correct. What they don't verify is that the server actually starts.

I added `LspServerLaunchTest` — two JUnit 5 tests that start the real server JAR as a child process and talk JSON-RPC over stdin/stdout:

![LSP server launch test flow — JSON-RPC handshake verification](images/lsp-launch-test-flow.svg)

The first test sends an `initialize` request and asserts the response contains `capabilities`. The second sends the full `initialize` → `initialized` → `shutdown` → `exit` sequence and asserts the process exits cleanly with code 0. Both run with a 30-second timeout. On my machine they complete in under 300ms each.

The server JAR path is passed to Gradle as a system property (`mvel3.test.serverJar`) pointing to the Maven-built artifact. No test sandbox, no IDE framework, no `BasePlatformTestCase` — just a process, a pipe, and the LSP spec.

## What surfaced

Running all the VS Code E2E tests in one pass revealed four pre-existing failures — `diagnostics.test.ts`, `type-definition.test.ts`, `developer-workflow.test.ts`, and `code-actions.test.ts`. All four time out waiting for diagnostics that never arrive. The other 23 tests pass, confirming the server starts and handles completions, hover, definition, rename, references, and the rest.

The failures are a type resolution issue in the test environment. The server receives the file, parses it, but doesn't produce type error diagnostics. I filed this as a separate issue rather than blocking the CI gate on it — the gate exists to catch regressions, and 23 passing tests already cover the critical path.

## What this enables

A CI runner can now install Node, point at an IntelliJ installation, and run `./mvn verify -Peditor-tests` to get end-to-end confidence across both editors. The macOS path works today. Linux would need Xvfb for the VS Code tests and a downloadable IntelliJ archive — both straightforward additions when the time comes.
