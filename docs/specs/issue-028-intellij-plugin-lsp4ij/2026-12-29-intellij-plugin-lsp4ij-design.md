# IntelliJ Plugin for MVEL3 via LSP4IJ — Design Spec

**Issue:** mvel/mvel-lsp#28
**Branch:** issue-028-intellij-plugin-lsp4ij
**Date:** 2026-12-29

## Problem

No IntelliJ/JetBrains IDE support exists for MVEL3. IntelliJ has the largest
market share among Java developers. A VS Code extension already exists and
wraps the LSP server — an equivalent IntelliJ plugin is needed for feature
parity across editors.

## Solution

A Gradle-based IntelliJ plugin module inside the `mvel-lsp` repo, using
RedHat's LSP4IJ framework to wrap the existing `mvel3-lsp-server` JAR.
LSP4IJ handles all LSP protocol integration automatically — the plugin's
responsibility is limited to launching the server process, registering file
types, bundling the TextMate grammar, and exposing settings.

## Architecture

### Module Layout

```
mvel-lsp/
  mvel3-completion/              (existing, Maven)
  mvel3-lsp-server/              (existing, Maven)
  client/                        (existing, VS Code extension)
  intellij-plugin/               (new, Gradle)
    build.gradle.kts
    settings.gradle.kts
    gradle/
      wrapper/
        gradle-wrapper.jar
        gradle-wrapper.properties
    gradlew
    gradlew.bat
    src/main/java/org/mvel/intellij/
      Mvel3LanguageServerFactory.java
      Mvel3CommandServerProvider.java
      Mvel3LanguageClient.java
      Mvel3SettingsConfigurable.java
      Mvel3SettingsState.java
      Mvel3InitOptions.java
      Mvel3TextMateBundleProvider.java
      JavaResolver.java
    src/main/resources/
      META-INF/plugin.xml
      textmate/
        package.json
        syntaxes/mvel3.tmLanguage.json
      icons/mvel.svg
```

The Maven parent POM (`mvel-lsp/pom.xml`) does not list `intellij-plugin`
as a module. The two build systems are independent — Maven builds the
server JAR, Gradle builds the plugin.

### Components

#### 1. Mvel3LanguageServerFactory

Implements `com.redhat.devtools.lsp4ij.LanguageServerFactory`.

- `createConnectionProvider()` — returns a `Mvel3CommandServerProvider`
  configured with the current settings (Java path, initialization options)
- Called by LSP4IJ when a `.mvel` file is opened

#### 2. Mvel3CommandServerProvider

Extends `com.redhat.devtools.lsp4ij.server.ProcessStreamConnectionProvider`.

Responsibilities:
- Build the server launch command: `[java-path, -jar, server-jar-path]`
- Resolve Java executable: plugin settings → `JAVA_HOME` env → PATH `java`
- Validate Java version (17+), show error notification if too old
- Locate the bundled `mvel3-lsp-server-jar-with-dependencies.jar` from the
  plugin's lib directory
- Provide initialization options as a JSON object matching the `mvel3.*`
  settings structure the server expects:
  ```json
  {
    "mvel3": {
      "java": { "home": "..." },
      "project": {
        "detect": true,
        "classPath": [...],
        "sourcePath": [...]
      }
    }
  }
  ```

Java home resolution order (mirrors VS Code extension):
1. Plugin setting `mvel3.java.home`
2. Environment variable `JAVA_HOME`
3. `java` on PATH

#### 3. Mvel3SettingsState

Application-level persistent state using IntelliJ's `PersistentStateComponent`.

Fields:
- `javaHome: String` — path to JDK (empty = auto-detect)
- `projectDetect: boolean` — run Maven/Gradle for classpath (default: true)
- `classPath: List<String>` — additional JARs/class folders
- `sourcePath: List<String>` — additional Java source folders

#### 4. Mvel3SettingsConfigurable

`Configurable` implementation for the Settings UI panel under
Tools → MVEL3. Provides:
- Java home text field with file chooser button
- Project detection checkbox
- Classpath list editor (add/remove paths with file chooser)
- Sourcepath list editor (add/remove paths with file chooser)

#### 5. JavaResolver

Pure static utility (no IntelliJ dependency) for Java executable
resolution and version parsing. Extracted for lightweight unit testing.

#### 6. Mvel3InitOptions

Pure static utility (no IntelliJ dependency) for constructing the
initialization options JSON object. Extracted for lightweight unit testing.

#### 7. Mvel3TextMateBundleProvider

Implements `TextMateBundleProvider` to register the TextMate grammar bundle.

#### 8. File association

Uses LSP4IJ's `fileNamePatternMapping` extension point (not a custom
FileType) to map `*.mvel` files to the server. This preserves TextMate-
based syntax highlighting — a custom FileType would override it.

### plugin.xml

