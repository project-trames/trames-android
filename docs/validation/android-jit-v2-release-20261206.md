# Android signed release: JIT v2 installation

2026-12-06, Asia/Hong_Kong. The owner requested the actual release product on the
connected phone after the separate JIT v2 benchmark passed.

The real Android repository moves from `b697080c` to Runtime
`8337468e5dc2323b4df006893d23389c37acfaa3`. The existing optional dependency alias
now selects `trames-jit-v2`; interpreter builds stay separate. Retired v1-only
probe modules and UI tuning switches are removed. The schema-2 / 40-byte product
probe verifies MOV/ADD/STR/LDR/SVC, unchanged guest code, a real Fastmem repair,
zero checked fallback and platform x18 preservation. The shared Runtime retains
the full ISA corpus. Old v1 tuning keys remain readable in stored/imported TOML;
other settings and rejection of unknown fields remain covered by regression.

## Release artifact and installation

- **0.2.3 (5), `org.trames.android`, release, debuggable=false**.
- Built from the actual product checkout, with its real control/JNI/Session/UI.
- Signed by a persistent local PKCS12 release identity stored outside Git. The
  release and temporary release-test APK use the same public certificate.
- Installed on physical moto X40 / SM8550; App UID **10231**, 4096-byte pages.
- Device APK SHA-256 matches the produced APK byte-for-byte.
- Signing verification, APK 16 KiB alignment and all ELF LOAD alignments pass.
- Production APK: `app/build/outputs/apk/release/app-release.apk`.

The build scripts now support `--release` / `-Release` with an external private
signing-properties file and release-target instrumentation. Default validation
builds retain their package suffix and signing identity. See [build steps](../macos.md).
Private key bytes/passwords are absent from Git, build output and these records.

## Validation

Apple and Linux AArch64 each pass **5 core tests with interpreter + 5 with JIT**;
one existing fixture-dependent Session test remains ignored in each mode.
Both scoped core Clippy runs pass (`--no-deps`, all targets, `-D warnings`).
Compile-time backend isolation, pinned terminal assets and 139 dependency / 117
original-license notices pass. Release APK, release androidTest and release Lint
build successfully. The source-matched static guest CLI is reused from the same
Runtime pin. Unchanged Runtime ISA/concurrency acceptance is reused rather than
rerunning the entire CPU/network/graphics matrix.

The actual signed release package passes Android `RESULT_OK` for both CPU and
catalog smoke suites. The CPU report is schema 2, flags 385, five native guest
instructions. Its Rust assertions require a real Fastmem projection, no checked
fallback and preserved x18. Catalog acceptance verifies **activity visible** and
**application initialized**, with an empty fresh release catalog. A cold launch
succeeds and the final foreground screen is visually checked:

![Installed release home](android-jit-v2-release-20261206/device-home.png)

The temporary `org.trames.android.test` package is removed after acceptance.
The release app remains installed and foreground. Existing `.validation` and
`.jitv2validation` packages and their environment data are unchanged. No guest
environment is created/deleted in the new release store. This is a release build,
installation and focused startup/CPU acceptance; a physical 16 KiB device and
full production-package distro/graphics acceptance remain separate work.

[Hashes, certificate fingerprint, source snapshot and logs](android-jit-v2-release-20261206/receipt.json).
