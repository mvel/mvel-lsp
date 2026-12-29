---
layout: post
title: "MVEL3 Meets IntelliJ"
date: 2026-12-29
entry_type: note
subtype: diary
projects: [mvel/mvel-lsp]
tags: [intellij, lsp4ij, plugin, ide-support]
series: issue-028-intellij-plugin-lsp4ij
---

# MVEL3 Meets IntelliJ

The MVEL3 LSP server has been VS Code-only since it was built. That was
fine for proving the language server worked, but IntelliJ has the larger
share of Java developers — the people most likely to write MVEL. Time to
fix that.

RedHat's LSP4IJ framework does for IntelliJ what VS Code does natively:
takes any LSP server and wires it into the IDE's completion, hover,
diagnostics, rename, and navigation features. The plugin's job is thin —
launch the server process, register file mappings, and get out of the
way.

## What the plugin does

The `intellij-plugin` module lives inside the `mvel-lsp` repo alongside
the VS Code client. It's a Gradle project (IntelliJ plugins require
Gradle) sitting next to Maven modules, so the two build systems are
independent. CI runs Maven first to produce the server JAR, then Gradle
to build the plugin.

![Plugin architecture](images/intellij-plugin-architecture.svg)

Six production classes, two of which contain all the interesting logic:

**`JavaResolver`** handles Java home detection and version parsing. The
resolution chain mirrors the VS Code extension: check the plugin's
`mvel3.java.home` setting first, fall back to the `JAVA_HOME`
environment variable, then fall back to `java` on `PATH`. Version
parsing handles both modern (`"17.0.2"`) and legacy (`"1.8.0_392"`)
format strings. This is extracted as a pure static utility with no
IntelliJ dependencies — 11 unit tests run in plain JUnit without the
platform test harness.

**`Mvel3InitOptions`** builds the JSON structure the server expects for
initialization options. The VS Code extension passes `mvel3.java.home`,
`mvel3.project.detect`, `mvel3.project.classPath`, and
`mvel3.project.sourcePath` — the IntelliJ plugin does the same. Another
pure static utility, 6 unit tests.

The remaining four classes are framework glue:
`Mvel3LanguageServerFactory` creates the connection provider and
language client. `Mvel3CommandServerProvider` builds the
`java -jar server.jar` command. `Mvel3LanguageClient` passes settings
as initialization options and triggers configuration pushes when the
server starts. `Mvel3SettingsConfigurable` provides the Settings UI
panel under Tools → MVEL3.

## The fileNamePatternMapping discovery

The original plan was to register a custom `FileType` for `.mvel` files
and use LSP4IJ's `languageMapping` to connect them to the server. I
found — after reading LSP4IJ's developer guide rather than guessing —
that a custom FileType overrides TextMate-based syntax highlighting.
LSP4IJ's docs are explicit about this: use `fileNamePatternMapping`
instead to preserve TextMate coloring.

This matters because the LSP server takes a few seconds to start. With
TextMate, the user gets instant keyword and string highlighting the
moment they open a `.mvel` file. Semantic tokens from the server add
richer type-aware coloring once it's ready. Without TextMate, the file
sits as plain text until the server initialises.

![Highlighting layers](images/intellij-highlighting-layers.svg)

The TextMate grammar is the same `mvel3.tmLanguage.json` the VS Code
extension uses, copied into the plugin distribution and registered via
IntelliJ's `textmate.bundleProvider` extension point. A
`Mvel3TextMateBundleProvider` class points to the bundle directory
inside the plugin's install path.

## The build chain

This is a mixed-build-system project — the first in the MVEL family.
The server JAR comes from Maven. The plugin comes from Gradle. The
Gradle build copies the fat JAR into the plugin distribution at build
time, and a fail-fast check ensures a clear error if someone runs Gradle
without building the server first.

![Build pipeline](images/intellij-plugin-build-pipeline.svg)

The final ZIP has three directories: `lib/` for the plugin JAR,
`server/` for the LSP server JAR, and `textmate/` for the grammar
bundle. IntelliJ installs it from disk or (eventually) from the
JetBrains Marketplace.

One friction point: JDK compatibility. The IntelliJ Platform Gradle
Plugin downloads a full IDE for compilation, which on macOS comes as a
DMG. The DMG extraction failed repeatedly with `rsync` errors — an
apparent incompatibility between the plugin version and macOS. I
worked around it by pointing Gradle at the locally installed IntelliJ
instead of downloading one. Good enough for local development; CI will
need a Linux runner where the download works as a tar.gz.

## What's next

The plugin builds and produces a valid distribution ZIP. Manual smoke
testing in IntelliJ is the next step — install from disk, open a
`.mvel` file, and verify the full chain: TextMate highlighting on open,
LSP features after server start, settings panel under Tools.

One gap the review surfaced: `JavaResolver.majorVersion()` is tested
but not wired into the server provider. If a user configures Java 11,
the server JAR (compiled for 17+) crashes with
`UnsupportedClassVersionError` instead of showing a clear error message.
That's filed as #37 — a small follow-up to validate the Java version
before launch and show a notification if it's too old.
