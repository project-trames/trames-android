// SPDX-License-Identifier: GPL-3.0-or-later
//! Explicit CPU acceptance; never part of instruction admission/execution.
use super::*;
pub(super) fn run() -> Result<(), String> {
    let words = [
        0x00000000u32,
        0x00000020u32,
        0x00ffffffu32,
        0x01000000u32,
        0x01ffffffu32,
        0x02000000u32,
        0x02ffffffu32,
        0x03000000u32,
        0x03ffffffu32,
        0x04000000u32,
        0x04000020u32,
        0x04002020u32,
        0x04004020u32,
        0x04006020u32,
        0x0400c020u32,
        0x0400e020u32,
        0x04010020u32,
        0x04012020u32,
        0x04030020u32,
        0x04080020u32,
        0x04082020u32,
        0x04090020u32,
        0x04092020u32,
        0x040a0020u32,
        0x040a2020u32,
        0x040b0020u32,
        0x040b2020u32,
        0x040c0020u32,
        0x040d0020u32,
        0x04100020u32,
        0x04102020u32,
        0x04108020u32,
        0x04118020u32,
        0x04120020u32,
        0x04130020u32,
        0x04138020u32,
        0x04148020u32,
        0x04158020u32,
        0x0416a020u32,
        0x04178020u32,
        0x0417a020u32,
        0x04180020u32,
        0x04182020u32,
        0x0418a020u32,
        0x04190020u32,
        0x04192020u32,
        0x0419a020u32,
        0x041a0020u32,
        0x041a2020u32,
        0x041aa020u32,
        0x041b0020u32,
        0x041ba020u32,
        0x041ea020u32,
        0x04201020u32,
        0x04201420u32,
        0x04201820u32,
        0x04201c20u32,
        0x04203820u32,
        0x04203c20u32,
        0x04204020u32,
        0x04205020u32,
        0x04205820u32,
        0x04206420u32,
        0x04207020u32,
        0x04207420u32,
        0x0420a020u32,
        0x0420e020u32,
        0x0420f020u32,
        0x0420f420u32,
        0x0420f820u32,
        0x0420fc20u32,
        0x04283420u32,
        0x0430e020u32,
        0x0430e420u32,
        0x04448020u32,
        0x04468020u32,
        0x04478020u32,
        0x044c8020u32,
        0x044d8020u32,
        0x044f8020u32,
        0x0450a020u32,
        0x0451a020u32,
        0x045ca020u32,
        0x045da020u32,
        0x04603820u32,
        0x04603c20u32,
        0x04605020u32,
        0x04605820u32,
        0x0460b020u32,
        0x0460b820u32,
        0x0460c020u32,
        0x0460c420u32,
        0x0460c820u32,
        0x0460cc20u32,
        0x0460e020u32,
        0x04613020u32,
        0x0470c020u32,
        0x0470c420u32,
        0x0492a020u32,
        0x0493a020u32,
        0x04940020u32,
        0x04950020u32,
        0x04960020u32,
        0x04970020u32,
        0x04a03c20u32,
        0x04ffffffu32,
        0x05000000u32,
        0x05ffffffu32,
        0x06000000u32,
        0x06ffffffu32,
        0x07000000u32,
        0x07ffffffu32,
        0x55000000u32,
        0x55ffffffu32,
        0x56000000u32,
        0x56ffffffu32,
        0x57000000u32,
        0x57ffffffu32,
        0x76000000u32,
        0x76ffffffu32,
        0x77000000u32,
        0x77ffffffu32,
        0x80000000u32,
        0x80ffffffu32,
        0x81000000u32,
        0x81ffffffu32,
        0xf6000000u32,
        0xf6ffffffu32,
        0xf7000000u32,
        0xf7ffffffu32,
    ];
    for word in words {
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
            let mut b = a.clone();
            let mut state = trames_execution::Aarch64State {
                pc: 0x1000,
                sp: 0x2000,
                nzcv: 0xb0000000,
                fpsr: 0x10,
                tpidr_el0: 123,
                tpidr2_el0: 456,
                vectors: [u128::MAX / 3; 32],
                ..Default::default()
            };
            state.registers = std::array::from_fn(|r| (r as u64).wrapping_mul(0x123456789abcdef));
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
                        return Err(format!(
                            "no-fallback encoding {word:x}/{budget}: {x:?}/{y:?}"
                        ));
                    }
                    if !matches!(x, SliceOutcome::Yield { .. }) {
                        if !matches!(x,SliceOutcome::Fault(trames_engine::CpuFault::Instruction{pc:0x1008,instruction})if instruction==word)
                        {
                            return Err("unowned instruction executed".into());
                        }
                        ended = true;
                        break;
                    }
                }
                if !ended
                    || e.stats.fallback_instructions != 0
                    || c.decode_stats().instructions != 0
                {
                    return Err("no-fallback encoding entered interpreter or lost progress".into());
                }
                for (i, w) in code.iter().enumerate() {
                    if a.fetch_u32(0x1000 + 4 * i as u64)
                        .map_err(|e| e.to_string())?
                        != *w
                    {
                        return Err("no-fallback encoding changed guest text".into());
                    }
                }
            }
        }
    }
    Ok(())
}
