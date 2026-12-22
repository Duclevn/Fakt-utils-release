# Fakt-utils performance harness

This directory contains the Windows-first, reproducible performance harness for
Fakt-utils 2.4.8. It is deliberately a script and test-scope tool, not a
production benchmark mode and not a JMH dependency.

## Quick

Quick validates a shrunk JAR, compiles the test-scope probe, creates a
synthetic CII/UBL/hybrid-PDF fixture in a
random temporary directory, then writes one machine-readable result under the
ignored `build/performance/` directory:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-25.0.5.1'
powershell -ExecutionPolicy Bypass -File tools\performance\run-performance.ps1 -Mode Quick
```

The result records the exact artifact size and SHA-256, host/JDK information,
single-sample fields for service construction, CII/UBL XML analysis, XML
validation, and hybrid-PDF open, plus the
launcher/native-ready handoff, first JavaFX animation pulse after the primary
window is shown, and child process-tree peak working set/private bytes. When
the JDK attach command is available, Quick also asks the UI-ready child for
one bounded `GC.run` and records three post-GC idle samples; an unavailable
attach is reported rather than hidden. The launcher is followed by
parent-process relationships only; cleanup stops only the exact PIDs started by
this run. Existing applications are not selected by matching a shared JAR path.

## Compare

Compare two same-host JSON results. A regression is reported only when the
candidate is both more than 15% slower/larger and exceeds a meaningful absolute
delta: 150 ms startup, 25 ms operation, 12 MiB working/private set, 8 MiB
retained heap, or 250 loaded classes.

```powershell
powershell -ExecutionPolicy Bypass -File tools\performance\compare-performance.ps1 `
  -BaselinePath build\performance\baseline.json `
  -CandidatePath build\performance\candidate.json
powershell -ExecutionPolicy Bypass -File tools\performance\compare-performance.ps1 -SelfTest
```

Capture the baseline and candidate on the same host with the same script and
fixture digest. The self-test checks the comparison thresholds.

## Full and Diagnostic

`-Mode Full` runs two pilot and seven measured separate-JVM samples for every
operation probe and for both launcher/native-ready handoff and UI-ready startup. Measured results expose
median, p95 and maximum values; pilots are retained for context and excluded
from those percentiles. Full also includes the worker lifecycle when the
production worker API is present, aggregating the parent and child process tree
working set/private bytes and recording child startup, operation correctness,
exit status and cleanup. Separate JVM launches are labelled as cold samples,
but the harness does not claim to clear OS file/page caches. Full remains
`partial` when an optional scenario is unavailable.

`-Mode Diagnostic` records the same single samples as Quick for each operation,
launcher startup and UI readiness, along with process memory measurements.
It marks the result as `scaffolded`.

## Privacy and cleanup

All invoice-like inputs are synthetic and generated at runtime. Result JSON
contains digests, counts and correctness tokens, never invoice text or fixture
paths. Temporary
files are removed unless `-KeepTemp` is supplied. Generated JSON and temporary
fixtures are ignored build output; no customer invoice, binary sample,
credential or generated report belongs in Git.
