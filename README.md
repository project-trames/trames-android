<p align="center">
  <img src="https://raw.githubusercontent.com/project-trames/.github/main/assets/trames-icon.png" alt="Trames icon" width="112">
</p>

<h1 align="center">Trames Android</h1>

<p align="center">
  <strong>A non-root local Linux workspace for Android, powered by the shared Trames userspace kernel and opt-in aarch64 JIT.</strong>
</p>

<p align="center">
  Run unmodified <code>aarch64</code> Alpine and Debian Linux environments inside a standard Android app sandbox—no root, no emulator, and no guest kernel required.
</p>

<p align="center">
  <a href="#building-and-testing"><img src="https://img.shields.io/badge/Android-aarch64-30303d?style=flat-square&amp;logo=android&amp;logoColor=white" alt="Android aarch64"></a>
  <a href="docs/execution.md"><img src="https://img.shields.io/badge/execution-aarch64%20JIT%20%7C%20Interpreter-7c5269?style=flat-square" alt="aarch64 JIT and Interpreter"></a>
  <a href="rust-toolchain.toml"><img src="https://img.shields.io/badge/Rust-nightly-b65437?style=flat-square&amp;logo=rust&amp;logoColor=white" alt="Rust nightly"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0--or--later-7c5269?style=flat-square" alt="GPL-3.0-or-later"></a>
</p>

<p align="center">
  <a href="#features">Features</a> ·
  <a href="#execution-model">Execution</a> ·
  <a href="#building-and-testing">Building</a> ·
  <a href="#documentation">Documentation</a> ·
  <a href="#license">License</a>
</p>

---

## Features

Trames Android brings the [Trames iPad](https://github.com/project-trames/trames-ipad) workspace model to standard non-root Android phones and tablets, built directly on the shared [Trames Runtime](https://github.com/project-trames/trames-runtime):

* **Multi-Distro Local Environments**: Provision checksum-verified **Alpine** and **Debian** (minimal, standard, or development packages; shell or systemd boot) environments, or import custom `aarch64` rootfs archives and TOML configs via Android's document picker.
* **Adaptive Phone & Tablet Workspace**: Narrow-screen environment manager and wide-screen sidebar, multi-tab terminals and built-in localhost browser, split side-by-side panes and draggable floating windows on wide screens, autosaved resource/session settings, and light/dark themes.
* **Direct Keys & IME Terminal Input**: One-tap persistent toggle between **Direct keys** (raw character events) and **Text input** (IME composition for Chinese/Unicode), plus clipboard shortcut controls.
* **App-Private Persistence & File Sharing**: Runs under the ordinary app UID with persistent app-private storage, PTYs, host/isolated network modes, automatic pause/resume across backgrounding, and bidirectional file transfer between Android's document picker and `/mnt/Android/Shared`.
* **Android Guest Adapter Path**: Supports importing an `aarch64` adapter package and downloading pinned Waydroid inputs for the Android init boot path (pending runtime acceptance).

### Current Scope

Guest desktop display and host GPU/audio/video adapters are still pending on Android. The Android guest boot path and Debian `systemd` provisioning remain pending runtime acceptance.

---

## Execution Model

* **Opt-in `aarch64` JIT v2 (`trames-jit-v2`)**: Shares Runtime CPU, memory, and scheduling contracts—supported instructions compile to native blocks while unsupported instructions retain the reference engine's precise semantics. Original guest executable bytes are never rewritten.
* **Pure Interpreter Backend**: Can be selected separately at compile time without JIT.
* **Shared Ecosystem**: Shares Linux OS semantics in [Trames Runtime](https://github.com/project-trames/trames-runtime) with [Trames iPad](https://github.com/project-trames/trames-ipad), [Trames Mac](https://github.com/project-trames/trames-mac), [Trames Linux](https://github.com/project-trames/trames-linux), [Trames Windows](https://github.com/project-trames/trames-windows), and [trames-run](https://github.com/project-trames/trames-run).

---

## Building and Testing

Windows is the primary CI packaging host; minimal local macOS builds and acceptance on a connected physical `aarch64` Android phone are also supported (no emulator required).

```powershell
git clone --recurse-submodules https://github.com/project-trames/trames-android.git
cd trames-android
./scripts/build.ps1
```

Pure Rust host checks (no Android SDK required):

```sh
python3 runtime/scripts/build-guest-cli.py
cargo test --locked -p trames-android-core
cargo test --locked -p trames-android-core --features jit
```

---

## Documentation

| Topic | Guides & Validation |
| :--- | :--- |
| **Platform Setup** | [Windows Setup](docs/windows.md) · [macOS Setup](docs/macos.md) |
| **Architecture** | [Execution Design](docs/execution.md) |
| **Validation** | [Bootstrap Validation](docs/validation/bootstrap-20261127.md) · [Workspace Acceptance](docs/validation/android-workspace-20261128.md) · [Alpine Networking](docs/validation/android-network-20261129.md) |

---

## Community and Contributing

Bug reports, reproduction cases, and pull requests are welcome. Please read our [Contribution Guidelines](https://github.com/project-trames/.github/blob/main/CONTRIBUTING.md) and [`AGENTS.md`](AGENTS.md) before submitting patches.

* **Issues**: [GitHub Issue Tracker](https://github.com/project-trames/trames-android/issues)
* **Security**: Report vulnerabilities privately per [SECURITY.md](https://github.com/project-trames/.github/blob/main/SECURITY.md)
* **Conduct**: We adhere to the [Project Code of Conduct](https://github.com/project-trames/.github/blob/main/CODE_OF_CONDUCT.md)
* **AI Agent Consent**: AI agents interacting with this repository are requested to follow [`AGENT-CONSENT.md`](AGENT-CONSENT.md) (ARCP)

---

## License

Trames Android is licensed under the **GNU General Public License v3.0 or later** ([GPL-3.0-or-later](LICENSE)).
Runtime and third-party dependencies retain their own notices.

---

<p align="center">
  Part of <a href="https://github.com/project-trames">Project Trames</a> · A portable userspace Linux runtime with pluggable execution engines.
</p>
