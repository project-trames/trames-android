// SPDX-License-Identifier: GPL-3.0-or-later
//! Explicit CPU acceptance; never part of instruction admission/execution.
use super::*;
pub(super) fn run() -> Result<(), String> {
    let mut words = Vec::new();
    for width in 0..3 {
        for mode in 0..4 {
            for rt in [0, 18, 31] {
                let word = 0x2c400000 | (width << 30) | (mode << 23) | (rt << 10) | (1 << 5) | rt;
                let neighbor = (word & !(31 << 10)) | (((rt + 1) & 31) << 10);
                words.extend([(false, word), (true, neighbor)]);
            }
        }
    }
    for immediate in [0, 63, 64, 127] {
        let word = 0x68400820 | (immediate << 15);
        words.extend([(false, word), (true, word | (2 << 23))]);
    }
    for immediate in [0, 255, 256, 511] {
        for mode in 1..4 {
            let word = 0xf8800020 | (immediate << 12) | (mode << 10);
            words.extend([(false, word), (true, word & !0xc00)]);
        }
    }
    words.extend([(false, 0x08000000), (false, 0x0c00f020)]);
    for (positive, word) in words {
        for budget in [1, 64] {
            let code = [0xb1000529u32, 0x1e622820, word, 0xd4000001];
            let mut a = Memory::default();
            a.map(0x1000, PAGE_SIZE, Permissions::RW)
                .map_err(|e| e.to_string())?;
            for (i, w) in code.iter().enumerate() {
                a.write_array(0x1000 + 4 * i as u64, w.to_le_bytes())
                    .map_err(|e| e.to_string())?;
            }
            a.protect(0x1000, PAGE_SIZE, Permissions::RX)
                .map_err(|e| e.to_string())?;
            a.map(0x10000, PAGE_SIZE, Permissions::RW)
                .map_err(|e| e.to_string())?;
            a.write(0x10000, &vec![0x85; PAGE_SIZE as usize])
                .map_err(|e| e.to_string())?;
            let mut b = a.clone();
            let mut state = trames_execution::Aarch64State {
                pc: 0x1000,
                sp: 0x10800,
                nzcv: 0xb0000000,
                fpsr: 0x10,
                tpidr_el0: 123,
                tpidr2_el0: 456,
                vectors: [u128::MAX / 3; 32],
                ..Default::default()
            };
            state.registers = std::array::from_fn(|r| (r as u64).wrapping_mul(0x123456789abcdef));
            state.registers[1] = 0x10800;
            let mut c = Cpu::new(0, 0);
            let mut r = trames_interpreter::Cpu::new(0, 0);
            let mut e = <Cpu as Backend>::Engine::default();
            for _ in 0..3 {
                c.restore_architectural_state(&state);
                r.restore_architectural_state(&state);
                let mut ended = false;
                for _ in 0..8 {
                    let x = c.run(&mut e, &mut a, budget);
                    let y = r.run_slice(&mut b, budget);
                    if format!("{x:?}") != format!("{y:?}")
                        || c.architectural_state() != r.architectural_state()
                        || c.fault_retired() != r.fault_retired()
                    {
                        return Err(format!("memory encoding {word:x}/{budget}: {x:?}/{y:?}"));
                    }
                    if !matches!(x, SliceOutcome::Yield { .. }) {
                        if positive {
                            if !matches!(x, SliceOutcome::Syscall { .. }) {
                                return Err("allocated memory neighbor faulted".into());
                            }
                        } else if !matches!(x,SliceOutcome::Fault(trames_engine::CpuFault::Instruction{pc:0x1008,instruction})if instruction==word)
                        {
                            return Err("rejected memory instruction executed".into());
                        }
                        ended = true;
                        break;
                    }
                }
                if !ended
                    || e.stats.fallback_instructions != 0
                    || c.decode_stats().instructions != 0
                {
                    return Err("memory encoding entered interpreter or lost progress".into());
                }
                for (i, w) in code.iter().enumerate() {
                    if a.fetch_u32(0x1000 + 4 * i as u64)
                        .map_err(|e| e.to_string())?
                        != *w
                    {
                        return Err("memory encoding changed guest text".into());
                    }
                }
            }
        }
    }
    Ok(())
}
