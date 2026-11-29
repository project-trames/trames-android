# Native memory performance checkpoint — 2026-11-29

Runtime pin: `f7ca50c8b7f0e4632a408f68681d3a4bf7d43ae9`. **The owner's 1.30x native memory budget is not met for
JIT as a whole.** The offline acceptance report keeps `overall_goal_met=false`.

This pin shares guarded GPR/memory frames, caches target shape entries, permits
native links across globally checked code pages, widens the operand cache to
512 rows, permits read-only RX data aliases, and packs small native fragments in
cache-private W^X pages. It changes no loaded guest executable bytes or UI.
It adds no extension shadow state, ordinary-memory fence, coordinator, algorithm
lock or hot feature check. Default interpreter/iPad dependency isolation passes.

The same BusyBox/musl/static-timer input runs through the real Android Core
session on the existing ARM64 Linux VM on this Mac. Virtual CPU 2 is pinned;
physical core/frequency are uncontrolled. Compute thunks are disabled. Two
interleaved old/candidate lanes and native before/after each take four samples
per input, discarding their first; six timed samples form each reported median.
All child statuses, compressed sizes and output hashes match.

| Input | Native | Previous JIT | Final JIT | JIT/native | Time reduction |
| --- | ---: | ---: | ---: | ---: | ---: |
| 919,304 B | 35.745 ms | 623.463 ms | 512.831 ms | 14.347x | 17.74% |
| 3,677,216 B | 137.513 ms | 2346.988 ms | 1871.616 ms | 13.610x | 20.25% |

Private two-block and 512 KiB streaming loops measure **1.006x** and **1.089x**
native. The single-address case remains multimodal and outside established
compliance; guarded/writable multi-View paths also fail the budget. These loop
results do not establish application-wide near-native performance.

Linux release validation passes **78 unit + 158 differential** JIT cases and
the Android Core guest CPU startup probe. Executable-data alias tests pass on
Linux/4 KiB and Apple/16 KiB pages. Strict Apple/Linux JIT/Memory Clippy, Android
AArch64 all-target checking, formatting and feature/execution boundaries pass.
The owner disconnected the phone; there is no APK install, Android app-UID
execution, emulator provision or Geekbench score in this checkpoint.

[Runtime implementation, ownership/failure contracts and remaining work](../../runtime/docs/validation/jit-native-frame-20261129.md)
and the [receipt](jit-native-frame-20261129/receipt.json) preserve the failed
budget, raw samples, binary/source hashes and compressed check/profile records.
General/indexed address lowering and repeated register/NZCV publication still
need a native trace path; reducing Rust entries alone did not solve them.

The integration retains tested commit `9796a1d7` and adds an independent native
SO_REUSEPORT change already merged on Runtime main. Every recorded CPU/Memory
source hash is unchanged; no CPU checks are repeated for that network-only merge.
