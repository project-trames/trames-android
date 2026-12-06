# Android execution ownership

`trames-android-core` owns the Android lifecycle, environment catalog and narrow
JNI control boundary. CPU, memory, Linux syscalls, scheduling and PTYs come from
the pinned shared Runtime. There is no JNI crossing per guest instruction.

The `jit` build feature selects package `trames-jit-v2` through the existing
`trames-jit` dependency alias and enables `native-aarch64`. Native emission is
compiled only on AArch64 Linux/Android. The default core build selects
`trames-interpreter` and its graph contains neither JIT nor dynamic native fixups.
Apple/non-native checks retain reference execution; they are not native Android
acceptance.

JIT v2 uses persistent revocable Fastmem aliases, shared VM-owned code caches,
worker-private IBTC and native branch links. Generated backward edges retain
the stop flag checks serviced by the existing Session scheduler. Instruction
proofs survive ordinary syscall/yield re-entry. Unsupported instructions use the
reference CPU through the same guest memory/permission/concurrency boundary.
The compiler does not rewrite guest bytes or use host TLS/x18 as guest TLS.
Detailed ownership, instruction coverage and invalidation rules live in
[Runtime's JIT v2 architecture](../runtime/docs/architecture/jit-v2.md).

Code chunks begin as unpublished RW storage with a single demanded anchor byte.
Published ranges transition once to immutable RX, with BTI where supported.
This allows BTI RX pages to coalesce on Android without making published code
writable or eagerly filling the pool. Guest RAM remains non-executable host data.

The JNI CPU report remains 40 bytes, schema 2. A five-instruction MOV/ADD/STR/LDR/
SVC probe checks exact state and original code bytes. On native builds it requires
five native retired instructions, an actual Fastmem projection and zero fallback.
Flag bit 7 reports native execution; bit 8 reports preservation of the platform
register on Android/Apple AArch64. Statistics are enabled only on the local probe
Engine; normal Session engines use the default-off environment setting.

The retired v1 tuning fields are discarded while reading old environment
profiles. Other settings and unknown-field rejection are retained. Config writes
use the current Runtime schema; the obsolete v1 switches are absent from the UI.
ISA corpus, concurrency and precise fault regressions are maintained once in
Runtime's native/differential suites rather than copied into Android probes.

Signed release packages use `org.trames.android`; validation packages retain the
independent `.validation` suffix and their existing data. See [macOS build](macos.md)
for signing setup and release-UID instrumentation. Full acceptance on a physical
16 KiB host remains separate from 16 KiB ELF/publication geometry checks.

The application control surface owns profile discovery, lifecycle and bounded
terminal byte queues. `env.toml` uses Runtime's manifest; `profile.json` is the
publication marker. Rootfs installation uses an explicit private cache, without
changing process-wide TMPDIR. Runtime and CPU Engines are constructed on their
owning Rust thread. The offline xterm WebView and network browser tabs retain
separate JavaScript interfaces.

Runtime preserves Android AArch64 heap top-byte tags while caching anonymous
Frames. The product probe still reaches a late anonymous mapping through shared
Views and repeated cache hits, covering that storage path in the actual App UID.
