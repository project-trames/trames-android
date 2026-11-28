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
