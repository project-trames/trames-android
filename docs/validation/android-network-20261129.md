# Android Alpine network repair — 2026-11-29

Android base `10df278fc193515c7da4c1f00bb1a30b1d51c5c9`; Runtime base
`805a1761ddfc2cff63cf73a9216c872e06d223a4`. Version 0.2.1 keeps the existing
validation package, signing identity and environment store. The validated paired
Runtime pin is `95851b771c241797f4c4ed591fe342631251a9a0`.

The owner's existing Alpine reported OpenSSL unexpected EOF and apk's misleading
Permission denied warning. A same-app-UID Android HTTPS control fetched the exact
index successfully. Guest DNS and HTTP also worked. Native socket replay showed
that delaying the valid guest ClientHello could produce EOF on this path, while
immediate replay received ServerHello. Enlarging the JIT working set and reusing
protected private-page aliases reduced guest execution delay; changing DNS alone
was insufficient. Runtime ownership details are in its paired
`docs/validation/jit-working-set-20261129.md` record.

Android now seeds Runtime's host resolver `169.254.0.53`. At startup it migrates
only the exact former public-DNS seed, preserving custom contents and guest
symlinks. The host DNS service follows Android's active network/VPN resolver.
Unit coverage checks missing/default/custom configuration, idempotence and links.

Build scripts touch the selected Cargo static library after a successful build,
so Ninja relinks JNI even if switching interpreter/JIT restores an artifact with
an older timestamp. Final acceptance requires actual native execution; a
successful interpreter artifact cannot satisfy the CPU probe.

## Existing-device acceptance

The network suite requires an explicit existing Alpine id and never installs a
new environment. It compares Android HTTPS against guest DNS, certificate-checked
HTTPS wget and `apk --force-refresh --timeout 12 update`. Each command must exit
zero; the catalog count must remain unchanged. The script holds the screen on
while foreground, reports guest status and detects background pause rather than
silently waiting for a command that cannot execute. It closes its diagnostic
terminal and stops the session after collection; persistent data remain.

The final phone is ARM64 Android 16/API 36, 4 KiB host/guest pages, ordinary
non-debuggable app UID 10226. Native CPU flags are 127, with 2 native instructions
and 3 total probe instructions. The environment count remains **1 before / 1
after**. No emulator or additional guest was created. No root or shell-UID CPU
substitute was used. TLS verification and package signature validation remain
normal; no HTTP mirror or OpenSSL capability override is retained.

The repeated-command run passed all five commands: four HTTPS index downloads
around a main/community forced refresh. Downloads took 2.78, 3.00, 2.86 and 3.69
seconds; the update took 31.63 seconds and reported 26,175 available packages.
A separate standard suite restarts the app and checks configuration, DNS, HTTPS
and both repository indexes. Its raw log and the repeated run are frozen with
[source, artifact and validation receipt](android-network-20261129/receipt.json).

Temporary strace and its automatic dependencies were removed through apk;
temporary host entries and the local TCP relay were restored/removed. Existing
user files and the environment were retained. The user's repositories remain
HTTPS. This accepts this phone and network workload; APK 16 KiB zip alignment
is distinct from acceptance on a 16 KiB device.

Reproduce with [macOS setup](../macos.md). Apple/Linux scoped checks, native JIT
regressions, Android lint, feature isolation and pinned inputs are recorded in
the receipt. CI results are separate from local/device evidence.
