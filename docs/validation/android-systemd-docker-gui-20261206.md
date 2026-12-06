# Physical Android: systemd, Docker and graphical environments

Started 2026-12-06; completed 2026-12-07, Asia/Hong_Kong. The owner explicitly authorized creating
separate environments to run the previously blocked services and graphical
workflows. The existing **Debian** environment is retained.

## Environments and frozen inputs

The actual non-debuggable `org.trames.android`, App UID 10231, executes on the
moto X40 / SM8550, Android 16, 4 KiB pages. Runtime stays pinned to
`8337468e5dc2323b4df006893d23389c37acfaa3`.

- **Android 服务验收**: `f9889a62-9ccf-4fa8-960a-f9350b53306c`, actual product
  systemd boot, 4 workers, 4096 MiB limit.
- **Android 图形验收**: `db34f9ea-5d3c-47de-bb5a-b9b221ae9262`, shell boot,
  4 workers, 4096 MiB limit.

The pinned Debian ARM64 archive (`2b70e040…`) is prepared on the existing
ARM64 Linux test VM inside the existing disposable chroot/mount/PID namespace
installer. `policy-rc.d` prevents package services from starting on that host.
Stock systemd, Docker/runc/containerd, Firefox ESR, Xvfb/Openbox/xterm/xclock,
xdotool, x11vnc/noVNC and supporting tools are installed there. This preparation
is not phone execution acceptance. The resulting image is frozen and both
instances are imported by the real Android product `create` request:

`feb635c4825856cb1b95d072a868c22488a1fa3096d8cbe9562ca441eacefd80`

The archive remains locally at
`/Users/main/dev/trames/target/android-system-gui-20261206/rootfs.tar.gz`.
Numeric ownership, modes, links and xattrs/ACLs are retained in the archive.
The image uses Android host DNS. Only Docker/containerd service autostart is
disabled for the manual lifecycle fixture; runtime/driver/seccomp defaults are
unchanged. No Docker daemon or persistent service is installed on the host.

## Results

| Workflow | Result | Evidence |
| --- | --- | --- |
| Product systemd boot | passed | `/proc/1/comm` is systemd; `basic.target` active |
| systemd poweroff | **failed to finish within 90 s** | reaches `poweroff.target`, last output is “Sending SIGTERM to remaining processes…” |
| systemd services | passed, 22.99 s | stock oneshot/notify helper, active states, real journal marker, notify restart/stop, zero failed units |
| containerd shim lifecycle | passed, 57.83 s | original 20-iteration Connect/Shutdown/reap assertions |
| Docker default lifecycle | **failed**, 30.71 s | dockerd starts a managed containerd, then times out waiting for readiness; no successful `docker info` or container lifecycle |
| Linux X11 rendering/input | passed as a component | real Xvfb/Openbox, xterm keyboard command writes expected file; xclock rendered; desktop screenshot inspected |
| Android desktop forwarding | **failed** | actual product BrowserPane loads noVNC HTML; WebSocket connection fails on both 5900 and 15900 |
| Windowed Firefox | **failed** | no JavaScript/page-ready callback within 150 s |
| Isolated headless Firefox | **failed**, 154.81 s | original browser produces no expected canvas screenshot; 150 s timeout and XPIProvider/AsyncShutdown ABORT in log |

The standard containerd and Docker scripts retain their original assertions.
The Android systemd service script uses actual product PID 1 and the stock
fixture's oneshot/notify executables, rather than trying to execute a second
PID-1 boot helper underneath an already booted systemd.

A test-process subreaper is required for the original containerd fixture's
orphan-child `waitpid`, matching the old PID-namespace test-root semantics.
The first attempt without it fails with ECHILD and is retained. Required tar
and shell data fixtures are checked for existence, rather than erroneously
requiring every prerequisite to be executable. Neither change modifies the
runtime, containerd binary or third-party assertions.

The initial xterm input test raced shell readiness; waiting for a real child
shell marker fixes that fixture. Subsequent screenshots and the expected file
prove keyboard input and rendering. The first Python websockify/HTTP forwarding
setup does not become ready within 20 s. A second setup uses stock BusyBox HTTP
and x11vnc's direct WebSocket transport: its Linux-side workflow passes in
28.27/28.40 s, but the product WebView reports “无法连接到服务器” on both ports.
This is recorded as an end-to-end failure, not a successful Android desktop.

The isolated Firefox test retains the default sandbox and renderer. Its log
contains `ABORT: ...addons/XPIProvider.sys.mjs:2842`, at the packaged call to
`AsyncShutdown.appShutdownConfirmed.addBlocker`. This identifies the observed
failure site, not the underlying cause. The Docker debug probe is inconclusive:
at its sampling point only dockerd is present; it yields no useful containerd
Go stack. It is not counted as Docker acceptance.

![Actual Linux desktop and keyboard output](android-systemd-docker-gui-20261206/linux-desktop-xterm-clock.png)

## File-transfer fix discovered during acceptance

Exporting the real desktop image exposes an unrelated product bug:
`application.rs` uses `0x10000` to open the shared directory. Runtime's unified
guest ABI defines that as `O_DIRECT`; `O_DIRECTORY` is `0x4000`. The product
returns EINVAL before export. The regular-file flag also used `0x20000`
(`O_LARGEFILE`) instead of the intended `O_NOFOLLOW` (`0x8000`). Both now use the
existing exported Runtime constants. No CPU/memory hot path is changed.

The fix ships as **0.2.5 (7)** with the existing release signing identity,
installed using `adb install -r`, preserving all environments and UID. A new
binary import/list/export round-trip regression passes. Apple and clean,
pin-matched Linux AArch64 each pass 8 core tests with interpreter and 8 with
JIT (one existing fixture remains ignored per mode); scoped Clippy, Android
native build, signed release/test APK and release Lint pass. The initial Linux
snapshot lacked the source-matched guest CLI artifact; supplying that existing
unchanged artifact resolves the infrastructure error before tests execute.

The original service/containerd/Docker and first windowed-GUI attempts use
0.2.4; later graphical/headless/export checks use 0.2.5. Only cold file transfer
changes between them, so unchanged execution results are retained rather than
rerunning the full CPU/graphics matrix. The desktop PNG successfully exports
through the fixed production VFS endpoint; explicit test-owned inline data
transfer preserves Android's private external-file permissions.

## Scope and artifacts

These are real Android app-UID executions of the named workflows, not the
native/KVM matrix gate or a same-image native performance comparison. Guest X11
software rendering does not prove the pending Android host GPU/display adapter.
No sandbox, seccomp, default runc or overlay2 policy is disabled to produce a
passing result. Firefox and Docker failures remain red.

The test-owned environments and their installed applications remain available.
The frozen image, manifests, scripts, complete raw logs and diagnostic outputs
are retained; user metadata is omitted from archived instrumentation results.
[Receipt and evidence hashes](android-systemd-docker-gui-20261206/receipt.json).

The final catalog smoke passes with all three expected environment UUIDs present.
The temporary signed test package and phone-side installation archive are
removed, and the production app is left foreground. Only the test-owned Linux
image build directory is deleted; its frozen archive remains on this Mac.
The poweroff attempt reaches `poweroff.target` but does not reach stopped within
90 seconds, so normal guest shutdown remains a failed lifecycle assertion.
