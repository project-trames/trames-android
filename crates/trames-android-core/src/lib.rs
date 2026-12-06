// SPDX-License-Identifier: GPL-3.0-or-later
//! Android lifecycle/JNI boundary. The selected CPU and all guest semantics live
//! in Runtime; ordinary guest execution makes no JNI calls.
#![recursion_limit = "512"]
mod application;
use trames_engine::{Cpu as Backend, SliceOutcome};
use trames_execution::Registers;
use trames_memory::{Memory, Permissions, PAGE_SIZE};
#[cfg(feature = "jit")]
type Cpu = trames_jit::Cpu;
#[cfg(not(feature = "jit"))]
type Cpu = trames_interpreter::Cpu;

#[repr(C)]
#[derive(Default, Debug)]
pub struct Probe {
    pub schema: u32,
    pub flags: u32,
    pub instructions: u64,
    pub host_page_size: u64,
    pub guest_page_size: u64,
    pub native_instructions: u64,
}
const _: () = assert!(std::mem::size_of::<Probe>() == 40);
const _: () = assert!(std::mem::align_of::<Probe>() == 8);

fn platform_register() -> u64 {
    #[cfg(all(
        target_arch = "aarch64",
        any(target_os = "android", target_vendor = "apple")
    ))]
    {
        let value;
        // SAFETY: read the live platform register without changing it.
        unsafe {
            std::arch::asm!("mov {}, x18", out(reg) value, options(nomem, nostack, preserves_flags));
        }
        value
    }
    #[cfg(not(all(
        target_arch = "aarch64",
        any(target_os = "android", target_vendor = "apple")
    )))]
    {
        0
    }
}

/// A small real App-UID CPU/fastmem probe. Full ISA/state regressions belong to
/// Runtime's shared native and differential suites rather than a second decoder.
pub fn probe() -> Result<Probe, String> {
    parallel_anonymous_probe()?;
    let mut memory = Memory::default();
    memory
        .map(0x10000, 16384, Permissions::RW)
        .map_err(|e| e.to_string())?;
    memory
        .map(0x20000, 16384, Permissions::RW)
        .map_err(|e| e.to_string())?;
    let words = [
        0xd2800500u32,
        0x91000800,
        0xf9000020,
        0xf9400022,
        0xd4000001,
    ];
    for (i, word) in words.iter().enumerate() {
        memory
            .write_array(0x10000 + i as u64 * 4, word.to_le_bytes())
            .map_err(|e| e.to_string())?;
    }
    memory
        .protect(0x10000, 16384, Permissions::RX)
        .map_err(|e| e.to_string())?;
    let mut cpu = Cpu::new(0x10000, 0x23ff0);
    cpu.set_x(1, 0x20000);
    let mut engine = <Cpu as Backend>::Engine::default();
    #[cfg(feature = "jit")]
    engine.set_statistics(true); // This local probe only; Sessions use env defaults.
    #[cfg(feature = "jit")]
    let compiled = trames_jit::NATIVE_COMPILED;
    #[cfg(not(feature = "jit"))]
    let compiled = false;
    let before = platform_register();
    #[cfg(feature = "jit")]
    let outcome = if compiled {
        let mut registry = trames_memory::parallel::Registry::default();
        Cpu::prepare_hardware_memory(&mut memory, &mut registry).map_err(|e| e.to_string())?;
        let mut view = memory
            .parallel_view(&mut registry)
            .ok_or("parallel View unavailable")?;
        Cpu::prepare_hardware_view(&mut view);
        let outcome = cpu.run_cooperative(&mut engine, &mut view, 64);
        if engine.stats.native_instructions != 5
            || engine.stats.fastmem_projections == 0
            || engine.stats.fallback_instructions != 0
        {
            return Err(format!("native probe: {outcome:?}, {:?}", engine.stats));
        }
        outcome
    } else {
        cpu.run(&mut engine, &mut memory, 64)
    };
    #[cfg(not(feature = "jit"))]
    let outcome = cpu.run(&mut engine, &mut memory, 64);
    let after = platform_register();
    if before != after
        || !matches!(outcome, SliceOutcome::Syscall { instructions: 5 })
        || cpu.x(0) != 42
        || cpu.x(2) != 42
        || cpu.pc() != 0x10014
    {
        return Err(format!(
            "CPU probe: {outcome:?}, x18 preserved={}",
            before == after
        ));
    }
    for (i, word) in words.iter().enumerate() {
        if memory
            .fetch_u32(0x10000 + i as u64 * 4)
            .map_err(|e| e.to_string())?
            != *word
        {
            return Err("guest executable bytes changed".into());
        }
    }
    let page = unsafe { libc::sysconf(libc::_SC_PAGESIZE) };
    if page <= 0 {
        return Err("host page size unavailable".into());
    }
    Ok(Probe {
        schema: 2,
        flags: 1
            | if compiled { 128 } else { 0 }
            | if cfg!(all(
                target_arch = "aarch64",
                any(target_os = "android", target_vendor = "apple")
            )) {
                256
            } else {
                0
            },
        instructions: 5,
        host_page_size: page as u64,
        guest_page_size: PAGE_SIZE,
        native_instructions: if compiled { 5 } else { 0 },
    })
}

fn parallel_anonymous_probe() -> Result<(), String> {
    use trames_memory::CpuMemory;
    let mut memory = Memory::default();
    let mut registry = trames_memory::parallel::Registry::default();
    let mut view = memory.parallel_view(&mut registry).ok_or("parallel view")?;
    memory
        .map_anonymous_live(0x200000, PAGE_SIZE)
        .map_err(|e| e.to_string())?;
    view.write_array(0x200000, 73u64.to_le_bytes())
        .map_err(|e| e.to_string())?;
    let peer = view.clone();
    for _ in 0..2 {
        if view.read_array::<8>(0x200000).map_err(|e| e.to_string())? != 73u64.to_le_bytes()
            || peer.read_array::<8>(0x200000).map_err(|e| e.to_string())? != 73u64.to_le_bytes()
        {
            return Err("anonymous view lost tagged frame identity".into());
        }
    }
    drop(peer);
    drop(view);
    memory.commit_parallel().map_err(|e| e.to_string())?;
    if memory
        .read_array::<8>(0x200000)
        .map_err(|e| e.to_string())?
        != 73u64.to_le_bytes()
    {
        return Err("anonymous view lost committed bytes".into());
    }
    Ok(())
}

/// # Safety
/// `out` points to a live, aligned writable Probe owned by the caller.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn trames_android_probe(out: *mut Probe) -> i32 {
    if out.is_null() {
        return -1;
    }
    match probe() {
        Ok(report) => {
            unsafe {
                out.write(report);
            }
            0
        }
        Err(error) => {
            eprintln!("Android CPU probe: {error}");
            -2
        }
    }
}
#[cfg(test)]
mod tests {
    #[test]
    fn guest_cpu_probe_keeps_original_instructions_and_exact_exit() {
        let report = super::probe().unwrap();
        assert_eq!(
            (report.schema, report.instructions, report.guest_page_size),
            (2, 5, 4096)
        );
        assert_ne!(report.flags & 1, 0);
    }
}
