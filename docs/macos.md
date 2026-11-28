# macOS build and connected device

The owner authorized local builds and use of the connected physical phone.
Use Rustup, Python 3, JDK 17 and the ARM64 Android command-line tools. Android
Studio and an emulator are unnecessary. Keep SDK and Gradle caches outside Git.

Install the same SDK packages pinned in [Windows setup](windows.md), including
NDK 28.2.13676358 and CMake 3.22.1. Set `JAVA_HOME`, `ANDROID_HOME`, optionally
`GRADLE_USER_HOME`, then run:

```sh
scripts/build.sh
```

The script builds the source-matched static guest CLI, configures NDK clang,
AR/RANLIB and packages the JIT validation app, instrumentation APK and lint
results. `scripts/build.sh --native-only --interpreter-only` checks the separate
interpreter build. Rebuild the normal JIT artifact before packaging after that
check. `CARGO_TARGET_DIR` and `CARGO_BUILD_JOBS` are configurable (default 4 jobs).

Use the same ADB commands and acceptance requirements as Windows. USB debugging
must be authorized on an unlocked phone. `adb install -r` updates the validation
package without deleting its environments. The validation package uses local
debug signing but is non-debuggable. Keep the signing key to permit future
updates. Never treat a build or a shell-UID probe as device acceptance.

The network suite uses **an existing Alpine environment** and never creates one.
It compares Android HTTPS with guest DNS, HTTPS wget and a forced-refresh apk
update, and fails if any guest command exits unsuccessfully:

```sh
adb shell am instrument -w -r -e suite network -e id EXISTING_ALPINE_ID \
  org.trames.android.validation.test/org.trames.android.CpuAcceptance
```

It opens and closes one diagnostic terminal, then stops that environment after
collecting output. Persistent files and the environment catalog remain intact;
`apk update` refreshes its normal package indexes. The default suite allows up
to 120 seconds for the complete package-index workload. `-e commands` accepts a
JSON array for focused commands in that same environment; all must exit zero.

Keep the phone unlocked and the app in the foreground. The suite holds the
screen on during collection and reports a paused guest as a failure. Evidence:
[Alpine network acceptance](validation/android-network-20261129.md).

CPU profiling and bounded long commands on an existing environment are described
in [Geekbench profiling](validation/geekbench-cpu-profile-20261129.md).
