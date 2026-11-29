# Native host comparison through the Android session — 2026-11-29

This benchmark compares actual current product execution against native Linux
execution on the same physical Mac. It does not compare old versus new JIT.
The measured product is Android `ed88e1357d6773ddab07f062f24b0cd0858d32cb`
with Runtime `9c30800573ec96c605b7456e86622d7ca68738fa`. Only benchmark examples
and evidence are added; production code, Android version and the APK are unchanged.

## Results

The original cached Alpine BusyBox executable, original musl loader and input
bytes are identical in all three lanes. Each case runs four times, discards the
first as warm-up, and retains all three measured samples. Native runs bracket
the JIT and interpreter runs. The native column pools the six measured native
samples. Times include process creation, exec, compression, output I/O and wait;
application startup and fixture extraction are outside the timer.

| Input | Native | JIT | Interpreter | JIT/native | Interpreter/native |
| --- | ---: | ---: | ---: | ---: | ---: |
| 919,304 bytes | 41.35 ms | 640.53 ms | 1556.39 ms | 15.49x | 37.64x |
| 3,677,216 bytes | 157.12 ms | 2593.05 ms | 5974.97 ms | 16.50x | 38.03x |

JIT therefore delivers about 6–6.5% of native throughput for **this gzip task**,
and is 2.3–2.4x faster than the interpreter. The native medians before/after
shift from 37.33 to 45.47 ms and 144.70 to 172.55 ms. Against each bracket
separately, JIT/native is 14.09–17.16x and 15.03–17.92x. This host experiment
does not justify more precision or a general 16x claim for all software.

Every lane produces the same compressed size and SHA-256: 517,581 bytes /
`cd0171216d1797c63d08de4b2890b9a8a26ed8f57175c8ecf31d74cab22dfca1`, and
2,070,447 bytes /
`c75e9c8d27eff840f5a063e8b3b08af917c3053e0242e2317c9377c8afd3e004`.
All eight timed child invocations per software lane return status zero. Raw
transcripts, first samples, measured ranges and comparison calculations are
preserved in the [receipt](jit-host-cost-20261129/).

An earlier exploratory JIT run ranged much more widely (roughly 18–46x native).
It is retained locally, not pooled into this later cohort. CPU placement and
background conditions remain a source of uncertainty; neither the faster later
cohort nor the slower exploratory cohort is a phone Geekbench score.

## Execution boundary

The existing ARM64 Linux VM on the Apple M6 runs the same compiled static timer
ELF in all lanes. Native executes BusyBox directly using its original musl
loader. The JIT/interpreter examples execute the same BusyBox inside the actual
Android-core Session and PTY using the existing C application control boundary.
There is no per-instruction JNI/C bridge. Product native compute thunks remain
disabled, the fixture uses the product defaults of 2 CPUs / 512 MiB, and each
lane creates one temporary environment, then stops/deletes/removes it.

The static [timer](host-cost-timer.c) measures CLOCK_MONOTONIC around
fork/exec/wait inside the guest or native process. PTY polling, shell input and
host-side fixture extraction do not enter that measured interval. Host elapsed
times for the complete JIT and interpreter lanes are also frozen as a sanity
check, not used as compression results.

Linux processes and their threads inherit affinity to virtual CPU 2. This is
not physical-core pinning. Native files/output reside on the shared output mount;
the disposable product root is under VM `/tmp`, with normal guest VFS semantics.
This is an end-to-end product comparison including its filesystem and scheduling
costs, not an isolated decoder/code-generator-only measurement. Builds and other
benchmarks were not running concurrently in this final application cohort.

Darwin does not currently compile the native JIT backend. The independent
[Runtime experiment](../../runtime/docs/validation/jit-host-cost-20261129.md)
therefore measures identical native A64 loop bytes on both macOS and Linux,
then the actual JIT/interpreter on Linux. Pure integers are about 1.01–1.03x
same-VM native; even the private hardware-alias path is about 7–12x for the
stream/two-block memory loops. Guarded/multi-View tiny loops are much slower.
These results identify memory paths as an optimization priority, but do not
assign exact shares of gzip time to helpers, execution blocks or syscalls.

No phone was accessed, no new VM or Android emulator was provisioned, and no
existing application environment was changed. No completed Geekbench score,
physical Android performance ratio or direct Darwin gzip ELF execution is claimed.

## Reproduction

Use the pinned cached Alpine rootfs, whose archive SHA-256 is
`821565fa8f3953eefd12497b166b4b50add2f7c57fb312e75862f5867e06fefe`.
On AArch64 Linux, compile `host-cost-timer.c` with `musl-gcc -static -O2`, append
that executable as mode 0755 at `usr/local/bin/host-cost-timer` in a copy of the
rootfs tar archive, and compute the resulting archive SHA-256. Leave every
original rootfs file unchanged. The recorded fixture's archive/timer/BusyBox/
loader hashes are in `fixture-hashes.json`; tar metadata and toolchains can
produce a different archive/timer hash on a new run.

Build and save the two application binaries separately, since Cargo replaces
the same example output when features change:

```sh
cargo build --release --locked -p trames-android-core --features jit --example host-cost-app
cp target/release/examples/host-cost-app /tmp/host-cost-app-jit
cargo build --release --locked -p trames-android-core --example host-cost-app
cp target/release/examples/host-cost-app /tmp/host-cost-app-interpreter
taskset -c 2 /tmp/host-cost-app-jit ROOTFS_WITH_TIMER SHA256
taskset -c 2 /tmp/host-cost-app-interpreter ROOTFS_WITH_TIMER SHA256
```

For each native case, extract the original BusyBox and musl loader, concatenate
the BusyBox file one/four times as input, and run the same timer four times:

```sh
taskset -c 2 ./host-cost-timer output.gz ./ld-musl-aarch64.so.1 ./busybox gzip -n -c input
```

Bracket software runs with these native runs, verify all output hashes/sizes and
child statuses, discard the first sample per case, then compare medians. Do not
run compilers or another benchmark concurrently. The software example accepts
only an explicit archive path/hash, prints its unique disposable fixture path,
and normally removes that fixture on exit; it never connects to a device.

## Validation and integration

The new example passes strict Clippy on Apple and AArch64 Linux; Linux release
builds and actual executions pass with both JIT and default interpreter.
Workspace formatting, dependency notices and compile-time CPU feature isolation
pass. The JIT example refuses unsupported platforms rather than substituting the
interpreter. Existing production checks are reused because no production source
or dependency changed. No APK rebuild, version bump or device update is needed.

The paired Runtime pin includes only its benchmark/evidence additions after the
measured production commit. Batch-owned Apple/Linux build caches are disposable;
SDK/NDK, shared app caches and the original cached rootfs remain intact.
