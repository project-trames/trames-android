# Android JIT hot-path fix — 2026-11-29

Android base `06d5f73a1d90df94cd1c3a88caa7e8ffa2837f5e`, paired Runtime
`ccfc5d66152fdd2bc9a653f89033f5de32d12250`. Validation APK 0.2.2 / versionCode 4 is installed on
the same moto X40, ordinary app UID, non-debuggable, Android 16/API 36,
4 KiB host and guest pages. Artifact and source hashes, test counts and
sanitized evidence hashes are frozen in the
[receipt](android-jit-hotpath-20261129/receipt.json).

## Delivered behavior

Runtime now remembers compatible translated-block successors instead of
searching the ordered block index on every warm transition. It uses the actual
returning block even when native scalar chaining has advanced further. Existing
cache generations, mode/epoch, exact budget and frame contracts remain intact.
The runner also handles the existing partial-budget `NO_SLOT` return correctly;
an unpublished candidate initially missed this and crashed, and a negative
control plus corrected regression now covers that case.

Cgroup capability queries no longer clone allocation owners just to answer a
boolean. Live/frozen charging and migration semantics remain unchanged. Shared
and native operand page-cache indices now fold VPN bits to avoid deterministic
1 MiB-aligned buffer conflicts. Native page lookup adds one EOR instruction,
with the original full tags and access rights. No guest executable bytes are
rewritten and no new coordinator, runtime policy check or global lock is added.
See Runtime `docs/validation/jit-hotpath-20261129.md` for implementation and
Linux/Apple regression details.

## Device measurements

The existing Debian 13 environment and its original Geekbench 6.7.1 ARM64 preview
files were reused. No environment was created. Diagnostic resources were
8 vCPU / 4096 MiB; both Debian and original Alpine are now stopped at their
original 2 vCPU / 512 MiB. The final catalog and strict CPU probe pass: flags
127, 2 native instructions, 3 retired, non-debuggable ordinary app UID.

For a completed fixed-input command, both builds ran the unchanged Debian
`/usr/bin/bash` (1,412,096 bytes) through GNU gzip without a profiler:

```sh
ls -l /usr/bin/bash
for n in 1 2 3; do time gzip -n -c /usr/bin/bash >/dev/null || break; done
```

| Build | Elapsed seconds, three runs | Median |
| --- | --- | ---: |
| Original 0.2.1 | 2.886 / 2.744 / 2.614 | 2.744 s |
| Corrected 0.2.2 | 2.507 / 2.647 / 2.581 | 2.581 s |

Median elapsed time decreased **5.94%**. These are three exploratory samples per
build; heterogeneous CPU placement, thermal state and scheduling were not
controlled. They establish a small completed-workload observation, not a
statistical guarantee or a Geekbench score.

The same original File Compression stage was sampled twice for 20 seconds with
NDK simpleperf, `--disable_adb_root`, event `task-clock:u`, 199 Hz, and matching
unstripped native symbols. New windows contain 3,655 / 3,761 samples, zero lost.
Baseline evidence remains unchanged in
[the original investigation](geekbench-cpu-profile-20261129.md).

| CPU location | Before, early / later | After, early / later | Metric |
| --- | ---: | ---: | --- |
| `run_memory_frame<View>` | 26.12 / 27.93% | 14.28 / 13.37% | Self |
| cgroup `Binding::resolve` + active TLS caller | 15.09 / 8.80% | 9.90 / 6.91% | Disjoint self rows; resolve no longer a hot row |
| `frame_slow` + `Anonymous::get_inner` | 1.66 / 10.61% | 2.49 / 11.17% | Disjoint self rows |
| `compile_body<View>` | 2.79 / 2.37% | not collected / 2.69% | Inclusive; not additive |
| Unresolved mappings | 14.51 / 17.10% | 16.77 / 19.52% | Unassigned category |

These percentages describe user CPU distribution during interrupted diagnostic
windows. A lower runner share is not an overall 2x speedup, and the later frame
lookup share has not disappeared. TLS capability queries remain about 7–10% and
should be the next measured target, followed by separating first-touch frame
lookup from warm cache conflicts. Incomplete unwinding and unresolved mappings
prevent a native execution fraction or native/KVM ratio. **No completed
Geekbench single-core or multi-core score exists.** The collector was stopped
explicitly by the host after sampling, so its non-success result is intentional;
resources were restored and verified by the final successful catalog.

## Validation and reproduction

- AArch64 Linux: 53 JIT unit + 157 differential tests; 294 memory unit + 6
  integration tests. Apple: memory native 290 and default 281 unit tests, plus
  6 integration tests in each configuration. Expected ignored tests are listed
  in the receipt. Scoped strict Clippy, formatting and feature isolation pass.
- Android native cross-build, validation/test APK assembly and validation lint
  pass. APK signature and 16 KiB ZIP alignment pass; the physical device is
  4 KiB, so this is not a 16 KiB-device execution claim.
- Real-device Debian gzip, Geekbench profile collection, CPU probe and final
  two-environment catalog pass. Geekbench completion is not claimed.

Use `adb install -r` to preserve existing environments, then the existing
`-e suite command -e id EXISTING_DEBIAN_ID` collector with a JSON commands array,
optional temporary resource values and a bounded timeout. Profiling uses the
method in the original investigation. Stop through `acceptance/command-stop`,
then run `-e suite catalog` to verify restoration. Validation alone enables
shell profiling; release policy is unchanged. Raw perf files and the original
Geekbench binaries remain outside Git. Batch-owned profiler files and host
regression build caches are removed after evidence capture.
