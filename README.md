# Trames Android

Non-root Android app using the shared [Trames Runtime](https://github.com/project-trames/trames-runtime).
The selected execution route is the opt-in AArch64 JIT v2, sharing Runtime CPU,
memory and scheduling contracts. Supported instructions run as native blocks;
unsupported instructions retain the reference engine's precise semantics. A pure
interpreter backend is selected separately at compile time. Original guest
executable bytes are never rewritten.

The native Android workspace follows the iPad app: environment management,
terminal and browser tabs, a narrow-screen manager and a wide-screen sidebar,
autosaved resource/session configuration, light/dark themes and keyboard controls.
The tab count opens the overview. On wide screens a terminal or browser can sit
beside the active tab or open in a draggable floating window. Each environment
has session activity, clipboard shortcut preferences and a host/isolated network
mode. With an environment stopped, Files & sharing transfers files between the
Android document picker and the guest directory `/mnt/Android/Shared`.
Each terminal offers Direct keys (character events) and Text input (IME
composition for Chinese/Unicode), with a persistent one-tap mode switch.
Alpine and Debian images come from Runtime's pinned checksummed sources; custom
rootfs archives and TOML configurations can be imported with Android's document picker.
Debian offers minimal, standard and development packages and shell or systemd boot.
Selecting Android accepts an ARM64 adapter package, downloads its pinned Waydroid
inputs and installs the image before the Android init boot path becomes available. The shared
Session runs under the ordinary app UID with app-private persistent storage,
PTYs and host networking. Backgrounding pauses guest execution; returning resumes
it. Closing a terminal does not erase its environment.

Windows remains the CI packaging host. The owner also authorized minimal local
macOS builds and acceptance on a connected physical ARM64 phone. No emulator is
required. See [Windows setup](docs/windows.md), [macOS setup](docs/macos.md),
[execution design](docs/execution.md) and [workspace acceptance](docs/validation/android-workspace-20261128.md) and
[Alpine networking](docs/validation/android-network-20261129.md).

Guest desktop display and host GPU/audio/video adapters are still pending on Android.
The Android guest boot path and Debian systemd provisioning require runtime acceptance.

```powershell
git clone --recurse-submodules https://github.com/project-trames/trames-android.git
cd trames-android
./scripts/build.ps1
```

Pure Rust host checks (no Android SDK):

```sh
python3 runtime/scripts/build-guest-cli.py
cargo test --locked -p trames-android-core
cargo test --locked -p trames-android-core --features jit
```

GPL-3.0-or-later. Runtime and dependencies retain their own notices.

Build and package evidence: [bootstrap validation](docs/validation/bootstrap-20261127.md).
