#!/usr/bin/env bash
set -euo pipefail

BASELINE="${1:-baselines/baseline.json}"
CURRENT="${2:-target/jmh-results.json}"
THRESHOLD="${3:-20}"

if [ ! -f "$BASELINE" ]; then
    echo "No baseline found at $BASELINE"
    echo "Run benchmarks and save: cp target/jmh-results.json baselines/baseline.json"
    exit 0
fi

if [ ! -f "$CURRENT" ]; then
    echo "No current results at $CURRENT"
    echo "Run: java -jar target/benchmarks.jar -rf json -rff target/jmh-results.json"
    exit 1
fi

python3 -c '
import json, sys

threshold = float(sys.argv[3])
with open(sys.argv[1]) as f: baseline = {r["benchmark"]: r["primaryMetric"]["score"] for r in json.load(f)}
with open(sys.argv[2]) as f: current = {r["benchmark"]: r["primaryMetric"]["score"] for r in json.load(f)}

regressions = []
for name, base_score in sorted(baseline.items()):
    curr_score = current.get(name)
    if curr_score is None:
        continue
    if base_score == 0:
        continue
    pct = ((curr_score - base_score) / base_score) * 100
    status = "REGRESSION" if pct > threshold else "ok"
    if status == "REGRESSION":
        regressions.append(name)
    print(f"  {status:12s} {pct:+6.1f}%  {name}  ({base_score:.2f} -> {curr_score:.2f} ms)")

if regressions:
    print(f"\n{len(regressions)} benchmark(s) regressed more than {threshold}%")
    sys.exit(1)
else:
    print(f"\nNo regressions above {threshold}% threshold")
' "$BASELINE" "$CURRENT" "$THRESHOLD"
