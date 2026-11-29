# Windows Android build acceptance — 2026-11-29

Android code `67cfe3fbb938ff57f6ee5afdf42c08368e7ebff6`, paired Runtime
`9ad182c7b90e32d518ef659482c6c114c5c2b9b1`. The receipt directory contains
source/evidence hashes, standalone manifest-checker reproduction and scoped
native-build results. Windows outcome: **passed** — [Windows job](https://github.com/project-trames/trames-android/actions/runs/46188850393/job/141114806060), including artifact upload.

## Build changes

The fresh Windows job completed in 22 minutes 19 seconds.

The Windows script selects MSYS Perl/make for OpenSSL's Unix makefiles and
passes Unix-style NDK tool paths. It calls the actual `clang.exe`, with an
explicit Android API 30 target, to keep cc-rs's target-wrapper conversion from
reintroducing a backslash into Unix make commands. Cargo and make concurrency
remain bounded to four by default.

Runtime's guest CLI producer and verifier now sort/hash the same POSIX relative
path names on every build host. They still hash the actual source bytes and the
entire guest binary; stale or modified artifacts remain rejected. On Unix, a
literal backslash inside a file name remains part of that component.

The two native C compilation paths now obtain their commands through the
existing `cc` tool interface, so target-qualified CFLAGS reach musl parser,
allocator and Bionic conversion objects. Original explicit optimization/FP flags
are retained and implicit default/Rust-derived flags remain disabled. The pinned
cc package already existed in the dependency graph; lock edges and generated
notice-input hashes were refreshed. This changes build configuration, with no
new execution-time checks or CPU state model.

The first published toolchain candidate exposed further build failures during
actual Windows acceptance: a cc-rs-rewritten clang separator, a guest source
manifest mismatch and, finally, host-format C archive members at JNI link time.
The plain-clang switch had not accounted for the hand-written C build paths;
those paths now honor the target flags as well. The final result below is for
the complete corrected pair, rather than an earlier partial build.

## Validation

| Check | Result |
| --- | --- |
| Windows interpreter-only release core | Passed |
| Windows JIT release core, JNI/APK assembly and validation lint | Passed |
| Windows validation/test APK artifact upload | Passed; artifact ZIP digest frozen below |
| Apple native routines | 10 unit tests passed; strict Clippy passed |
| AArch64 Linux native routines | 10 unit tests passed; strict Clippy passed |
| Mac NDK plain-clang Android cross-build | All 17 C objects are ELF64 little-endian AArch64 relocatables |
| Guest manifest checker on Apple/Linux | Real artifact accepted; changed source and changed binary rejected |
| Compile-time CPU selection, formatting and dependency notices | Passed |

The manifest cases also exercise nested paths, canonical case-sensitive ordering
and a POSIX literal-backslash file name. Its production-source change was
validated at Runtime `1060423e2f3342ed7e766768e7e84c63012cc7e7`; the checker logic
is unchanged in the final pair. The four cases were also checked against the final
pair's real source/artifact after the lock update. The standalone Rust checker is the actual build
script source, with the same pinned hashing/JSON dependencies.

Windows uses the repository's pinned Rust toolchain, JDK 17, NDK 28.2.13676358,
SDK/build-tools 36 and CMake 3.22.1. Reproduction is the normal two-step CI flow:

```powershell
./scripts/build.ps1 -NativeOnly -InterpreterOnly
./scripts/build.ps1
```

For the independent manifest positive/negative checks on Apple or Linux, from
the Android repository, prepare the normal guest CLI then build/run the archived
checker with an isolated output directory:

```sh
python3 runtime/scripts/build-guest-cli.py
CARGO_TARGET_DIR=target/windows-build-checker cargo build --locked \
  --manifest-path docs/validation/windows-build-20261129/checker/Cargo.toml
python3 docs/validation/windows-build-20261129/checker/check.py \
  target/windows-build-checker/debug/guest-cli-hash-checker runtime
```

The original physical-phone 0.2.2 acceptance is recorded in
[Android JIT hot-path validation](android-jit-hotpath-20261129.md). Its JIT/memory
production source hashes still match. This Windows run supplies cross-build,
link, packaging and lint evidence; it is not a new physical-device execution run.
No phone environment or emulator was provisioned for this batch.

## Separate CPU acceptance failure

Earlier Runtime/Android Linux CI reported
`rejected_system_words_retire_dirty_prefixes_and_hints_preserve_original_reservations`:
STXR status x1 was 1 in native execution and 0 in the reference, with 156 other
differential tests passing. Examples include hint words `d503235f` and `d50329ff`
at budget 64 in a parallel view. The original failures remain visible in
[Runtime software-jit](https://github.com/project-trames/trames-runtime/actions/runs/46183421388/job/141097889435)
and [Android Linux software CPU](https://github.com/project-trames/trames-android/actions/runs/46183488618/job/141098097856).
This is a separate CPU test follow-up; Windows build success must not be read as
resolution of that differential result or as an all-workflow green claim.

The final workflow also records the same separate failure with hint `d503271f`: [Linux job](https://github.com/project-trames/trames-android/actions/runs/46188850393/job/141114806403). Windows and Mac jobs passed; the full workflow result is **failure**, not an all-platform green result.

## STXR follow-up

Runtime `5ecd5514` corrects the test expectation for one native STXR attempt,
without changing production CPU or memory code. It compares both permitted
hardware outcomes against the corresponding full-state/byte reference, adds
deterministic CLREX failure cases and separately verifies the original guest
reservation survives HINTs and slice boundaries. See the paired
[Runtime validation](../../runtime/docs/validation/jit-exclusive-outcomes-20261129.md).
Local AArch64 Linux validation passes 53 unit and 158 differential tests; Apple
passes 153 differential tests. The original failing case also passes 12 runs
across four concurrent Linux processes. The historical workflow above remains
failed; its Windows artifact and device-production evidence are unchanged.

CI additionally found a stale Runtime lockfile input digest from the preceding
native-build change. Runtime `d608ab26` refreshes that generated hash only; no
package, license text or production source changed. Its notices check passes
locally. The running code CI at `5ecd5514` remains applicable to this pair.

The STXR follow-up subsequently passed all jobs of [Runtime CI](https://github.com/project-trames/trames-runtime/actions/runs/46230561124), [Runtime notices](https://github.com/project-trames/trames-runtime/actions/runs/46230760869) and [Android CI](https://github.com/project-trames/trames-android/actions/runs/46230604366). These results refer to their recorded test-only/code-pair commits. The separate 0.2.3 native memory-block link change is recorded in [its acceptance](jit-memory-chain-20261129.md).
