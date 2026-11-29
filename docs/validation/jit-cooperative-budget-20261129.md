# Cooperative JIT scheduling and diagnostic flags — 2026-11-29

Pin Runtime `b1c79a2f1dfaa3e23600b6705fcfaf7dc1b92689` and apply the shared
manifest flags at cold application setup:

```toml
[flags]
jit_stats = false
jit_cooperative = true
```

`TRAMES_JIT_STATS=1` enables diagnostic code generation as a cold host override.
CPU startup/category probes explicitly request their own counters; product
sessions default to no emitted block/memory updates. Clone/exec preserve task
options. Debugger/hard-budget precision wins; default interpreter builds do not
compile JIT. No JNI/UI protocol, APK installation or device operation changes.

[Runtime acceptance](../../runtime/docs/validation/jit-cooperative-budget-20261129.md)
records 102 Linux unit passes (4 existing explicit audits ignored), 159 native
differential passes, 154 Apple default passes, quota/refund/cancel/config checks,
strict affected Clippy and Android JIT/Core plus iOS cross-checks. Linux Core
startup probe passes with explicit diagnostic engines; complete Android all-target
cross-check passes after using NDK llvm-ranlib for vendored OpenSSL.

Matched gzip falls from 190.676/738.774 ms to 107.804/393.452 ms (43.46%/46.74%
less elapsed), or 3.117x/3.009x native. Diagnostic mode adds about 5.9%. The whole
1.30x memory gate still fails (4 pass, 8 fail); all later JIT, interpreter and
thunk/Vulkan phases remain in the ordered goal. Frozen checks, successful samples
and source/binary hashes are linked from Runtime's receipt.
