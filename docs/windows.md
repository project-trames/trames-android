# Windows development

Use Git for Windows, Rustup, Python 3, JDK 17 and Android Studio/command-line
tools. The Unix build path is documented separately in [macOS setup](macos.md).

Install MSYS2 with its `perl` and `make` packages (`pacman -S --needed perl make`
inside the MSYS2 shell). The script uses `C:/msys64` by default; set
`MSYS2_LOCATION` for another installation. Android's vendored OpenSSL uses Unix
makefiles and requires MSYS Perl, while Strawberry Perl is for native Visual
Studio builds; see [OpenSSL's Perl notes](https://github.com/openssl/openssl/blob/openssl-3.6.3/NOTES-PERL.md).
`build.ps1` selects MSYS Perl/make, forwards Unix-style NDK tool paths and bounds
make concurrency to `CARGO_BUILD_JOBS` (four by default). CI provisions those
same two MSYS packages before either backend build.

Set `ANDROID_HOME` to the Windows SDK path. Install these pinned packages with
the SDK manager (Android Studio can also install them):

```powershell
sdkmanager.bat "platforms;android-36" "build-tools;36.0.0" "ndk;28.2.13676358" "cmake;3.22.1" "platform-tools"
git submodule update --init --recursive
./scripts/build.ps1
```

The repository's pinned Rust nightly is installed by Rustup. `build.ps1` selects
the Windows NDK clang linker, builds a separate Rust Android static library,
then packages it through the checked-in Gradle wrapper. The wrapper ZIP has a
pinned SHA-256. JIT is explicitly enabled by this script; Cargo's default build
is interpreter-only. `-NativeOnly -InterpreterOnly` checks that alternate build.

Initial packaging is arm64-v8a; guest AArch64 state is independent of the host
ABI. CMake has a distinct x86_64 mapping for future emulator packaging. There
is no x86 JIT backend yet. Native code uses actual host page sizes; guest pages
remain 4096 bytes. Native shared libraries request 16 KiB ELF segment alignment.
Build compatibility does not prove execution on a 16 KiB device.

For app-UID CPU and full workspace acceptance on a connected ARM64 Android device:

```powershell
adb install -r app/build/outputs/apk/validation/app-validation.apk
adb install -r app/build/outputs/apk/androidTest/validation/app-validation-androidTest.apk
adb shell am instrument -w -r org.trames.android.validation.test/org.trames.android.CpuAcceptance
adb shell am instrument -w -r -e suite workspace org.trames.android.validation.test/org.trames.android.CpuAcceptance
```

The validation app is non-debuggable and uses a separate application ID with
local debug signing. It is not the signed release product. Instrumentation
rejects shell/root UIDs and requires two actual native guest instructions,
a direct compiled syscall exit without interpreter fallback, native block links,
cached post-syscall resumption, correct accounting
and unchanged guest bytes. Keep device model,
Android build, app UID, host page size and instrumentation report as evidence.
Repeat on both 4 KiB and 16 KiB Android hosts before claiming device acceptance.

Tool versions follow the [AGP 9.2 compatibility table](https://developer.android.com/build/releases/agp-9-2-0-release-notes)
and [Android page-size guidance](https://developer.android.com/guide/practices/page-sizes).

The workspace suite downloads a real pinned Alpine through the creation UI,
checks UTF-8 metadata, terminal rendering/input, shared files between PTYs,
direct key events, Chinese/emoji composition, keyboard resize, background/resume, configuration drafts across rotation and
persistence after stop/reopen. It creates and deletes only its own environment;
`-e keep true` retains that environment instead. It may bring the app to the
foreground and open the soft keyboard. The phone must be unlocked. Success is
`INSTRUMENTATION_CODE: -1` (`Activity.RESULT_OK`), with no `failure` result.
Screenshots are written to the target application's external files `acceptance/`
directory. CPU-only success does not establish that a distro can boot.

Validated Windows build, target-object and manifest-checker evidence: [2026-11-29 acceptance](validation/windows-build-20261129.md).
