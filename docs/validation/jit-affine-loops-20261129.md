# Android JIT: affine native loops and host acceptance — 2026-11-29

The owner's target is approximately **1.30x native memory elapsed time**.
Runtime now hoists eligible loop memory admission and register/flag traffic out
of the loop and executes the original A64 memory/control instructions. The
[Runtime record](../../runtime/docs/validation/jit-affine-loops-20261129.md)
contains the safety contract, remaining limits, exact-word and real-fault
validation, and raw native comparisons. The paired Runtime pin contains this
implementation. Android application code and version are unchanged; no APK or
device update is claimed.

## Scope of the improvement

Matched measurements on the existing Apple M6 ARM64 Linux VM give 1.006x native
for two-block memory and 1.087x for a 512 KiB stream on the private hardware-alias
path. These two cases meet the target. The single-address case remains multimodal
and does not establish the target, and guarded/multi-View writable memory remains
much slower. **This is not overall product acceptance.**

The optimization changes neither loaded guest code nor extension state. It adds
no algorithm lock, coordinator or per-instruction confirmation. Unsupported
address/control/ownership classes retain their existing JIT paths. Compilation
gates continue to exclude native JIT from default-interpreter/iPad graphs.

## Product gzip result

The same static Linux timer, original cached Alpine BusyBox/musl ELF and input
bytes are used in all lanes. Original rootfs/timer/binary hashes are frozen in
the preceding [host receipt](jit-host-cost-20261129/fixture-hashes.json).
The order is native-before, baseline JIT, candidate JIT, unchanged interpreter,
native-after. Each case has four samples per lane with the first discarded;
native pools the six bracket samples. Product defaults remain 2 CPUs / 512 MiB,
with native compute thunks disabled. All processes/threads use virtual CPU 2;
physical host core placement is not pinned. No compilers or other batch tests
run concurrently in this cohort.

| Input | Native | Baseline JIT | Candidate JIT | Interpreter | Candidate/native |
| --- | ---: | ---: | ---: | ---: | ---: |
| 919,304 bytes | 35.486 ms | 591.273 ms | 594.563 ms | 1323.484 ms | 16.755x |
| 3,677,216 bytes | 135.937 ms | 2296.790 ms | 2260.595 ms | 5293.457 ms | 16.630x |

Old/new differences are about −0.6% / +1.6% in throughput and do not establish
an end-to-end improvement. The measured time includes fork/exec, compression,
output and wait inside the guest; fixture setup, shell commands and PTY polling
are outside it. Native and product filesystem/scheduler paths differ as described
in the [original method](jit-host-cost-20261129.md). This is Linux ELF execution
on this Mac's VM, not a direct Darwin ELF or physical Android comparison.

All eight child invocations per software lane return zero. All lanes produce
identical compressed output sizes/hashes: 517,581 bytes /
`cd0171216d1797c63d08de4b2890b9a8a26ed8f57175c8ecf31d74cab22dfca1`, and
2,070,447 bytes /
`c75e9c8d27eff840f5a063e8b3b08af917c3053e0242e2317c9377c8afd3e004`.
The [receipt](jit-affine-loops-20261129/) preserves transcripts, first samples,
binary/source hashes, host elapsed sanity checks and calculations.

Each product lane creates only one disposable host fixture and stops/deletes it
before the next lane. The phone stays disconnected/resting; no existing phone
environment, new VM or emulator is used. Batch-owned build caches are disposable;
the SDK/NDK, shared app cache and original rootfs are retained.

## Validation and next acceptance

The final shared engine passes 67 Linux unit + 158 differential tests in release,
including complete state/byte comparisons, exact loop words, budget chunks,
real alias faults with successful/failed retries and host ABI canaries. Apple
passes 153 differential tests and strict Clippy; all-target AArch64 Android
cross-check and default-interpreter/optional-JIT isolation pass. Native JIT is
still compiled only by explicit feature on supported hosts. Existing Android-core
application control/PTY code is unchanged and the real session run above passes.

The product's own CPU startup probe also passes on AArch64 Linux with this
engine, including its native code/exit checks.

A temporary compile-time-only profile of the whole fixture finds 94.93% of its
memory instructions already execute hardware accesses, but only 7.71% take the
direct/affine path. About 2.22 memory operations occur per native memory entry,
and the new affine loop is entered only 36 times. All recorded dispatches have
native alias eligibility and an empty epoch mask. This points the next work at
cross-block state/frame continuity, conditional edges and general/indexed address
lowering. The profile's source patch/logs are frozen; production source was
restored exactly and diagnostic timings are not used above.

The overall 1.30x target remains open. Shared writable paths and the native/JIT
single-address timing modes also require acceptance. These
loop results do not imply that Geekbench or the whole Android application is
near native speed. No complete Geekbench score or new physical-device result
is reported.
