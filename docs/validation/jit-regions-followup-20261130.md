# Native JIT Phase 3 follow-up — Android pin, 2026-11-30

Shared Runtime: ba12cce78c2b016b8a8d2fb76a0de9c43408e925.
Hot-head promotion, tail same-direction group fallbacks, cross-BB/shifted bounds,
cold/original pointer binding, cyclic native-chain span admission and slice-local
export reuse, and four owned fixed exits are enabled. Existing optimization
flags remain true; no new flag or generated per-instruction check is introduced.

Linux native: 133 unit passes (31 region cases), 159 exact differential passes,
strict all-target Clippy. Android AArch64 native JIT build and Core all-target
check pass. Unchanged Apple/iOS interpreter checks are reused. The earlier Core
startup probe is reused; final native ABI/lifetimes are exercised in the JIT suite.
No phone, APK, emulator or user app environment is touched.

Matched gzip output agrees with native: final 3.21x / 2.81x, about 1.3% / 2.8%
less elapsed than initial Phase 3. RSS falls 6.74 MiB. The full 1.30x matrix
still has 4 pass / 8 fail. Intermediate regressions and all receipts are retained;
no planned feature is disabled due to a negative result.

[Runtime acceptance](../../runtime/docs/validation/jit-regions-followup-20261130.md)
records remaining costs. Continue JIT Phase 4, interpreter, thunk/Vulkan, Memory
and VFS in the recorded order. Android app-UID acceptance remains distinct from
the Linux-hosted timing and Android cross-builds above.
