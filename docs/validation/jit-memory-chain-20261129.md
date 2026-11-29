# Android 0.2.3: native memory-block links — 2026-11-29

Runtime `9c30800573ec96c605b7456e86622d7ca68738fa`, Android version 0.2.3 / code 5.
Compatible GPR memory blocks now use the existing native link table instead of
returning through Rust at every edge. Both protected page loans and original
checked helpers are supported, with cold ABI/width admission and precise fault
prefixes. No guest executable is rewritten or additional instruction policy,
CPU extension state, global lock or coordinator introduced. The iPad/default
interpreter feature graph remains unchanged.

The [Runtime validation](../../runtime/docs/validation/jit-memory-chain-20261129.md)
freezes the full implementation, safety conditions, negative controls and four-mode
host measurement. Linux passes 61 unit + 158 differential tests; all 8 new
regressions also pass in optimized release. Apple passes 153 differential tests,
and strict JIT Clippy passes on both hosts.

The same real application lifecycle test used by Android CI also passes on the
existing ARM64 Linux VM with the cached pinned rootfs: real shell commands,
multiple PTYs, terminal resize, durable files, pause/resume and stop/reopen. Its
fixture is automatically removed. No phone environment or new VM was created.

Mac Android cross-build, JNI link, validation/test APK assembly and validation
lint pass. Signature and 16 KiB ZIP alignment pass; packaged/unstripped JNI build
IDs match. APK, JNI, source and evidence hashes are frozen in the
[receipt](jit-memory-chain-20261129/receipt.json). ZIP alignment is packaging
acceptance, not a 16 KiB physical-device execution claim.

The preceding [Navigation profile](geekbench-navigation-20261129.md) is from the
phone's unchanged 0.2.2 build. The owner stopped that attempt at single-core Photo
Library; File Compression, Navigation, HTML5 Browser and PDF Renderer had advanced.
There is no completed Geekbench score. Debian was stopped/restored to 2 CPU /
512 MiB and temporary screen settings restored before the phone disconnected.
**0.2.3 has not been installed or tested on the phone.**

The four-mode host microbenchmark improves guarded helper execution about 2.89x,
private alias execution about 4.07x, and the multi-View readonly admission class
about 1.10x. The last class retains writable byte guards and repeated alias-export
misses. These tiny-loop results must not be presented as phone/Geekbench speedups.
Frozen capability/TLS queries and writable accesses in multi-View epochs remain
measured follow-ups after real-device comparison is possible.

The separate STXR correction and notice-input refresh are already accepted by
[Runtime CI](https://github.com/project-trames/trames-runtime/actions/runs/46230561124),
[Runtime notices](https://github.com/project-trames/trames-runtime/actions/runs/46230760869)
and all three jobs of [Android CI](https://github.com/project-trames/trames-android/actions/runs/46230604366).
Those runs validate their recorded prior commits, not this new implementation.
