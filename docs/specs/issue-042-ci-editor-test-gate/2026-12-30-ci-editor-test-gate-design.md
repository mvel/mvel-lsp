# CI Editor Test Gate — Design

**Issue:** mvel/mvel-lsp#42
**Date:** 2026-12-30
**Scale:** S | **Complexity:** Med

## Summary

Wire existing VS Code and IntelliJ test suites into the Maven build via
an `editor-tests` profile so that `./mvn verify -Peditor-tests` runs both
editor test suites after the server JAR is built.

## Changes

### 1. `editor-tests` Maven profile (parent POM)

Add a profile `editor-tests` with two `exec-maven-plugin` executions in
the `integration-test` phase:

**VS Code execution:**
1. `npm ci` in `client/` — install dependencies from lockfile
2. `npm test` in `client/` — compiles TS (pretest), downloads VS Code
   via `@vscode/test-electron`, runs 19 E2E tests headlessly

**IntelliJ execution:**
1. `./gradlew test` in `intellij-plugin/` — runs all JUnit 5 tests
   (existing pure-logic tests + new platform test)

Both executions run after `package` phase, so the server fat JAR exists
in `mvel3-lsp-server/target/` and has been copied to `client/lib/`.

### 2. IntelliJ platform test

**build.gradle.kts changes:**
- Add `testFramework(TestFrameworkType.Platform)` to `intellijPlatform`
  dependencies block

**New test: `Mvel3PlatformIntegrationTest`**

Extends `BasePlatformTestCase`. Verifies:

1. TextMate bundle provider extension point is registered
2. LSP server factory extension point is registered
3. Server command provider builds a valid command list pointing to the
   server JAR
4. LSP server process starts successfully, responds to `initialize`
   request, then shuts down cleanly

Test fixture: a lightweight project with a single `.mvel` file.

### 3. No other changes

Existing module structure, build order, and test infrastructure unchanged.
`mvn install` without `-Peditor-tests` behaves exactly as before.

## Invocation

```bash
./mvn verify -Peditor-tests
```

## Platform constraints

- **macOS:** Works natively — VS Code test-electron runs headless,
  IntelliJ resolves from `/Applications/IntelliJ IDEA.app`
- **Linux (deferred):** VS Code needs Xvfb. IntelliJ needs a
  downloadable archive instead of local app path.

## Risks

| Risk | Mitigation |
|------|-----------|
| VS Code download (~200MB on first run) | CI caches; local devs pay once |
| Hardcoded IntelliJ path | macOS-only scope; Linux deferred |
| Platform test flakiness from slow IDE startup | Generous timeout on initialize handshake |

## References

- mvel/mvel-lsp#31 — VS Code E2E test suite (19 tests)
- mvel/mvel-lsp#38 — IntelliJ plugin E2E test suite (pure-logic tests)
- `client/src/test/runTest.ts` — VS Code test runner
- `intellij-plugin/build.gradle.kts` — IntelliJ plugin build config
- `mvel3-lsp-server/pom.xml` — server JAR assembly
