# Native JIT regions — Android pin, 2026-11-30

Shared Runtime: `9cfb2efd049fdae9792c2a41cb746ca92c3253b2`.
Android binds the existing environment flags `jit_regions`, `jit_memory_groups`,
`jit_index_spans`, `jit_loop_alignment` into the common ExecutionOptions; all
planned optimizations stay enabled by default. `jit_stats=false` and cooperative
scheduling remain defaults. Ptrace/hard-quota/diagnostic execution stays exact.
No feature is disabled merely because a workload has not benefited.

Linux AArch64: 119 unit passes (17 region cases), 159 exact differential passes;
strict native JIT Clippy. Android AArch64 JIT library builds and complete Core
all-target checks pass. Apple checks and iOS CPU/project boundaries pass. The
unchanged exact Core startup probe passed before final region-only tuning.
No device, emulator, APK or existing app environment is touched.

The product workload example accepts benchmark-only TRAMES_HOST_COST_FLAGS JSON
and writes its temporary environment manifest before startup. It does not add
a production guest-loop override/check. Matched gzip output is identical to
native. Large input is about 1.5% faster than Phase 2.2; small input about 7%
slower; peak process RSS increases about 14MiB. The full 1.30x gate still fails.

[Runtime evidence and known scope](../../runtime/docs/validation/jit-regions-20261130.md)
retain negative cohorts, raw samples and all remaining requirements. Continue
JIT Phase 4, interpreter, thunk/Vulkan, Memory and VFS in the recorded order.
