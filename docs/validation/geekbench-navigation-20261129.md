# Geekbench Navigation: native instructions, expensive execution plumbing

The second completed-stage transition confirms that the original Geekbench
6.7.1 ARM64 preview progresses beyond File Compression into Navigation on the
existing Debian 13 phone environment. A 20-second Navigation sample identifies
the same principal problem: memory helpers and translated-block dispatch consume
most of the observed CPU time. Cold compilation is a small share. This is a
performance diagnosis, **not a completed Geekbench score**.

The phone still runs the validated 0.2.2 APK and unchanged JIT/memory production
sources from the preceding hot-path batch. The STXR fix in Runtime `5ecd5514`
changes tests only. No APK, guest executable or workload was replaced during the
attempt, and no environment was created.

## Measurements

Non-debuggable, shell-profileable validation app, ordinary app UID, moto X40,
Android 16/API 36, 4 KiB host/guest pages, temporary 8 CPU / 4096 MiB Debian
profile. NDK simpleperf used `task-clock:u`, 199 Hz, 20 seconds, no adb root,
and the matching unstripped JNI library. 3,827 samples, zero lost samples.

| Location | Inclusive | Self |
| --- | ---: | ---: |
| Scalar memory helper `memory_access<View, true, false>` | 52.78% | 3.27% |
| Memory operation `execute<View>` | 36.74% | 2.38% |
| Native page export `cpu_native_page` | 14.63% | 3.55% |
| Parallel page `frame_slow` | 11.21% | 5.10% |
| Memory block runner `run_memory_frame<View>` | 16.51% | 14.95% |
| TLS cgroup capability query | 8.13% | 7.26% |
| Block compiler `compile_body<View>` | 1.44% | 0.00% |

Inclusive rows overlap: page export, operation execution and capability queries
are contained in helper call chains. These percentages must not be added.
Unresolved mappings account for 20.16% of self samples; incomplete unwind chains
also prevent deriving a whole-program native execution fraction. CPU placement
and thermal state were not controlled. This does not establish a native/KVM
ratio or attribute all elapsed time to these user-CPU samples.

Compressed self/inclusive reports, page-export disassembly and hashes are in the
[receipt directory](geekbench-navigation-20261129/). Raw perf files and original
Geekbench executables/workload archives remain outside Git. Sampling finished
without stopping the running benchmark; phone profiler/symbol files were removed.

## Why instruction coverage is insufficient

The native backend has no generic interpreter-stepping fallback: that branch is
compiled only for the interpreter-only configuration. However, a native load or
store can still enter a Rust helper to reach its canonical guest bytes. That
helper performs the shared memory model's page lookup, residency/byte access and
loan export before the next emitted access can use an admitted alias. Zero
interpreter fallback does not imply that every access becomes one host LDR/STR.

The owning code is `runtime/crates/trames-jit/src/native.rs`: `memory_access`
flushes/reloads guest bindings around checked helper entry; `Cache::connect`
explicitly keeps helper-bearing edges as metadata; `run_memory_frame` returns
through Rust to follow compatible warm successors. The prior successor cache
removed repeated B-tree searches on predicted edges, but did not create native
jumps between those memory blocks or preserve register allocation across them.

`runtime/crates/trames-memory/src/parallel.rs` also deliberately distinguishes
exclusive private epochs from multiple-View read-only epochs. Only exclusive
private epochs admit mutable page aliases; multi-View epochs admit immutable
private bytes. Opaque/shared/provider storage retains its original transaction
path. The Navigation sample shows actual hardware-enabled helpers, so it would
be incorrect to claim that hardware alias support is completely disabled. It
does not yet distinguish cache conflicts, entry churn and rejected exports.

The earlier [affine-memory microbenchmark](../../runtime/docs/validation/jit-affine-memory-20261128.md)
used resident, private data with a sole View and a small repeated loop. Its
hardware-direct access counts were nearly the total access counts. A complete
Debian application with changing control flow, code/data working sets and task
lifetimes exercises additional paths; those small-loop timings cannot be used
as its expected performance.

## Next implementation targets

1. Attribute misses using existing hardware/direct/total access and block-entry
   counters on real application workloads. Any additional rejection diagnostics
   belong behind a compile-time diagnostic switch. Retain a completed fixed-input
   gzip command alongside Geekbench, so progress does not depend on a full score.
2. Resolve frozen entry capabilities at the existing borrow boundary instead of
   repeating TLS/cgroup resolution for every page export, after proving the
   current mapping, migration and userfault invalidation contracts cover it.
3. Native-chain compatible typed memory frames. Preserve page loans and eliminate
   the Rust transition on warm edges; scalar frames must never jump into a larger
   memory/FP frame. Cover per-block operand-proof reset, helpers, exact budgets,
   variable-length fault prefixes, generation eviction and AAPCS64 restoration.
4. Broaden real-workload alias admission only where original ownership permits it.
   Shared writable access must use a concrete raw/hardware memory model compatible
   with host aliases; removing a guard around overlapping Rust slices is not a
   sufficient implementation. Preserve guest hardware race outcomes without a
   new global lock, coordinator or guest-text rewrite.

These are execution-path changes, not additional instruction emulation or a
larger translation cache. No speedup is claimed before same-device application
measurements. The full benchmark attempt remains a separate acceptance outcome.

## Owner-requested stop

The owner stopped this attempt so the phone could rest and charge. At that point
File Compression, Navigation, HTML5 Browser and PDF Renderer had advanced, and
single-core Photo Library was running. There is no completed score. The normal
collector stop restored Debian to its original 2 CPU / 512 MiB stopped profile;
the temporary screen brightness/automatic-brightness settings were also restored.
The device was disconnected after that stop; no further phone test was run.

The subsequent memory-block native-link implementation is validated on the Mac
and existing ARM64 Linux VM. It must be measured on the phone separately; its
host microbenchmark is not an Android Geekbench performance result.
