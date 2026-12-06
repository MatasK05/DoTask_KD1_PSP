"""Visi JUnit matavimai, mediana ir artimiausio rango p95."""
import csv
import math
from pathlib import Path
import statistics
import sys

path = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(__file__).resolve().parents[1] / "PsipND3/target/measurements/module.csv"
with path.open(encoding="utf-8", newline="") as stream:
    samples = list(csv.DictReader(stream))
passed = len(samples) == 300
for count in (100, 500, 1000):
    rows = [r for r in samples if int(r["tasks"]) == count]
    durations = sorted(int(r["elapsed_ns"]) / 1_000_000 for r in rows)
    failed = sum(r["success"] != "true" for r in rows)
    if not durations:
        print(f"{count} užduočių: matavimų nėra.")
        passed = False
        continue
    p95 = durations[math.ceil(0.95 * len(durations)) - 1]
    passed &= len(rows) == 100 and not failed and (count != 1000 or p95 <= 500)
    print(f"{count} užduočių, {len(rows)}/100, mediana {statistics.median(durations):.3f} ms, "
          f"p95 {p95:.3f} ms, klaidos {failed}.")
sys.exit(0 if passed else 1)
