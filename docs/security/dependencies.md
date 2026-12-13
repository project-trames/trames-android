# Dependency notices

Rust records and original license texts come from the pinned shared Runtime.
The Gradle 9.4.1 wrapper is from https://github.com/gradle/gradle/tree/v9.4.1
and retains its Apache 2.0 license at `third-party/gradle-LICENSE.txt`.
The wrapper JAR SHA-256 is checked during bootstrap; its distribution ZIP hash
is pinned in `gradle-wrapper.properties`. Android build tools are external tools,
not bundled SDK binaries. APK runtime dependencies are the platform APIs and
our own JNI/Rust libraries. The offline terminal bundles @xterm/xterm 6.0.0
and @xterm/addon-fit 0.11.0 with both original MIT texts. Source URLs, npm
integrities and per-file hashes are recorded in `third-party/terminal-assets.json`
and checked by `scripts/check-terminal-assets.py`. No npm installation is
required at build time. The app shows the complete Runtime/Rust, terminal, libc
and project license texts from its local assets.

<!-- BEGIN GENERATED RUST DEPENDENCIES -->

## Rust dependencies

Generated from the committed lockfiles. This is the complete locked closure,
including optional, build, test and other-target packages; it is not a claim
that every entry is linked into each product. Project-owned packages are excluded.

