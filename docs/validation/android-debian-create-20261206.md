# Android Debian creation: package setup exit 100

2026-12-06, Asia/Hong_Kong. The owner reported that the actual signed release
could not create Debian: `Debian package setup exited with 100`.

## Reproduction and correction

On release 0.2.3 (5), import the exact product-pinned Debian 13 ARM64 rootfs
(SHA-256 `2b70e040f7d132c8d366ee0223462552686510fb372ea5a83822973c30f19e36`)
as a minimal shell environment, then run the real guest's apt update. The
archive includes a Cloudflare-commented `/etc/resolv.conf` with `1.1.1.1` and
`1.0.0.1`. `getent` fails, and apt reports `Temporary failure resolving
'deb.debian.org'` for all three repositories and exits **100**. The previous
startup/catalog/CPU acceptance did not exercise real package provisioning.

Release **0.2.4 (6)** migrates this exact archive seed to the Runtime host DNS
endpoint (`169.254.0.53`) before provisioning and on environment startup. The
migration requires the official distribution and archive hash; custom archive
or edited DNS settings remain intact. The earlier exact legacy-seed migration,
missing-file behavior and symlink preservation remain covered.

Provisioning now retains the latest 16 KiB of stdout/stderr and includes it in
nonzero-exit errors. This is local to cold package setup. No Runtime CPU/memory
hot path or Runtime pin is changed. Custom guest DNS and user environment data
are preserved.

## Scoped validation

Apple and Linux AArch64 each pass **7 core tests with interpreter and 7 with
JIT**, including exact official-seed migration, custom-DNS preservation and
bounded setup error capture. One existing fixture-dependent test remains
ignored in each mode. Both scoped Clippy runs pass. Android native release,
signed release APK/test APK and release Lint build successfully. Backend feature
isolation, pinned terminal assets and dependency notices also pass. Runtime
remains `8337468e5dc2323b4df006893d23389c37acfaa3`; unchanged ISA/graphics and
concurrency acceptance is reused.

The `debian_create` instrumentation suite downloads/verifies the official image,
calls the same product `create` request as the UI with **standard tools**, then
opens a real terminal to check DNS and every requested package's installed
status. It runs inside non-debuggable `org.trames.android` at App UID 10231,
using the real Session/JIT/network/VFS. It does not substitute shell-UID Linux,
a minimal import without package setup, or a preinstalled benchmark image.

On the physical moto X40 / SM8550 (Android 16, 4 KiB host pages), actual
standard/shell creation **passes**, publishing environment
`7cc886f7-92a7-4b16-96bb-b0c0cec72fc3` named **Debian**. Terminal DNS resolves
`deb.debian.org`; all **21** requested packages report `install ok installed`;
both terminal commands exit 0 and the suite returns `RESULT_OK`. The first
complete creation/validation run took approximately **9.5 minutes**; this is
creation correctness acceptance, not a package-install performance claim.

A second physical run opens the minimal diagnostic environment created by
0.2.3 and verifies startup migration to `169.254.0.53` and successful DNS
resolution (`RESULT_OK`). This uses the final formatted test APK. The create
run used the same test semantics before Java formatting; the production APK
is byte-identical throughout both runs.

The signed 0.2.4 APK is installed with `adb install -r`, retaining App UID 10231
and product data. Installed bytes match the final release APK. The existing
release certificate is unchanged; ZIP and ELF 16 KiB alignment checks pass.
Other validation packages and their guest environments are untouched. No
systemd/development-profile creation or physical 16 KiB device is claimed by
this focused acceptance.

After verification, only the task-owned minimal diagnostic environment is
deleted through the product UI, after confirming its UUID/name. Final catalog
acceptance confirms the working **Debian** is the only release-store environment.
The temporary `org.trames.android.test` package is removed, and the actual
release UI opens Debian to a visible `root@trames:~#` prompt:

![Ready Debian terminal](android-debian-create-20261206/device-debian-ready.png)

To reproduce this focused acceptance on the signed release (the test creates
and retains one environment):

```sh
adb shell am instrument -w -r -e suite debian_create \
  -e packages standard -e boot shell \
  org.trames.android.test/org.trames.android.CpuAcceptance
```

The suite also accepts `packages=minimal|development` and `boot=systemd`. Those
options are not substitutes for the standard package-setup regression above.
[Receipts and scoped logs](android-debian-create-20261206/receipt.json).
