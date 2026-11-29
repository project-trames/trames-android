# Runtime resident JIT ABI pin — 2026-11-29

Pin Runtime `0aa4fc9e1b72273b4d10e17fd5e16fb7169935cd` for the fixed-register
AArch64 JIT ABI, exact budget/fault bridges and full-width vector preservation.
The default interpreter graph excludes JIT; the explicit `jit` feature enables
it at compile time. No Android UI/JNI, APK installation or device operation is
part of this batch.

[Runtime acceptance](../../runtime/docs/validation/jit-phase2-pinned-20261129.md)
records strict Linux/Apple Clippy, 97 Linux unit passes (4 existing explicit
manual audits ignored), 158 native differential passes, Android all-target
cross-check, iOS isolation and Android Core startup probe on Linux. The original
mixed-ABI gzip crash is fixed and covered by regressions; all final gzip exits,
output lengths and hashes match native.

Matched real-workload medians show no clear incremental speedup: gzip remains
5.362x/5.634x Linux native. Writable shared helper modes regress 15–38%; the
1.30x memory gate remains unaccepted (4 pass, 8 fail). Region/memory grouping
and shared-page raw leases remain Phases 3–4. Frozen successful samples and
source/binary hashes are linked from Runtime's receipt.