```xml
<idea-plugin>
    <id>org.mvel.intellij</id>
    <name>MVEL3</name>
    <vendor>MVEL</vendor>
    <description>MVEL3 language support via Language Server Protocol</description>

    <depends>com.intellij.modules.platform</depends>
    <depends>com.redhat.devtools.lsp4ij</depends>

    <extensions defaultExtensionNs="com.redhat.devtools.lsp4ij">
        <server id="org.mvel.intellij.server"
                name="MVEL3"
                factoryClass="org.mvel.intellij.Mvel3LanguageServerFactory">
            <description><![CDATA[
                MVEL3 language server providing completion, hover,
                diagnostics, rename, and more for .mvel files.
            ]]></description>
        </server>
        <languageMapping language="mvel3"
                         serverId="org.mvel.intellij.server"/>
    </extensions>

    <extensions defaultExtensionNs="com.intellij">
        <fileType name="MVEL3"
                  implementationClass="org.mvel.intellij.Mvel3FileType"
                  fieldName="INSTANCE"
                  language="mvel3"
                  extensions="mvel"/>
        <applicationConfigurable
                parentId="tools"
                instance="org.mvel.intellij.Mvel3SettingsConfigurable"
                id="org.mvel.intellij.settings"
                displayName="MVEL3"/>
        <applicationService
                serviceImplementation="org.mvel.intellij.Mvel3SettingsState"/>
    </extensions>
</idea-plugin>
```

### TextMate Grammar

The existing `client/syntaxes/mvel3.tmLanguage.json` is copied into
`src/main/resources/textmate/`. It is registered via LSP4IJ's TextMate
integration (either through plugin.xml extension point or LSP4IJ's
automatic TextMate discovery for the registered language).

Registration in plugin.xml via the `com.redhat.devtools.lsp4ij` extension
namespace's `textMateGrammarMapping` or via IntelliJ's built-in TextMate
bundle support (`com.intellij.textmate.bundle`). The exact extension point
name will be confirmed during implementation by checking the LSP4IJ source.

This provides instant syntax highlighting on file open, before the LSP
server has started. Once the server is ready, semantic tokens from the
LSP server overlay richer type-aware coloring.

### Gradle Build

`build.gradle.kts` uses the `org.jetbrains.intellij.platform` Gradle
plugin (the current IntelliJ Platform Gradle Plugin 2.x).

Key configuration:
- Target IntelliJ platform: IC (Community) 2024.1+ (LSP4IJ's minimum)
- Plugin dependency: `com.redhat.devtools.lsp4ij` from JetBrains Marketplace
- Copy task: copies `../mvel3-lsp-server/target/mvel3-lsp-server-jar-with-dependencies.jar`
  into `lib/` before plugin assembly
- Java target: 17

### JAR Bundling

The fat JAR (`mvel3-lsp-server-jar-with-dependencies.jar`) is bundled
inside the plugin distribution. The Gradle build copies it from the
sibling Maven module's `target/` directory. This means:

1. Maven build must run first (`./mvn clean install` from mvel-lsp root)
2. Gradle build runs second (`./gradlew buildPlugin` from intellij-plugin/)
3. CI pipeline enforces this ordering

The bundled JAR lives in the plugin's `lib/` directory at runtime.
`Mvel3CommandServerProvider` locates it via the plugin's class loader
or `PathManager`.

### File Watchers

No explicit file watcher configuration is needed in the plugin. The LSP
server already:
- Advertises workspace folder support
- Handles `workspace/didChangeWorkspaceFolders` notifications
- Processes file change events for `.mvel`, `.java`, `.class`, `.jar`,
  `pom.xml`, and Gradle files

LSP4IJ sends these notifications to the server automatically.

## LSP Feature Coverage

All features are provided by the existing LSP server and routed by LSP4IJ
automatically. No plugin-side implementation is needed for any of these:

| Feature | Server capability | LSP4IJ support |
|---------|-------------------|----------------|
| Completion | yes (with resolve) | automatic |
| Hover | yes | automatic |
| Go to Definition | yes | automatic |
| Go to Type Definition | yes | automatic |
| Find References | yes | automatic |
| Document Highlight | yes | automatic |
| Document Symbols | yes | automatic |
| Workspace Symbols | yes | automatic |
| Code Actions (QuickFix) | yes | automatic |
| Rename (with prepare) | yes | automatic |
| Signature Help | yes | automatic |
| Folding Ranges | yes | automatic |
| Selection Ranges | yes | automatic |
| Inlay Hints | yes | automatic |
| Semantic Tokens | yes | automatic |
| Formatting | yes | automatic |
| Range Formatting | yes | automatic |
| Diagnostics | yes (via publishDiagnostics) | automatic |

## Out of Scope

- Run configurations for MVEL scripts
- Debugger integration
- MVEL-specific inspections beyond what the LSP provides
- JetBrains Marketplace publishing (future work)
- Automated plugin testing (future — #32 performance benchmarks may inform)

## Testing Strategy

- Manual smoke test: install plugin in IntelliJ, open a `.mvel` file,
  verify syntax highlighting, completion, hover, go-to-definition work
- Verify settings persistence: change Java home, restart IDE, confirm
  setting is preserved
- Verify error handling: misconfigured Java home shows user-facing error
- Build verification: CI builds the plugin ZIP successfully

## References

- mvel-lsp/mvel3-lsp-server/src/main/java/org/mvel3/lsp/server/Main.java — stdio launcher
- mvel-lsp/mvel3-lsp-server/src/main/java/org/mvel3/lsp/server/Mvel3LspServer.java:81-126 — server capabilities
- mvel-lsp/client/src/extension.ts — VS Code extension (reference implementation)
- mvel-lsp/client/src/java.ts — Java home detection logic
- mvel-lsp/client/package.json:36-67 — VS Code settings schema
- mvel-lsp/client/syntaxes/mvel3.tmLanguage.json — TextMate grammar
- mvel-all/docs/pipeline.yaml — build pipeline (L0→L1→L2)
- LSP4IJ GitHub: github.com/redhat-developer/lsp4ij
