# Android workspace and physical acceptance — 2026-11-28

Base Android `1d5c100d025112a9884fa7503ca45fea08f84a97`, Runtime
`6930b14bcce6abbd33b8518d22e56eb338970ad2`. The paired validated Runtime pin is
`805a1761ddfc2cff63cf73a9216c872e06d223a4` (Android host ports and tagged frames).
Version 0.2.0 provides a native Android workspace following the iPad interface:
environment manager, narrow/wide layout, terminal/browser tabs, persistent
resource/session configuration, themes, font/extra-key preferences, SAF rootfs
import and pinned checksummed Alpine/Debian creation.

The app uses Runtime's shared env.toml, persistent VFS, Session, NativeTerminals
and selected software CPU. Runtime/Engine construction stays on the owning Rust
thread. JNI carries UTF-8 control messages and bounded byte queues, never guest
instructions. Offline xterm 6.0.0 + addon-fit 0.11.0 have pinned integrity/file
hashes and full original license texts. Remote browser tabs have no terminal
JavaScript bridge. App-private rootfs cache replaces the inaccessible Android
process default without changing TMPDIR.

Physical device: moto X40, ARM64, Android 16/API 36, host and guest page size
4096. Validation package `org.trames.android.validation`, ordinary app UID 10226,
non-debuggable, local debug signature. No root, KVM, pKVM, emulator or shell-UID
substitute was used. Serial numbers are intentionally omitted from the record.

The owner's first Alpine open exposed a real native abort: the lazy anonymous
Frame pointer token assumed bit 63 was free, but Bionic supplied tagged pointers.
The paired Runtime fix selects bit 55 on Android AArch64 at compile time and
preserves the complete tag. It adds no runtime feature check or per-access
work. The CPU probe now explicitly covers this lazy mapping/shared-view/cache
path. Apple/Linux token encoding stays unchanged.

Each terminal has a persistent one-tap **按键直通 / 文本输入** mode switch. Direct
keys request TYPE_NULL character events; text mode retains Chromium's original
IME composition connection for Chinese and Unicode. Both retain the original
WebView key handling and Runtime PTY. The direct-mode approach follows the
[Termux input model](https://github.com/termux/termux-app/blob/master/terminal-view/src/main/java/com/termux/view/TerminalView.java).
The Android IME interface is invoked on its own callback Handler during tests;
no phone keyboard setting is changed. New/cycled terminals also acquire native
Android focus. Creating another environment now selects its new detail page
after catalog publication, rather than retaining the previous environment.

[Receipt and source/artifact hashes](android-workspace-20261128/receipt.json),
[full device report](android-workspace-20261128/device-application.log),
[text-mode screenshot](android-workspace-20261128/terminal-text-input.png) and
[reopened shell](android-workspace-20261128/terminal-reopened.png).

Validation results:

| Check | Result |
| --- | --- |
| Non-debuggable ordinary app UID CPU | flags 127; 2 native instructions; 3 retired probe instructions; direct SVC; no generic fallback |
| Real device workspace | 27 checkpoints; INSTRUMENTATION_CODE -1 / RESULT_OK |
| Real pinned Alpine + UTF-8 metadata | created through native UI; actual original shell ELF executes |
| PTY and files | two terminals, shared file, uname aarch64, stop/reopen persistence |
| Android input | direct ASCII key events while Chinese IME selected; Chinese/emoji composition and guest-visible UTF-8; IME viewport/stty match |
| Lifecycle and layout | background pause, foreground resume, live session preserved; unsaved config draft survives portrait/landscape; discard keeps durable config |
| Apple scoped core / selected JIT graph | 13 passed, 1 explicit fixture ignored; native emitter excluded |
| ARM64 Linux native JIT core | 13 passed, 1 explicit fixture ignored |
| Apple and Linux real Alpine fixture | 1 passed each; persistent shared files, stop/reopen, resize, lifecycle and failure cleanup |
| Apple and Linux strict consumer Clippy | passed |
| Private rootfs-cache regression | 1 passed on Apple and Linux |
| Android native cross-builds | release JIT and separate interpreter-only passed; JIT restored before final packaging |
| APKs and Android lint | passed; final APK signature and 16 KiB zip alignment verified |
| Feature isolation / third parties | passed; default graph excludes JIT; 139 reviewed Rust packages / 117 original texts; pinned terminal asset hashes |

Reproduction uses the commands in [Windows](../windows.md) or
[macOS setup](../macos.md). Build guest CLI before independent host tests.
The workspace suite creates and removes only its own environment (`-e keep true`
retains it); the catalog suite is read-only. Test logs/artifacts live outside
source until their final evidence is frozen here. Reused successful checks are
not rerun for documentation changes.

This validates one 4 KiB physical phone and the listed workload. Native ELF/APK
16 KiB alignment is not 16 KiB device acceptance. Debian/custom import, remote
browser flows, guest GPU/audio/video, directory sharing, systemd and Docker have
not been accepted on this Android app in this batch. Source-level adapters and
interface availability must not be presented as successful device workloads.
