## mvel-lsp

Language Server Protocol (LSP) implementation for [MVEL3](https://github.com/mvel/mvel) (MVFLEX Expression Language 3), providing code completion support in VS Code.

### Features

Completion works in compilation units (a package, imports, types) and in scripts (statements or one expression with nothing around them), also while the code does not parse yet.

- Variables, parameters, pattern variables, fields and methods that can be named where the caret is, the nearest first and with their type
- Keywords, where the grammar allows them, including MVEL's `modify` and `with` and the named operators `in`, `contains`, `matches`, `soundslike` and `strsim`
- Types (imported classes, and those that the document declares) where a type or a value can start, after `new`, and in an inline cast `expression#ClassName#`
- Methods, fields and properties after `.`, the null-safe `?.` and the non-null assertion `!.`; static members after a type name
- The blocks `modify (target) { }` and `with (target) { }` as snippets
- Properties and fields before methods, and what every object has, like `wait` and `notify`, last
- Property access syntax sugar (e.g. `name` for `getName()`/`setName()`)
- Members of what MVEL's own syntax gives:
  - list literals `[1, 2]`, map literals `["a": 1]`, and `var[]` arrays
  - tuples `("ann", 41)`, also taken apart with `var (name, age) = ...`
  - ranges `1..10`, `1..<10` and progressions `0..100 step 5`; slices `names[1..3]` and positions from the end `names[^1]`
  - the elvis operator `a ?: b`, the uncertainty operator `120 ± 5`, `BigDecimal` and `BigInteger` literals `19.99B` and `12I`
  - inline casts `expression#ClassName#`
  - numbers with a unit `10km` and hash tags `100#EUR`: what the function `km` returns if the document imports it, otherwise a `Quantity`
- Properties of the target inside `with (target) { ... }`, `modify (target) { ... }` and `target{ ... }`
- Properties that an OOPath can step to, after `root./` and `root./step/`
- Types that are not imported yet: accepting `LocalDate` adds the import, or writes `java.time.LocalDate` in a script, which has no imports; `LoDa` finds it too. In an `import`, the packages, the types and the static members
- What a name is, with its type and its Javadoc, when the mouse is over it; the parameters of a call while its arguments are typed; the Javadoc of what completion offers. It comes from the sources of the project, from the `-sources.jar` of a library if it is downloaded, and from the `src.zip` of the JDK
- Go to definition, also into the sources of a library or of the JDK; the uses of a name in the document; the outline
- Rename for what the document declares. It changes this document only, and it is refused, with the reason, if a use could be missed or if something else would be meant afterwards
- Syntax errors, as MVEL's own parser finds them, are shown while you type
- Type errors are shown too: unknown names, members and types, values of the wrong type, wrong arguments, a missing `return`. The document is translated with MVEL's own rewriter and checked by the Java compiler, so this needs a JDK, not only a JRE. What a script does not declare is taken to come from the application and is no error
- Quick fixes: import an unknown type, insert a missing `;`
- Syntax highlighting of MVEL3, including the syntax above, numbers with a unit (`10km`) and hash tags (`100#EUR`)

Types come from the JDK, from MVEL and from the project that the file belongs to: the nearest folder above it with a `pom.xml` or a Gradle build file. Its Java sources and compiled classes, and those of the other modules of the build, are used as they are. For the libraries the server asks Maven or Gradle once, in the background.

| Setting | |
|---|---|
| `mvel3.java.home` | The Java that runs the language server (default: `java.home`, `JAVA_HOME`, or the `java` of the path) |
| `mvel3.project.detect` | Whether Maven or Gradle may be run to find the libraries (default: `true`) |
| `mvel3.project.classPath` | More jars and folders of classes; `lib/*` is every jar in `lib` |
| `mvel3.project.sourcePath` | More folders of Java sources |

What the server finds, and why it may not find something, is in the output channel *MVel3 Language Server*. Because it runs the build of a project, the extension is off in workspaces that are not trusted.

Not there yet:

- What Lombok or another annotation processor generates is only known from compiled classes
- Rename and the uses of a name look at one document only

### Requirements

- Java 17 or later; a JDK for type errors

### Installation

1. Download the `.vsix` file from the [GitHub Releases](https://github.com/tkobayas/mvel-lsp/releases) page
2. In VS Code, open the Command Palette (`Ctrl+Shift+P`) and run `Extensions: Install from VSIX...`
3. Select the downloaded `.vsix` file

### Building from Source

```bash
mvn clean package
cd client
npm install
npm run pack:dev    # generates .vsix in client/dist/
```

### Components

- `mvel3-completion` – Code completion engine for MVEL3
- `mvel3-lsp-server` – LSP server that exposes the code completion functionality
- `client` – VS Code extension `vscode-extension-mvel3-editor`

See [Developer_Notes.md](Developer_Notes.md) for development and debugging instructions.

### License

[Apache License 2.0](LICENSE)
