---
layout: post
title: "Measuring What Users Feel"
date: 2026-12-30
entry_type: note
subtype: diary
projects: [mvel/mvel-lsp]
tags: [performance, jmh, benchmarks, lsp]
series: issue-028-intellij-plugin-lsp4ij
---

# Measuring What Users Feel

*Previous in series: [MVEL3 Meets IntelliJ](2026-12-29-mdp03-mvel3-meets-intellij.md)*

With the IntelliJ plugin shipping and cross-file resolution working, I wanted numbers. Not gut feelings about speed — actual latency measurements for every operation a developer triggers while editing MVEL. The thresholds are well-known: completion above 100ms is noticeable, diagnostics above 300ms feels sluggish. Where does the MVEL LSP actually stand?

## The approach

I wanted to benchmark the stateless APIs directly — `Mvel3CompletionHelper`, `SyntaxErrors`, `TypeErrors`, `Mvel3Document` — not the LSP protocol layer. The JSON-RPC serialization and `CompletableFuture` wrapping add overhead, but that's not where performance lives or dies. The ANTLR grammar walk is O(n²) in tokens; the JavaParser type resolution is where the real cost accumulates. Measuring through the protocol layer would just add noise.

A new `mvel3-benchmarks` Maven module sits behind a `-Pbenchmarks` profile, so the regular build doesn't touch it. JMH handles the measurement — warmup, fork isolation, statistical rigour. The shade plugin produces an uber-jar that runs anywhere.

![Benchmark module architecture](images/benchmark-architecture.svg)

A shared `BenchmarkDocuments` utility generates realistic MVEL documents at various sizes. The generator follows the same pattern as `LongDocumentCompletionTest` — variable declarations, property access chains, modify blocks, conditionals — scaled from 10 to 1000 lines. For type resolution, domain Java source files are bundled as resources and extracted to a temp directory at benchmark time (jar: URIs can't be converted to `Path` directly — a minor wrinkle that burned a few minutes).

## What the numbers say

The first baseline established where things stand across all operations at 10 and 100 lines:

| Operation | 10 lines | 100 lines | Threshold |
|-----------|----------|-----------|-----------|
| Completion | 0.12 ms | 3.77 ms | <100 ms |
| Syntax errors | 0.05 ms | 0.84 ms | <300 ms |
| Type errors | 16.1 ms | 27.8 ms | <300 ms |
| Hover | 0.20 ms | 2.20 ms | <100 ms |
| Definition | 0.21 ms | 2.20 ms | <100 ms |

Everything is comfortably within the developer-experience thresholds at 100 lines. But type error checking stands out — 16ms even on a 10-line document, two orders of magnitude slower than syntax checking on the same input. That's the JavaParser resolution path: parsing the MVEL into a Java AST, setting up the type solver with the project's classpath, and resolving every symbol.

![Latency scaling from 10 to 100 lines](images/benchmark-scaling.svg)

The scaling behaviour is worth watching. Completion goes from 0.12ms to 3.77ms (roughly 30x for 10x the lines), consistent with the O(n²) grammar walk. Type errors go from 16ms to 28ms — the fixed cost of type solver setup dominates, so more lines add less marginal cost. That's actually encouraging: the type checker won't blow up on large files.

Cross-file operations tell a different story. Workspace index scan takes 0.6ms for 10 files — sub-millisecond. Declaration lookup is sub-microsecond. Even the references search across the workspace is 0.02ms. The workspace index is not going to be a bottleneck.

## What to watch

Type error checking is the operation to monitor. At 16ms on a small document, it's already the most expensive thing the LSP does on every keystroke. Another session is currently working on incremental compilation for MVEL (mvel/mvel#772). If that lands, it could change the diagnostics path substantially — no need to re-parse the entire file on every edit. I've structured the benchmarks so we can add incremental-vs-full variants when that API exists, rather than over-optimising a path that's about to change.

The baseline JSON file is committed alongside a `compare-baselines.sh` script. Run the benchmarks, diff against baseline, anything above 20% is flagged. No CI gates yet — this is visibility, not enforcement. The numbers need to stabilise across a few releases before automated regression detection makes sense.
