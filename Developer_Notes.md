# Developer notes
## Precompiled-server - no debug
1. package server side code with `mvn clean package`
2. goto `client` directory
3. issue `npm install`
4. issue `code .` to start VSCode in that directory
5. inside VSCode, select `Run and Debug` (Ctrl+Shift+D) and then start `Run Extension`
6. a new `Extension Development Host` window will appear, with `mvel` extension enabled
7. to "debug" server-side event, add `server.getClient().logMessage(new MessageParams(MessageType.Log, {text}));` in server-side code; the text appears in the `MVel3 Language Server` channel of the Output view. `showMessage` opens a pop-up instead, which is too much for anything that happens at every request

## Connected remote server - debug
1. package server side code with `mvn clean package`
2. start server with `Mvel3LspTCPLauncher` from IDE on debug mode; this will start the LSP-server listening on port `9925`
3. goto `client` directory
4. issue `npm install`
5. issue `code .` to start VSCode in that directory
6. inside VSCode, select `Run and Debug` (Ctrl+Shift+D) and then start `Debug Extension`
7. the extensions will establish a connection to the server running at port `9925`
8. a new `Extension Development Host` window will appear, with `mvel` extension enabled
9. to "debug" server-side event, add breakpoints in server-side code

## Build Mvel3 Editor Extension for VSCode
Under `client` directory, run:
```bash
npm install
npm run pack:dev
```
vsix file will be generated in `dist` directory.

## Run tests
For server-side tests, run `mvn test` in the root directory.

For client-side tests, goto `client` directory and run:
```bash
npm install
npm test
```
`npm test` starts VS Code with the extension (it downloads VS Code the first time) and needs the server jar, which `mvn package` copies to `client/lib`.

The tests of the syntax highlighting and of the start do not need VS Code or the server:
```bash
npm run test:grammar
npm run test:unit
```
The first runs the grammar `client/syntaxes/mvel3.tmLanguage.json` with the tokenizer that VS Code uses. Add a test there before changing the grammar. The second tests how Java is found.

## How completion works
`Mvel3CompletionHelper` looks at the tokens before the caret (`CaretContext`) and decides what is asked for:

- after `.`, `?.`, `!.`, and in an OOPath or a `with`/`modify` block, a type is needed. A marker name is put into the document at the caret, the document is parsed by MVEL's own parser and converted to its AST, and the type before the marker is resolved with the symbol solver (`SemanticAnalyzer`, `CompletionTypeExtractor`). If the document does not parse with the marker, it is tried again with the statement ended at the caret, and then with everything after the caret cut off and the open brackets closed.
- anywhere else, antlr4-c3 walks the grammar along the tokens to find the words that can follow (`GrammarCandidates`).

The words and operators of the language are read from the lexer's vocabulary (`Tokens`), so a new keyword in MVEL's grammar is offered without a change here. A new kind of expression needs its type in `CompletionTypeExtractor` if MVEL's `MvelTypeExtractor` does not give one, and a test in `mvel3-completion/src/test/java/org/mvel3/completion`, one test class per area of the language.

## How type errors are found
`TypeErrors` is the entry. If a document parses, `MvelToJava` lets MVEL's `MVELToJavaRewriter` rewrite it, one statement after the other, so that a statement that cannot be rewritten is left out alone. `MarkedJava` prints the result with comments that say where each part is in the document, `JavaCheck` runs `javac` on it in memory, and `JavaMessages` says the errors in the words of the document. Only codes of `javac` that are listed there are reported.

A false error is worse than a missing one. So an error is dropped if the statement is valid Java as it is written (then the rewriter made the mistake), and unknown types are not reported while the class path is not known. To look for false errors, run it on Java sources: they are valid MVEL.

## Debug logging
### Enable antlr4-c3 debug logging
Edit `mvel3-completion/src/test/resources/logging.properties` for `com.vmware.antlr4c3.level` to `FINE`. (But revisit when upgrading antlr4-c3 version, as the logging library may have changed.)

### Enable debug logging for VSCODE extension
`mvel3-lsp-server/src/main/resources/logback.xml` is included in `mvel3-lsp-server-jar-with-dependencies.jar`, so `logs/mvel3-lsp-server.log` is created under the current working directory. Confirmed with unit tests and actual VSCODE extension run. However `npm test` does not seem to create the log file; need to investigate further.