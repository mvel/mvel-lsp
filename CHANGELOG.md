# Changelog

## Unreleased

Brought up to the MVEL3 language as it is on the main branch of [mvel/mvel](https://github.com/mvel/mvel).

### Features
- Syntax errors are shown while you type, at the place where something is missing and in words; also a line without its `;` that MVEL would read together with the next one
- Type errors are shown while you type: unknown names, members and types, values and arguments of the wrong type, missing returns
- Quick fixes that import an unknown type or insert a missing `;`
- Local variables, parameters, pattern variables, fields and methods are offered where they can be used, with their type
- Go to definition, uses of a name in the document, outline, and rename in the document
- The members of the types that a document declares are completed if they are not public, too, and also in a document with several types
- Completion offers types that are not imported and adds the import, and completes the names in an import
- Numbers with a unit (`10km`) and hash tags (`100#EUR`) complete with the members of a quantity, or of what the imported function returns
- Snippets for `modify` and `with` blocks; properties come first in the list, and the methods of `Object` last
- A message says why nothing works if Java is missing or too old or the server is missing, and the setting `mvel3.java.home` chooses the Java
- Hover, signature help and Javadoc, read from the sources of the project, of its libraries and of the JDK
- The types of the project: its sources, its classes and, by asking Maven or Gradle, its libraries. The settings `mvel3.project.*` add to that or turn it off
- Completion in scripts: documents that are statements or one expression, without a class around them
- Completion in code that does not parse yet (#10), also when another statement is broken
- Members after the null-safe `?.` and the non-null assertion `!.`, and static members after a type name
- Members of list and map literals, `var[]` arrays, tuples, ranges, progressions, slices, the elvis and uncertainty operators, and `BigDecimal`/`BigInteger` literals
- Properties of the target inside `with`, `modify` and `target{ ... }` blocks
- Properties that an OOPath can step to
- Keywords are offered where the grammar allows them, including `modify`, `with` and the named operators `in`, `contains`, `matches`, `soundslike` and `strsim`
- Types are offered after `new` and where a value can start; nothing is offered inside comments and strings
- The editor asks for completion by itself after `.` and `#`
- Syntax highlighting of the whole language: keywords, MVEL's operators (`?.`, `!.`, `?:`, `**`, `±`, `..`, `..<`, `./`), inline casts, hash tags, `BigDecimal`, `BigInteger` and unit literals, text blocks, annotations

### Fixes
- Members after a call on a qualified type name, like `java.time.LocalDate.now().`
- The completion engine compiles against the current MVEL3 lexer again
- Completion no longer opens two pop-up messages per request; the same text goes to the output channel of the language server
- Brackets, comments and auto-closing pairs work in `.mvel` files: the extension named a language configuration file that did not exist
- Finding the keywords in a long document takes a fraction of a second instead of seconds

## 3.0.0-alpha1

Initial alpha release of the MVEL3 Language Server and VS Code extension.

### Features
- Code completion for MVEL3 keywords
- Type completion for imported classes
- Method and field completion after `.` access
- Property access syntax sugar (e.g. `name` for `getName()`/`setName()`)
- Inline cast support (`expression#ClassName#`)
- Syntax highlighting for `.mvel` files
