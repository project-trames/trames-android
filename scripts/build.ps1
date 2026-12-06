param([switch]$NativeOnly, [switch]$InterpreterOnly, [switch]$Release)
$ErrorActionPreference = "Stop"
$PSNativeCommandUseErrorActionPreference = $true
$root = Split-Path $PSScriptRoot -Parent
Set-Location $root
$ndkVersion = "28.2.13676358"
$sdk = $env:ANDROID_HOME
if (-not $sdk) { $sdk = $env:ANDROID_SDK_ROOT }
if (-not $sdk) { throw "Set ANDROID_HOME to the Windows Android SDK directory" }
$ndk = Join-Path $sdk "ndk/$ndkVersion"
$bin = Join-Path $ndk "toolchains/llvm/prebuilt/windows-x86_64/bin"
$bin = $bin.Replace('\', '/')
$clang = Join-Path $bin "aarch64-linux-android30-clang.cmd"
if (-not (Test-Path $clang)) { throw "Install NDK $ndkVersion on Windows first (docs/windows.md)" }
# Android OpenSSL uses Unix makefiles, including when Cargo itself is MSVC.
# Select one MSYS toolset instead of the host's Strawberry Perl / Windows make.
$msysRoot = $env:MSYS2_LOCATION
if (-not $msysRoot) { $msysRoot = "C:/msys64" }
$msysBin = (Join-Path $msysRoot "usr/bin").Replace('\', '/')
foreach ($tool in @("perl.exe", "make.exe", "sh.exe")) {
    if (-not (Test-Path (Join-Path $msysBin $tool))) {
        throw "Install MSYS2 perl and make; set MSYS2_LOCATION for a custom location (docs/windows.md)"
    }
}
$env:OPENSSL_SRC_PERL = "$msysBin/perl.exe"
$env:Path = "$msysBin;$env:Path"
$env:CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER = $clang
# cc-rs rewrites the target-named .cmd path with a Windows separator, which
# Unix make then consumes as an escape. Keep the actual compiler path intact.
$env:CC_aarch64_linux_android = "$bin/clang.exe"
$env:CFLAGS_aarch64_linux_android = "$env:CFLAGS_aarch64_linux_android --target=aarch64-linux-android30".Trim()
$env:AR_aarch64_linux_android = "$bin/llvm-ar.exe"
$env:RANLIB_aarch64_linux_android = "$bin/llvm-ranlib.exe"
$env:CARGO_INCREMENTAL = "0"
if (-not $env:CARGO_BUILD_JOBS) { $env:CARGO_BUILD_JOBS = "4" }
if (-not $env:MAKEFLAGS) { $env:MAKEFLAGS = "-j$env:CARGO_BUILD_JOBS" }
$env:CARGO_TARGET_DIR = Join-Path $root "target"
python runtime/scripts/build-guest-cli.py
if ($LASTEXITCODE -ne 0) { throw "Guest CLI build failed" }
rustup show
if ($LASTEXITCODE -ne 0) { throw "Rust toolchain installation failed" }
rustup target add aarch64-linux-android
if ($LASTEXITCODE -ne 0) { throw "Android Rust target installation failed" }
if ($Release -and -not $NativeOnly) {
    if (-not $env:TRAMES_ANDROID_SIGNING_PROPERTIES -or -not (Test-Path $env:TRAMES_ANDROID_SIGNING_PROPERTIES)) {
        throw "Set TRAMES_ANDROID_SIGNING_PROPERTIES to the private release signing properties."
    }
}
$arguments = @("build", "--locked", "--release", "--target", "aarch64-linux-android", "-p", "trames-android-core")
if (-not $InterpreterOnly) { $arguments += @("--features", "jit") }
cargo @arguments
if ($LASTEXITCODE -ne 0) { throw "Rust Android build failed" }
# Cached feature artifacts can predate the JNI library. Relink the selected backend.
(Get-Item (Join-Path $env:CARGO_TARGET_DIR "aarch64-linux-android/release/libtrames_android_core.a")).LastWriteTimeUtc = [DateTime]::UtcNow
if (-not $NativeOnly) {
    if ($InterpreterOnly) { throw "Interpreter-only mode validates the native core; use -NativeOnly. APK acceptance requires JIT." }
    if ($Release) {
        ./gradlew.bat --no-daemon --max-workers=4 -PtramesTestBuildType=release :app:assembleRelease :app:assembleReleaseAndroidTest :app:lintRelease
    } else {
        ./gradlew.bat --no-daemon --max-workers=4 :app:assembleValidation :app:assembleValidationAndroidTest :app:lintValidation
    }
    if ($LASTEXITCODE -ne 0) { throw "Android APK build failed" }
}
