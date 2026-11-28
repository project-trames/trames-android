# Complete load/store encoding CPU acceptance — 2026-11-28

Paired Runtime `c58986e6638d4b54aca678ff7db50fd7564feaf2` closes every 32-bit word in A64 load/store primary groups
4/6/12/14 under the existing CPU profile. An explicitly run 1,073,741,824-word
metadata/reference audit has zero untranslated reference executions. An independent
LLVM matrix checks 488,310 admitted selectors with zero invalid admissions and
assigns every allocated unadmitted word a concrete reason.

Both reference engines now reject unallocated non-temporal LDPSW and unsupported
unscaled prefetch modes. Overlapping vector-pair destinations use the existing
native UNDEF choice. Unknown words use original negative-cache/page authority,
without interpreter entry, new hot checks, memory rules or guest-text rewriting.

The private opt-in probe runs 636 reserved/constrained, allocated-neighbor and
unknown-word programs across two budgets and three repetitions. Dirty integer/FP
prefixes, complete CPU state, exact faults/retirement, unchanged code and zero
interpreter decode/retirement are required. Linux/Apple core JIT 11/default 1,
strict lint, feature isolation and notice checks pass. JNI schema 1, 40-byte
layout and flags are unchanged.

Runtime also executes all admitted ordinary memory-fragment selectors against
reference CPU/memory effects on actual ARM64 Linux, verifies 5,632 raw reserved
words produce SIGILL, and freezes 3,506 unchanged original native fragments and
operand metadata. Complete evidence is in
`runtime/docs/validation/jit-memory-encoding-20261128.md`.

Windows remains the Android SDK/NDK/JDK/APK/device host. CPU acceptance does not
establish actual app-UID/ART or large-page-device acceptance. Scalable/stateful
hardware ownership and remaining unowned encoding spaces remain open work.
