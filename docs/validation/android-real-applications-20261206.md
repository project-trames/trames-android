# Physical Android: real Debian application workflows

2026-12-06, Asia/Hong_Kong. The owner requested the existing automated tests in
the newly created Debian environment, prioritizing real application workflows.

Production `org.trames.android` **0.2.4 (6)**, App UID 10231, non-debuggable;
product `17c6a11`, Runtime `8337468e`; physical moto X40 / SM8550 / Android 16,
4 KiB host pages. Installed APK SHA-256 is
`03d77f10390403b80f13bba5e5916c7d1b73bd8ee6847a276880d4177e00aa2e`.
The existing environment is `7cc886f7-92a7-4b16-96bb-b0c0cec72fc3` (**Debian**).
No alternate benchmark store, shell-UID guest runner or emulator substitutes
for the production Session/JIT/VFS/network path.

## Method and scope

`scripts/validate-android-applications.py` uses the existing signed
`CommandAcceptance` instrumentation to upload and run the unmodified Runtime
CLI workflow scripts. Each case receives its own empty work directory, with a
temporary `/work` symlink to preserve the original absolute paths. An existing
`/work` is refused. The original controlled environment and default 30-second
case timeout are retained. The test reads back base64-encoded raw stdout,
stderr, exit codes and declared artifacts; the host independently compares
exact outputs and deterministic artifact bytes. User files and settings are
preserved. Test data stays in a unique `/tmp/trames-apps-*` directory.

Python, Node, GCC, Make, binutils and bzip2 are installed during preparation.
The compiler additionally requires libc development headers. Installed package
versions, manifest bytes and raw results are retained. The production APK and
Runtime implementation are unchanged; only the test adapter and evidence are
added. No full CPU/graphics regression is rerun for these test-only changes.

This is Android execution of the existing workflow assertions. It is not the
native/KVM matrix gate: the mutable user environment is not a frozen rootfs
bundle and there is no same-image native comparison. CLI workflows do not
constitute GUI browser, media, systemd or Docker acceptance.

## Initial attempt

All 12 CLI scripts execute. Eleven match exit code, stdout/stderr and artifacts.
The GCC/Make case fails because `stdio.h` is missing. The preceding header
installation exits 100 with HTTP connection failures (DNS already resolved the
host); therefore that entire initial instrumentation invocation is also kept
as a failed preparation attempt, not presented as a clean full-suite pass.
A retry downloads the headers successfully. Since libc is upgraded during
preparation, the full CLI list is rerun against the resulting environment.

The initial observed Git workflow takes 13.43 seconds and Node worker/child
workflow 27.31 seconds. These are single cold workflow timings, not native
slowdown ratios or steady-state performance measurements. Preparation itself
is slow and recorded separately from application execution.

## Reproduction

Install the same-signature release test APK, prepare the required packages in
the selected existing environment, then run:

```sh
python3 scripts/validate-android-applications.py \
  --adb /path/to/adb --serial DEVICE_SERIAL \
  --id EXISTING_ENVIRONMENT_UUID --manifest runtime/tests/acceptance/cli.json \
  --output /new/output/directory
```

Network and service manifests use the same entry point. Missing prerequisites
remain blocked, and assertion failures/timeouts remain failures. A supplemental
HTTPS case separately checks DNS, certificate-verified curl and actual response
content; `curl file://` does not prove HTTP/TLS.

## Final result

**15 passed, 3 blocked**: 12/12 CLI workflows, 2/2 original network workflows
and 1 supplemental HTTPS workflow pass. Services are not counted as passes.

| Workflow | Status | Seconds |
| --- | --- | ---: |
| shell.pipeline | passed | 0.29 |
| coreutils.files | passed | 0.53 |
| text.filters | passed | 0.35 |
| archive.roundtrip | passed | 0.72 |
| hash.base64 | passed | 0.33 |
| python.stdlib | passed | 3.35 |
| python.process-threads | passed | 5.38 |
| git.local-workflow | passed | 4.11 |
| curl.file-transfer | passed | 0.45 |
| ssh.key-roundtrip | passed | 0.65 |
| node.workers | passed | 27.8 |
| build.gcc-make | passed | 10.74 |
| ip.address-route | passed | 3.07 |
| ip.namespace-bridge | passed | 3.76 |
| systemd.pid1-services | blocked | 0.0 |
| containerd.shim-startup | blocked | 0.0 |
| docker.lifecycle | blocked | 0.0 |
| curl.https | passed | 1.07 |

The namespace/bridge case initially blocks because Debian supplies `bridge` at
`/usr/sbin/bridge`, whereas the manifest requires `/usr/bin/bridge`. A temporary
symlink supplies the exact declared path, and only that blocked original case
is rerun, passing actual namespace/bridge/veth/ping operations. The alias is
removed afterwards. The initial blocked result is retained.

Systemd lacks PID-1 boot tooling and its acceptance fixture; containerd and
Docker lack original binaries and lifecycle fixtures. Their three rows remain
**blocked**. The environment remains shell-booted; no systemd/Docker or graphical
application acceptance is claimed.

Dependency preparation takes approximately **28 minutes**, separate from the
application case timers; the successful header retry takes **6.69 minutes**.
Those preparation costs and the approximately 28-second Node workflow are
material performance observations, despite compatibility passing. No native
performance baseline or warm-run distribution was collected.

The temporary test APK and bridge alias are removed. `/work` is absent after
cleanup; Debian, its user data and installed tools remain available. The
production application is left foreground. Package setup and application
failures are retained, rather than overwritten by later passing results.

[Summary, package versions, raw outputs and artifacts](android-real-applications-20261206/summary.json),
[content hashes](android-real-applications-20261206/evidence-sha256.json).
