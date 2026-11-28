# Geekbench CPU attempt and native hotspots — 2026-11-29

Android base `08977941258840f518b3363febd5a895961aef6f`, Runtime pin
`95851b771c241797f4c4ed591fe342631251a9a0`. The phone ran the original
non-debuggable 0.2.1 JIT Runtime on its ordinary app UID, with 4 KiB host/guest
pages. The official [Geekbench ARM64 preview](https://www.geekbench.com/preview/)
was 6.7.1; the download and all four original input hashes are frozen in the
[receipt](geekbench-cpu-profile-20261129/receipt.json). No benchmark binary or
proprietary workload archive is redistributed here.

## Outcome and environment

Geekbench starts, prints help/sysinfo and enters single-core File Compression.
The first workload had not completed after more than five minutes. The owner
requested stopping and locating the bottleneck. **No single-core or multi-core
score was produced.** No native Android/KVM performance ratio is claimed.

The owner selected Debian. Exactly one Debian 13 environment was created from
the application's pinned rootfs; existing Alpine was retained, and the earlier
Alpine-only temporary bootstrap files were removed. Standard Debian glibc loads
the original Linux executables normally. Benchmark resources were temporarily
8 vCPU / 4096 MiB and were restored to 2 vCPU / 512 MiB. The suite remains in
`/tmp/trames-geekbench` inside Debian for a later run.

An explicit environment command collector was added only to androidTest. It
streams output, supports a bounded long timeout and temporary resource settings,
keeps a durable profile backup for interrupted-collector recovery, and accepts
a test-only `acceptance/command-stop` file. Command completion or host stop closes
the diagnostic terminal, stops the session and restores resources. Its explicit
Debian bootstrap option reuses an existing Debian before creating one. Neither
the execution backend nor the JNI interface changes.

The first collector was stopped through the app's normal Stop environment UI;
a subsequent collector recovery restored its profile. The current collector
also exits when an environment stops, and a short positive command plus the
host-stop path both verified resource restoration. Interrupted runs are not
reported as successful benchmark runs.

## Sampling method

Only the validation build enables Android's `profileable android:shell=true`.
Release builds remain unaffected and non-debuggable validation execution is
retained. The profiler explicitly disables adb root. The APK's JNI library is
**byte-identical** to the pre-profiling APK, SHA-256
`69fc32b386ed8dad89d3b92d0980fd906ccb4a4d5f2f577252900dd887d8e7bf`.

NDK simpleperf captured two 20-second user CPU windows at 199 Hz, with native
symbols from the matching unstripped library. They contain 3,626 / 3,760 samples,
zero lost samples. The later window is still within File Compression, rather
than a completed Geekbench measurement. These interrupted profiling attempts are diagnostic evidence and
have no completed benchmark score.

| CPU location | Earlier window | Later window | Metric |
| --- | ---: | ---: | --- |
| `Cache::run_memory_frame<View>` | 26.12% | 27.93% | Self |
| B-tree key comparison loop inside that runner | 15.83% | 17.15% | Self PC range; subset of runner |
| cgroup `Binding::resolve` + its TLS caller | 15.09% | 8.80% | Sum of disjoint self rows |
| `View::frame_slow` + `Anonymous::get_inner` | 1.66% | 10.61% | Sum of disjoint self rows |
| `compile_body<View>` | 2.79% | 2.37% | Inclusive; not additive to self rows |
| Runtime JNI shared library | 81.58% | 80.69% | All self samples in this DSO |
| Unresolved mappings | 14.51% | 17.10% | Not assigned an execution category |

The later window has 99.36% of recorded task-clock time on `trames-cpu-0`.
This is the single-core stage, not evidence that the multi-core stage fails to
use its configured CPUs. Disk/Java collector threads contribute little CPU in
these windows; that is not a measurement of all possible I/O wait.

## Owning paths and next changes

1. **Repeated translated-block lookup.** `run_memory_frame` enters compatible
   warm blocks but still performs `cold.index.get(&(pc, limit, mode))` at every
   transition. Its sampled hot PCs disassemble into the 24-byte key comparison
   and B-tree search loop. [Owning lookup](https://github.com/project-trames/trames-runtime/blob/95851b771c241797f4c4ed591fe342631251a9a0/crates/trames-jit/src/native.rs#L1296).
   First reuse generation-checked successor handles; only misses should search
   the ordered index. Native linking must retain the existing frame/FP/epoch
   contract and must never patch guest text.
2. **Repeated cgroup target resolution.** `active()` calls TLS and `Binding::resolve`,
   whose live/frozen variants clone Arc owners and may acquire the current-target
   read lock. The query is repeated through native page capability/export paths.
   [Binding and query](https://github.com/project-trames/trames-runtime/blob/95851b771c241797f4c4ed591fe342631251a9a0/crates/trames-memory/src/cgroup_memory.rs#L518),
   [native gate](https://github.com/project-trames/trames-runtime/blob/95851b771c241797f4c4ed591fe342631251a9a0/crates/trames-memory/src/parallel.rs#L1289).
   Avoid owning clones for a boolean query; where the existing frozen execution
   boundary permits it, resolve capability once for the borrow. Preserve actual
   migration, charge, pressure and userfault authority.
3. **Page-translation slow paths.** `frame_slow` reaches the sparse anonymous
   range/frame index and checked memory helpers. Separate first touch from warm
   cache conflicts before selecting a TLB or alias change. Preserve page rights,
   quotas, pins and joined mapping lifetime. [Page lookup](https://github.com/project-trames/trames-runtime/blob/95851b771c241797f4c4ed591fe342631251a9a0/crates/trames-memory/src/parallel.rs#L904).

The original validated APK was restored after sampling; the final catalog
confirms both environments stopped with their original resources. Device profiling
files, the temporary file server and USB forwarding were removed.

These user-CPU measurements prioritize execution-side dispatch, capability queries and
memory translation. They do not support treating cold compilation or another
cache-capacity increase as the principal fix. The unresolved mappings and
incomplete native unwind chains also prevent deriving a whole-program native
execution fraction or a predicted Geekbench speedup from these percentages.
Runtime production changes are deferred until this diagnosis is reviewed.

## Reproduction

Build normal validation APKs; preserve an already installed environment with
`adb install -r`. The test selector is `-e suite command -e id EXISTING_DEBIAN_ID`,
with a JSON `-e commands` array, optional `-e cpus 8 -e memory_mib 4096`, and
`-e timeout_seconds 300`. `-e restore_only true` consumes a pending profile backup
without starting a command. An explicitly requested new Debian can be provisioned
with `-e distribution debian -e archive APP_READABLE_PINNED_ROOTFS_PATH`.

After the workload reaches File Compression, run the NDK's `app_profiler.py`
with `--disable_adb_root -p org.trames.android.validation`,
`-r "-e task-clock:u -f 199 -g --duration 20"`, `-lib MATCHING_UNSTRIPPED_DIRECTORY`
and `--skip_collect_binaries`. Use `report.py --sort symbol` and the separate
`--children --sort symbol` report. Stop via the test-only command-stop file,
then verify restored resources and stopped status. Local raw perf files remain
outside Git; sanitized reports, sampled PCs and disassembly are frozen above.
