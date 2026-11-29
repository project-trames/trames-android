// SPDX-License-Identifier: GPL-3.0-or-later
//! Uses the product control/PTY boundary on a disposable host fixture. Never
//! accesses a phone or an existing application environment.
use serde_json::{json, Value};
use std::{
    ffi::{c_char, CStr, CString},
    fs,
    path::PathBuf,
    time::{Duration, Instant, SystemTime, UNIX_EPOCH},
};
extern "C" {
    fn trames_android_request(request: *const c_char) -> *mut c_char;
    fn trames_android_string_free(string: *mut c_char);
    fn trames_android_input(
        id: *const c_char,
        terminal: u64,
        bytes: *const u8,
        len: usize,
    ) -> usize;
    fn trames_android_read(id: *const c_char, terminal: u64, bytes: *mut u8, len: usize) -> usize;
}
fn request(value: Value) -> Value {
    let text = CString::new(value.to_string()).unwrap();
    // SAFETY: NUL-terminated request lives through the call; its returned string
    // is read then freed exactly once through the matching product boundary.
    let result = unsafe {
        let p = trames_android_request(text.as_ptr());
        assert!(!p.is_null());
        let s = CStr::from_ptr(p).to_string_lossy().into_owned();
        trames_android_string_free(p);
        s
    };
    let response: Value = serde_json::from_str(&result).unwrap();
    assert_eq!(response["ok"], true, "{response}");
    response["value"].clone()
}
struct Fixture {
    id: String,
    path: PathBuf,
}
impl Drop for Fixture {
    fn drop(&mut self) {
        request(json!({"action":"stop","id":self.id}));
        request(json!({"action":"delete","id":self.id}));
        fs::remove_dir_all(&self.path).unwrap();
    }
}
fn main() {
    #[cfg(feature = "jit")]
    if !trames_jit::NATIVE_COMPILED {
        eprintln!(
            "This application comparison requires the actual native JIT; use AArch64 Linux/Android"
        );
        std::process::exit(2);
    }
    // Retain the product library containing the C control symbols; this does
    // not execute the probe or add a per-instruction bridge.
    std::hint::black_box(
        trames_android_core::probe as fn() -> Result<trames_android_core::Probe, String>,
    );
    let args: Vec<_> = std::env::args().collect();
    assert_eq!(args.len(), 3, "ARCHIVE SHA256");
    let path = std::env::temp_dir().join(format!(
        "trames-host-cost-{}-{}",
        std::process::id(),
        SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap()
            .as_nanos()
    ));
    fs::create_dir(&path).unwrap();
    eprintln!("fixture: {}", path.display());
    request(
        json!({"action":"initialize","root":path.join("environments"),"cache":path.join("cache")}),
    );
    let id=request(json!({"action":"create","name":"Host cost fixture","distribution":"custom","archive":args[1],"sha256":args[2]}))["id"].as_str().unwrap().to_owned();
    let fixture = Fixture { id, path };
    // Cold benchmark-only ablation through the product's real manifest flags.
    // No environment override or extra branch is added to guest execution.
    if let Ok(flags) = std::env::var("TRAMES_HOST_COST_FLAGS") {
        let path = fixture
            .path
            .join("environments/environments")
            .join(&fixture.id)
            .join("env.toml");
        let mut config =
            trames_distro::environment::Manifest::parse(&fs::read_to_string(&path).unwrap())
                .unwrap();
        config.flags = serde_json::from_str(&flags).unwrap();
        fs::write(path, trames_distro::environment::encode(&config).unwrap()).unwrap();
    }
    let terminal = request(json!({"action":"open","id":fixture.id}))["terminal"]
        .as_u64()
        .unwrap();
    let id = CString::new(fixture.id.as_str()).unwrap();
    let command="for copies in 1 4; do : >/tmp/host-cost-input; i=0; while [ $i -lt $copies ]; do cat /bin/busybox >>/tmp/host-cost-input; i=$((i+1)); done; echo CASE-$copies; for sample in 0 1 2 3; do /usr/local/bin/host-cost-timer /tmp/host-cost.gz /bin/busybox gzip -n -c /tmp/host-cost-input || break; done; sha256sum /tmp/host-cost.gz; wc -c /tmp/host-cost-input /tmp/host-cost.gz; done; printf '\\nHOST_COST_DONE\\n'\n";
    let input = command.as_bytes();
    let mut sent = 0;
    let mut output = Vec::new();
    let end = Instant::now() + Duration::from_secs(600);
    while Instant::now() < end {
        if sent < input.len() {
            // SAFETY: original id and the unsent byte span live through the call.
            sent += unsafe {
                trames_android_input(
                    id.as_ptr(),
                    terminal,
                    input[sent..].as_ptr(),
                    input.len() - sent,
                )
            };
        }
        let mut bytes = [0u8; 65536];
        // SAFETY: original id and the complete writable destination are live.
        let count =
            unsafe { trames_android_read(id.as_ptr(), terminal, bytes.as_mut_ptr(), bytes.len()) };
        output.extend_from_slice(&bytes[..count]);
        if String::from_utf8_lossy(&output).contains("\nHOST_COST_DONE\r\n") {
            break;
        }
        std::thread::sleep(Duration::from_millis(2));
    }
    let transcript = String::from_utf8(output).unwrap();
    println!(
        "{}",
        json!({"backend":if cfg!(feature="jit") {"jit"}else{"interpreter"},"transcript":transcript})
    );
    assert!(
        transcript.contains("\nHOST_COST_DONE\r\n"),
        "guest timed out"
    );
    request(json!({"action":"close","id":fixture.id,"terminal":terminal}));
}
