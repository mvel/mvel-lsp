---
layout: post
title: "Teaching the LSP to See Match Patterns"
date: 2027-01-01
entry_type: note
subtype: diary
projects: [mvel/mvel-lsp]
tags: [lsp, completion, match, antlr, grammar]
---

# Teaching the LSP to See Match Patterns

MVEL's `match` expression is a structural pattern matcher — think of it as a declarative way to test whether an object's fields meet a set of predicates. The grammar landed in mvel#829. The highlighting landed in mvel-lsp#44. What was missing: the LSP offering intelligent completions inside match patterns. Where should `prefix(` appear? Where should `where` appear? Where should `match` itself appear?

The answer to all three turned out to be "nowhere, unless you work around a fundamental gap in how ANTLR's code completion engine handles semantic predicates."

## The Grammar, and Why c3 Can't See It

The match expression is an alternative in the `expression` rule, gated by a semantic predicate:

```
| {_input.LT(1).getType() == MATCH_KW}? matchExpression   #MatchExpressionAlt
```

At parse time this works — the parser peeks at the next token, sees `MATCH_KW`, and enters `matchExpression`. But the LSP's completion engine doesn't use the parser directly. It uses [antlr4-c3](https://github.com/mike-lischke/antlr4-c3), a library that walks the grammar's ATN (augmented transition network) to determine what tokens and rules are legal at the caret position. c3 doesn't evaluate semantic predicates — it treats alternatives with predicates as unreachable. So `MATCH_KW` never appears in the candidate set.

This has a cascade effect. If the caret is *after* a match expression, c3 can't walk past the `MATCH_KW` token in the preceding statement. It gets stuck, finds nothing, and the user gets an empty completion list. If the caret is *inside* the match expression's braces, c3 never enters the `matchExpression` rule at all, so it can't offer `prefix`, `matches`, or `where`.

![How c3 finds candidates — and where match breaks it](images/match-completion-flow.svg)

## Three Fixes for Three Problems

**Offering `match` at statement start.** Since c3 can't find `MATCH_KW` through the grammar, we add it explicitly. The completion engine already checks whether `MODIFY` is in the c3 candidates (which means "a statement can start here") and adds `modify`/`with` snippets. We piggyback on this: when `MODIFY` is offered, `match` is too. The snippet template expands to `match (${1:target}) { {${2:field}: ${3:value}} }`.

**Completions after a match expression.** The `shortWalk` optimisation in `GrammarCandidates` keeps the last complete statement before the caret so c3 has context for continuations like `if/else`. When that statement contains `MATCH_KW`, c3 chokes on it. The fix: `containsPredicatedExpression` checks whether the last complete statement's parse tree contains a `MATCH_KW` start token. If it does, skip the statement entirely — c3 gets just the caret token and correctly offers all statement-start keywords.

**Completions inside match patterns.** `CaretContext` already tracks open brackets and classifies each `{` as `BLOCK`, `VALUE`, `TARGET_BLOCK`, or `COMPACT_WITH`. We add two new kinds: `MATCH_OUTER` for the `match(expr) {` brace, and `MATCH_PATTERN` for the inner structural pattern `{ field: value }`. The detection reuses the same pattern as `modify`/`with` — `classifyBrace` looks at what keyword precedes the `(` before the `)` before the `{`.

![Brace classification in match expressions](images/match-brace-detection.svg)

When the caret is inside `MATCH_PATTERN`, completion offers `prefix` and `matches` — the two predicate functions the grammar allows in `fieldPredicateValue`. When the caret is in `MATCH_OUTER` after a `}` (the inner pattern just closed), completion offers `where`. Both bypass c3 entirely — they come from `matchPatternCompletions`, which reads the brace context and returns the right keywords directly.

## A Null That Hid for Months

The `containsPredicatedExpression` method recursively walks the parse tree checking for `MATCH_KW` start tokens. The first version didn't null-check `context.children`. Most parse tree nodes always have children, but some — error recovery nodes, empty alternatives — don't. The NPE was invisible: `Mvel3CompletionHelper.getCompletion` wraps everything in a catch-all that returns an empty list. Six unrelated tests in `AutoImportTest` started returning no completions, which looked like a regression in type completion until we traced it to the tree walk.

Defensive null checks on ANTLR parse tree children are non-negotiable in completion code. The parse tree is built from partially-typed, often-broken input. Anything can be missing.

## What This Opens Up

The brace-detection machinery is general. Any future MVEL construct with a `keyword(expr) { body }` shape can reuse the same `blockHeaderKeyword` method and add its own `BraceKind`. The `containsPredicatedExpression` skip in `shortWalk` handles any predicate-gated grammar rule — if MVEL adds more predicated alternatives, they'll be handled without additional changes.

Field name completion from the match target's type (offering property names of whatever `match(expr)` resolves to) is the natural next step. The `MATCH_OUTER` brace already knows where the target expression is — the same `textBetween` pattern that `targetBlock` uses for `modify`/`with` would extract it.
