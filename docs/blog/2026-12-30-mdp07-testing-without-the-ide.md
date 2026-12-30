---
layout: post
title: "Testing Without the IDE"
date: 2026-12-30
entry_type: note
subtype: diary
projects: [mvel/mvel-lsp]
tags: [intellij, testing, lsp4ij, plugin]
series: issue-028-intellij-plugin-lsp4ij
---

# Testing Without the IDE

The IntelliJ plugin (#28) shipped with 17 unit tests for the pure logic — Java resolution and init options. Everything else was wired through IntelliJ's extension points and LSP4IJ's framework, and the conventional way to test it is `BasePlatformTestCase`: spin up a headless IDE, register the services, exercise the UI. Each test class adds 10–30 seconds of startup. For a plugin with eight source files, that's a poor trade.

I wanted to cover all seven acceptance areas from #38 — plugin load, TextMate activation, server launch, LSP features, settings round-trip, settings persistence, error paths — without paying the platform tax.

## The extraction pattern

The core idea is old but underused in plugin development: if the logic worth testing is tangled with platform calls, untangle it. Three classes had testable logic locked behind `ApplicationManager.getApplication().getService()` or `PluginManagerCore.getPlugin()`.

![Pure logic extraction pattern](images/pure-logic-extraction.svg)

`Mvel3CommandServerProvider` assembled the launch command inside its constructor — settings lookup, environment variable read, Java resolution, JAR path, and `setCommands()` all in one chain. Extracting `buildCommands(String javaHome, String envJavaHome, Path serverJar)` as a static method broke the chain. The constructor still calls it, but tests call it directly with controlled inputs.

Same pattern for `Mvel3LanguageClient.createSettings()`: the null-fallback logic and field pass-through to `Mvel3InitOptions.build()` became `buildSettings(Mvel3SettingsState state)`. And `Mvel3SettingsConfigurable.getTableEntries()` just needed its visibility opened from `private` to package.

Three changes, zero behavioral difference at runtime. Every call site is identical. The only thing that changed is that tests can reach the logic.

## What the tests actually verify

![Test coverage map](images/test-coverage-map.svg)

The plugin.xml validation test is the one I find most interesting. It parses the XML at test time and cross-checks every ID: does the server element's `id` match the `fileNamePatternMapping`'s `serverId`? Does every `factoryClass`, `instance`, and `serviceImplementation` attribute name a class that actually exists on the classpath? A single-character mismatch in any of these silently disables the entire LSP integration — no error, no warning, just a `.mvel` file that opens with no language support. The test catches that for the cost of a DOM parse.

The TextMate grammar test does something similar: it compares the plugin's bundled grammar against the canonical VS Code copy byte-for-byte. Grammar drift between editors is the kind of bug that's invisible until a user reports that highlighting differs between VS Code and IntelliJ.

The build verification tests open the plugin JAR as a filesystem and check that `META-INF/plugin.xml`, `icons/mvel.svg`, and the TextMate grammar are all present. If the Gradle `prepareSandbox` task configuration drifts, these catch it before a user gets a broken distribution.

## What's not covered

The full integration path — LSP4IJ receiving the factory, spawning the server process, negotiating capabilities — can't be tested without the platform. The VS Code E2E suite (#31) covers the LSP protocol end-to-end; what's missing is an IntelliJ-specific integration test that verifies the LSP4IJ wiring. That would require `BasePlatformTestCase` and its startup cost, and the return is low: the wiring is four lines of XML plus a factory that returns `new Mvel3CommandServerProvider()`. If the XML is valid and the classes exist — which the tests do verify — the wiring works.

The settings configurable UI contract (`isModified`/`apply`/`reset`) is also untested at the integration level. The extracted `getTableEntries` logic is covered, but the full round-trip through `Mvel3SettingsState.getInstance()` needs a registered service. This is low risk — it's standard IntelliJ framework wiring — but it's a gap I'd close if the platform harness were already in place for other reasons.