| Package | Version | Declared license | Selected license | Scope |
| --- | --- | --- | --- | --- |
| adler2 | 2.0.1 | 0BSD OR MIT OR Apache-2.0 | MIT | Main |
| ahash | 0.8.12 | MIT OR Apache-2.0 | MIT | Main |
| ash | 0.38.0+1.3.281 | MIT OR Apache-2.0 | MIT | Main |
| bitflags | 1.3.2 | MIT/Apache-2.0 | MIT | Main |
| bitflags | 2.13.2 | MIT OR Apache-2.0 | MIT | Main |
| block-buffer | 0.10.4 | MIT OR Apache-2.0 | MIT | Main |
| bumpalo | 3.20.3 | MIT OR Apache-2.0 | MIT | Main |
| byteorder | 1.5.0 | Unlicense OR MIT | MIT | Main |
| cc | 1.8.0 | MIT OR Apache-2.0 | MIT | Main |
| cfg-if | 1.0.5 | MIT OR Apache-2.0 | MIT | Main |
| cfg_aliases | 0.2.2 | MIT | MIT | Main |
| concurrent-queue | 2.5.0 | Apache-2.0 OR MIT | MIT | Main |
| const-random | 0.1.18 | MIT OR Apache-2.0 | MIT | Main |
| const-random-macro | 0.1.16 | MIT OR Apache-2.0 | MIT | Main |
| constant_time_eq | 0.6.1 | CC0-1.0 OR MIT-0 OR Apache-2.0 | MIT | Main |
| core_detect | 1.0.0 | MIT/Apache-2.0 | MIT | Main |
| cpufeatures | 0.2.17 | MIT OR Apache-2.0 | MIT | Main |
| crc | 3.4.0 | MIT OR Apache-2.0 | MIT | Main |
| crc-catalog | 2.5.0 | MIT OR Apache-2.0 | MIT | Main |
| crc32fast | 1.5.2 | MIT OR Apache-2.0 | MIT | Main |
| crossbeam-utils | 0.8.23 | MIT OR Apache-2.0 | MIT | Main |
| crunchy | 0.2.4 | MIT | MIT | Main |
| crypto-common | 0.1.7 | MIT OR Apache-2.0 | MIT | Main |
| defmt | 0.3.100 | MIT OR Apache-2.0 | MIT | Main |
| defmt | 1.1.1 | MIT OR Apache-2.0 | MIT | Main |
| defmt-macros | 1.1.1 | MIT OR Apache-2.0 | MIT | Main |
| defmt-parser | 1.0.0 | MIT OR Apache-2.0 | MIT | Main |
| digest | 0.10.7 | MIT OR Apache-2.0 | MIT | Main |
| downcast-rs | 1.2.1 | MIT/Apache-2.0 | MIT | Main |
| encoding_rs | 0.8.42 | (Apache-2.0 OR MIT) AND BSD-3-Clause | MIT AND BSD-3-Clause | Main |
| equivalent | 1.0.3 | Apache-2.0 OR MIT | MIT | Main |
| errno | 0.3.14 | MIT OR Apache-2.0 | MIT | Main |
| ext4-view | 1.0.0 | MIT OR Apache-2.0 | MIT | Main |
| filetime | 0.2.29 | MIT/Apache-2.0 | MIT | Main |
| find-msvc-tools | 0.1.14 | MIT OR Apache-2.0 | MIT | Main |
| flate2 | 1.1.10 | MIT OR Apache-2.0 | MIT | Main |
| generic-array | 0.14.7 | MIT | MIT | Main |
| gethostname | 1.1.0 | Apache-2.0 | Apache-2.0 | Main |
| getrandom | 0.2.17 | MIT OR Apache-2.0 | MIT | Main |
| getrandom | 0.3.4 | MIT OR Apache-2.0 | MIT | Main |
| getrandom | 0.4.3 | MIT OR Apache-2.0 | MIT | Main |
| hash32 | 0.3.1 | MIT OR Apache-2.0 | MIT | Main |
| hashbrown | 0.16.1 | MIT OR Apache-2.0 | MIT | Main |
| hashbrown | 0.17.1 | MIT OR Apache-2.0 | MIT | Main |
| heapless | 0.8.0 | MIT OR Apache-2.0 | MIT | Main |
| hermit-abi | 0.5.3 | MIT OR Apache-2.0 | MIT | Main |
| indexmap | 2.14.2 | Apache-2.0 OR MIT | MIT | Main |
| itoa | 1.0.18 | MIT OR Apache-2.0 | MIT | Main |
| jobserver | 0.1.35 | MIT OR Apache-2.0 | MIT | Main |
| js-sys | 0.3.107 | MIT OR Apache-2.0 | MIT | Main |
| libc | 0.2.190 | MIT OR Apache-2.0 | MIT | Main |
| libloading | 0.8.9 | ISC | ISC | Main |
| liblzma-sys | 0.4.9 | MIT OR Apache-2.0 | MIT AND 0BSD | Main |
| libz-sys | 1.1.33 | MIT OR Apache-2.0 | MIT AND Zlib | Main |
| linux-raw-sys | 0.12.1 | Apache-2.0 WITH LLVM-exception OR Apache-2.0 OR MIT | MIT | Main |
| lock_api | 0.4.14 | MIT OR Apache-2.0 | MIT | Main |
| log | 0.4.34 | MIT OR Apache-2.0 | MIT | Main |
| managed | 0.8.0 | 0BSD | 0BSD | Main |
| memchr | 2.8.3 | Unlicense OR MIT | MIT | Main |
| miniz_oxide | 0.9.1 | MIT OR Zlib OR Apache-2.0 | MIT | Main |
| multiversion_no_op | 1.0.0 | Apache-2.0 OR MIT | MIT | Main |
| nix | 0.31.3 | MIT | MIT | Main |
| once_cell | 1.21.4 | MIT OR Apache-2.0 | MIT | Main |
| openssl-src | 300.6.1+3.6.3 | MIT/Apache-2.0 | MIT AND Apache-2.0 | Main |
| openssl-sys | 0.9.118 | MIT | MIT | Main |
| parking_lot | 0.12.5 | MIT OR Apache-2.0 | MIT | Main |
| parking_lot_core | 0.9.12 | MIT OR Apache-2.0 | MIT | Main |
| pin-project-lite | 0.2.19 | Apache-2.0 OR MIT | MIT | Main |
| pkg-config | 0.3.34 | MIT OR Apache-2.0 | MIT | Main |
| polling | 3.11.0 | Apache-2.0 OR MIT | MIT | Main |
| proc-macro2 | 1.0.107 | MIT OR Apache-2.0 | MIT | Main |
| quick-xml | 0.41.0 | MIT | MIT | Main |
| quote | 1.0.47 | MIT OR Apache-2.0 | MIT | Main |
| r-efi | 5.3.0 | MIT OR Apache-2.0 OR LGPL-2.1-or-later | MIT | Main |
| r-efi | 6.0.0 | MIT OR Apache-2.0 OR LGPL-2.1-or-later | MIT | Main |
| redox_syscall | 0.5.18 | MIT | MIT | Main |
| rustix | 1.1.5 | Apache-2.0 WITH LLVM-exception OR Apache-2.0 OR MIT | MIT | Main |
| rustversion | 1.0.23 | MIT OR Apache-2.0 | MIT | Main |
| scopeguard | 1.2.0 | MIT OR Apache-2.0 | MIT | Main |
| serde | 1.0.229 | MIT OR Apache-2.0 | MIT | Main |
| serde_core | 1.0.229 | MIT OR Apache-2.0 | MIT | Main |
| serde_derive | 1.0.229 | MIT OR Apache-2.0 | MIT | Main |
| serde_json | 1.0.151 | MIT OR Apache-2.0 | MIT | Main |
| serde_spanned | 1.1.3 | MIT OR Apache-2.0 | MIT | Main |
| sha2 | 0.10.9 | MIT OR Apache-2.0 | MIT | Main |
| shlex | 2.0.1 | MIT OR Apache-2.0 | MIT | Main |
| simd-adler32 | 0.3.10 | MIT | MIT | Main |
| simdutf8 | 0.1.5 | MIT OR Apache-2.0 | MIT | Main |
| smallvec | 1.16.3 | MIT OR Apache-2.0 | MIT | Main |
| smoltcp | 0.12.0 | 0BSD | 0BSD | Main |
| socket2 | 0.6.1 | MIT OR Apache-2.0 | MIT | Main |
| stable_deref_trait | 1.2.1 | MIT OR Apache-2.0 | MIT | Main |
| syn | 2.0.119 | MIT OR Apache-2.0 | MIT | Main |
| syn | 3.0.7 | MIT OR Apache-2.0 | MIT | Main |
| tar | 0.4.46 | MIT OR Apache-2.0 | MIT | Main |
| thiserror | 2.0.21 | MIT OR Apache-2.0 | MIT | Main |
| thiserror-impl | 2.0.21 | MIT OR Apache-2.0 | MIT | Main |
| tiny-keccak | 2.0.2 | CC0-1.0 | CC0-1.0 | Main |
| toml | 1.2.1+spec-1.1.0 | MIT OR Apache-2.0 | MIT | Main |
| toml_datetime | 1.1.3+spec-1.1.0 | MIT OR Apache-2.0 | MIT | Main |
| toml_parser | 1.1.5+spec-1.1.0 | MIT OR Apache-2.0 | MIT | Main |
| toml_writer | 1.2.0+spec-1.1.0 | MIT OR Apache-2.0 | MIT | Main |
| typed-path | 0.13.0 | MIT OR Apache-2.0 | MIT | Main |
| typenum | 1.20.1 | MIT OR Apache-2.0 | MIT | Main |
| unicode-ident | 1.0.26 | (MIT OR Apache-2.0) AND Unicode-3.0 | MIT AND Unicode-3.0 | Main |
| vcpkg | 0.2.15 | MIT/Apache-2.0 | MIT | Main |
| version_check | 0.9.5 | MIT/Apache-2.0 | MIT | Main |
| wasi | 0.11.1+wasi-snapshot-preview1 | Apache-2.0 WITH LLVM-exception OR Apache-2.0 OR MIT | MIT | Main |
| wasip2 | 1.0.4+wasi-0.2.12 | Apache-2.0 WITH LLVM-exception OR Apache-2.0 OR MIT | MIT | Main |
| wasm-bindgen | 0.2.130 | MIT OR Apache-2.0 | MIT | Main |
| wasm-bindgen-macro | 0.2.130 | MIT OR Apache-2.0 | MIT | Main |
| wasm-bindgen-macro-support | 0.2.130 | MIT OR Apache-2.0 | MIT | Main |
| wasm-bindgen-shared | 0.2.130 | MIT OR Apache-2.0 | MIT | Main |
| wayland-backend | 0.3.17 | MIT | MIT | Main |
| wayland-protocols | 0.32.13 | MIT | MIT | Main |
| wayland-scanner | 0.31.11 | MIT | MIT | Main |
| wayland-server | 0.31.14 | MIT | MIT | Main |
| wayland-sys | 0.31.11 | MIT | MIT | Main |
| windows-link | 0.2.1 | MIT OR Apache-2.0 | MIT | Main |
| windows-sys | 0.60.2 | MIT OR Apache-2.0 | MIT | Main |
| windows-sys | 0.61.2 | MIT OR Apache-2.0 | MIT | Main |
| windows-targets | 0.53.5 | MIT OR Apache-2.0 | MIT | Main |
| windows_aarch64_gnullvm | 0.53.1 | MIT OR Apache-2.0 | MIT | Main |
| windows_aarch64_msvc | 0.53.1 | MIT OR Apache-2.0 | MIT | Main |
| windows_i686_gnu | 0.53.1 | MIT OR Apache-2.0 | MIT | Main |
| windows_i686_gnullvm | 0.53.1 | MIT OR Apache-2.0 | MIT | Main |
| windows_i686_msvc | 0.53.1 | MIT OR Apache-2.0 | MIT | Main |
| windows_x86_64_gnu | 0.53.1 | MIT OR Apache-2.0 | MIT | Main |
| windows_x86_64_gnullvm | 0.53.1 | MIT OR Apache-2.0 | MIT | Main |
| windows_x86_64_msvc | 0.53.1 | MIT OR Apache-2.0 | MIT | Main |
| winnow | 1.0.5 | MIT | MIT | Main |
| wit-bindgen | 0.57.1 | Apache-2.0 WITH LLVM-exception OR Apache-2.0 OR MIT | MIT | Main |
| x11rb | 0.13.2 | MIT OR Apache-2.0 | MIT | Main |
| x11rb-protocol | 0.13.2 | MIT OR Apache-2.0 | MIT | Main |
| xim | 0.5.0 | MIT | MIT | Main |
| xim-ctext | 0.4.1 | MIT | MIT | Main |
| xim-parser | 0.2.2 | MIT | MIT | Main |
| zerocopy | 0.8.63 | BSD-2-Clause OR Apache-2.0 OR MIT | MIT | Main |
| zerocopy-derive | 0.8.63 | BSD-2-Clause OR Apache-2.0 OR MIT | MIT | Main |
| zeroize | 1.9.1 | Apache-2.0 OR MIT | MIT | Main |
| zeroize_derive | 1.5.0 | Apache-2.0 OR MIT | MIT | Main |
| zip | 9.5.1 | MIT | MIT | Main |
| zmij | 1.0.23 | MIT | MIT | Main |
| zstd-sys | 2.2.0+zstd.1.6.0 | BSD-3-Clause AND BSD-2-Clause | BSD-3-Clause AND BSD-2-Clause | Main |

Auxiliary lockfiles: none.

<!-- END GENERATED RUST DEPENDENCIES -->
