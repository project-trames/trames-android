# JIT Phase 1 paired Runtime — 2026-11-29

Runtime `336f85dd529a9d04df3b7d702f28cb5f6700a53f` is published on main. It supplies the persistent Session,
compact read/write bias TLB, out-of-line slow stubs, exact block aggregates,
dual conditional exits, IBTC, incoming-edge revocation and unified lazy FP scopes.

The CPU startup probe keeps state/output, exact retirement, memory/hardware
counts and zero-generic-fallback checks. Its old `address_reuses` assertion is
removed because bias probes replace that register-held address proof.

Linux validation: 89 unit tests passed (4 existing explicit/manual audits ignored),
158 differential tests passed, strict all-target Clippy passed. Android ARM64
all-target native JIT check and the real Core startup probe pass. Apple default
interpreter: 153 differential tests and strict Clippy passed; iOS interpreter and
project execution/dependency isolation checks pass. Subsequent native-only edits
are excluded from Apple builds and shared Memory source is unchanged.

Same-VM, fixed-vCPU native/old/candidate gzip samples: 919,304-byte input takes
36.412 ms native / 502.647 ms old JIT / 197.127 ms Phase 1 (**5.414x native**).
3,677,216 bytes take 134.797 / 1,860.763 / 740.459 ms (**5.493x**). Outputs and
SHA-256 match; generic interpreter fallback is compiled out. Elapsed time falls
about 60%, but the **1.30x hard gate is still NOT met**. Whole memory matrix:
4 pass, 8 fail; repeated-address and writable shared-View work remains open.

[Runtime validation and raw receipts](https://github.com/project-trames/trames-runtime/blob/336f85dd529a9d04df3b7d702f28cb5f6700a53f/docs/validation/jit-phase1-session-20261129.md).
Phases 2–4 remain on the implementation ledger. No phone, APK, emulator or
Geekbench score was used or produced; this change only pairs the tested Runtime.

Follow-up: Runtime `75934d25` aligns the page-tail proof with the owner's updated
AND/ADD sequence (code commit `42adfc8f`). It retains two flag-preserving
instructions for wide operands and no extras for bytes, without a second live
delta. Linux 91 unit / 158 differential checks and Android AArch64 all-target
check pass; wide operands also cover all NZCV values and short budgets.
[Validation](../../runtime/docs/validation/jit-bias-mask-20261129.md).
