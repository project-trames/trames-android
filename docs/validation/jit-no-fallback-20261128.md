# Native generic-fallback removal CPU acceptance — 2026-11-28

Paired Runtime `6930b14bcce6abbd33b8518d22e56eb338970ad2` removes the generic interpreter fallback from
AArch64 Linux/Android native builds. Unknown words now use the original precise
instruction-fault cache entry, while native execution returns an executed result
or fault. The interpreter Engine and stepping call are excluded by compilation;
shared CPU state/helpers remain authoritative. Compile-time interpreter-only
builds remain available, and iPad still does not depend on JIT.

The final remaining encoding space has a fully executed **1,191,182,336-word**
unchanged-state reference-fault audit plus an independent **1,163,264-selector**
LLVM 23 classification. Scalable allocations are distinguished from reserved
words; SVE/SME remain unadvertised until their shared context contract exists.
This does not claim complete host-ISA coverage.

The explicit CPU probe adds **130** selected boundary/model words and **780**
programs across budgets 1/64 and three repetitions. Dirty ADDS/FADD prefixes,
whole architectural state, exact fault PC/word/retirement, unchanged code and zero
interpreter decode/retirement are required. Linux native core passes **12** JIT
and **1** default test; Apple passes the same configurations using its existing
compile-selected interpreter path. Scoped strict lint, feature isolation,
formatting and dependency notices pass. JNI schema 1 / 40-byte result / flags
remain unchanged.

Runtime native Debug and Release each pass **201** checks. Native optimized IR
has zero interpreter execution references, with a positive pure-interpreter
control. Native Engine shrinks from **304 to 192 bytes**, while CPU stays at
**1,008 bytes**. Six previous/current native machine-code cohorts match exactly;
these facts do not imply measured application speed or resolution of prior
short-loop timing variance. Full source/command/artifact evidence is in
`runtime/docs/validation/jit-no-fallback-20261128.md` and its receipt directory.

Android SDK/NDK/JDK/APK/device work stays on Windows. Actual app-UID/ART/large-page
and positive extension hardware execution remain separate acceptance milestones.
This batch changes the explicit CPU acceptance probe and paired Runtime pin;
full Session/terminal/product integration remains pending.
