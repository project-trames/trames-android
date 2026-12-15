// SPDX-License-Identifier: GPL-3.0-or-later
//! Android application ownership. Guest execution and terminal resources stay in
//! the shared Session/PTY implementation; JNI exchanges only control and bytes.
use super::Cpu;
use serde::Serialize;
use serde_json::{json, Value};
use std::{
    collections::{BTreeMap, VecDeque},
    ffi::{c_char, CStr, CString},
    fs, io,
    path::{Path, PathBuf},
    sync::{
        atomic::{AtomicBool, AtomicU64, Ordering},
        Arc, Mutex, OnceLock,
    },
};
use trames_distro::{
    environment,
    terminals::{Channel, NativeTerminals, QUEUE_LIMIT},
};
use trames_engine::Cpu as _;
use trames_linux::{GuestOutput, HostState, OutputFd};
use trames_shared::Readiness;
use trames_vfs::{ConsoleCallbacks, ConsoleIo, Errno, Vfs, AT_FDCWD};

type Result<T> = std::result::Result<T, Box<dyn std::error::Error>>;
static APP: OnceLock<App> = OnceLock::new();

#[derive(Clone, Serialize)]
struct Profile {
    id: String,
    name: String,
    distribution: String,
    cpus: usize,
    // The existing JSON field remains numeric. Zero round-trips "auto".
    memory_mib: usize,
    shell: String,
    cwd: String,
    sha256: String,
    #[serde(skip)]
    config: environment::Manifest,
}
struct Live {
    next_terminal: AtomicU64,
    output_revision: AtomicU64,
    cancelled: AtomicBool,
    paused: AtomicBool,
    channels: Mutex<BTreeMap<u64, Channel>>,
    phase: Mutex<(String, Option<String>)>,
    readiness: Arc<Readiness>,
    network: OnceLock<trames_net::Network>,
    wake: OnceLock<Arc<trames_linux::HostWake>>,
    thread: Mutex<Option<std::thread::JoinHandle<()>>>,
}
impl Live {
    fn new() -> Self {
        Self {
            next_terminal: AtomicU64::new(1),
            output_revision: AtomicU64::new(0),
            cancelled: AtomicBool::new(false),
            paused: AtomicBool::new(false),
            channels: Mutex::new(BTreeMap::new()),
            phase: Mutex::new(("starting".into(), None)),
            readiness: Arc::default(),
            network: OnceLock::new(),
            wake: OnceLock::new(),
            thread: Mutex::new(None),
        }
    }
    fn notify(&self) {
        self.readiness.notify_locked();
        if let Some(wake) = self.wake.get() {
            wake.notify();
        }
    }
    fn active(&self) -> bool {
        matches!(
            self.phase.lock().unwrap().0.as_str(),
            "starting" | "running" | "stopping"
        )
    }
    fn input(&self, terminal: u64, bytes: &[u8]) -> usize {
        let mut channels = self.channels.lock().unwrap();
        let Some(channel) = channels.get_mut(&terminal) else {
            return 0;
        };
        if !matches!(channel.phase, "starting" | "running") {
            return 0;
        }
        let count = bytes.len().min(QUEUE_LIMIT - channel.input.len());
        channel.input.extend(&bytes[..count]);
        drop(channels);
        self.notify();
        count
    }
    fn read(&self, terminal: u64, bytes: &mut [u8]) -> usize {
        let mut channels = self.channels.lock().unwrap();
        let Some(channel) = channels.get_mut(&terminal) else {
            return 0;
        };
        let count = channel.output.len().min(bytes.len());
        for byte in &mut bytes[..count] {
            *byte = channel.output.pop_front().unwrap();
        }
        drop(channels);
        if count != 0 {
            self.output_revision.fetch_add(1, Ordering::Relaxed);
            self.notify();
        }
        count
    }
}
struct App {
    root: PathBuf,
    cache: PathBuf,
    sessions: Mutex<BTreeMap<String, Arc<Live>>>,
    paused: AtomicBool,
    // Cold profile/store mutation only; execution and terminal I/O never take it.
    catalog: Mutex<()>,
}
impl App {
    fn new(root: PathBuf, cache: PathBuf) -> Result<Self> {
        fs::create_dir_all(root.join("environments"))?;
        fs::create_dir_all(&cache)?;
        Ok(Self {
            root,
            cache,
            sessions: Mutex::default(),
            paused: AtomicBool::new(false),
            catalog: Mutex::new(()),
        })
    }
    fn directory(&self, id: &str) -> Result<PathBuf> {
        if id.len() != 36 || !id.bytes().all(|b| b.is_ascii_hexdigit() || b == b'-') {
            return Err("Invalid environment identity".into());
        }
        Ok(self.root.join("environments").join(id))
    }
    fn profile(&self, id: &str) -> Result<Profile> {
        let directory = self.directory(id)?;
        let marker: Value = serde_json::from_slice(&fs::read(directory.join("profile.json"))?)?;
        let config = parse_manifest(&fs::read_to_string(directory.join("env.toml"))?)?;
        if marker["id"] != id || config.environment.uuid != id {
            return Err("Environment identity mismatch".into());
        }
        Ok(Profile {
            id: id.into(),
            name: config.environment.name.clone(),
            distribution: config.image.distribution.clone(),
            sha256: config.image.sha256.clone(),
            cpus: config.resources.cpus.resolve(
                std::thread::available_parallelism()
                    .map(usize::from)
                    .unwrap_or(1)
                    .min(32),
            )?,
            memory_mib: environment::memory_mib(
                config
                    .resources
                    .memory_limit
                    .as_deref()
                    .unwrap_or(&config.resources.memory),
            )?
            .unwrap_or(0) as usize,
            shell: config.session.shell.first().cloned().unwrap_or_default(),
            cwd: config.session.cwd.clone(),
            config,
        })
    }
    fn live(&self, id: &str) -> Result<Arc<Live>> {
        self.sessions
            .lock()
            .unwrap()
            .get(id)
            .cloned()
            .ok_or_else(|| "Environment is not running".into())
    }
    fn idle(&self, id: &str) -> Result<()> {
        if self
            .sessions
            .lock()
            .unwrap()
            .get(id)
            .is_some_and(|s| s.active())
        {
            return Err("Stop the environment before changing its files or configuration".into());
        }
        Ok(())
    }
    fn list(&self) -> Result<Value> {
        let mut profiles = Vec::new();
        for entry in fs::read_dir(self.root.join("environments"))? {
            let entry = entry?;
            if !entry.path().join("profile.json").is_file() {
                continue;
            }
            let p = self.profile(&entry.file_name().to_string_lossy())?;
            let phase = self
                .sessions
                .lock()
                .unwrap()
                .get(&p.id)
                .map(|s| s.phase.lock().unwrap().0.clone())
                .unwrap_or("stopped".into());
            let network = p.config.network.mode;
            let mut value = serde_json::to_value(p)?;
            value["network"] = json!(network);
            value["phase"] = json!(phase);
            profiles.push(value);
        }
        profiles.sort_by(|a, b| a["name"].as_str().cmp(&b["name"].as_str()));
        Ok(json!({"environments":profiles}))
    }
    fn save(&self, directory: &Path, profile: &Profile) -> Result<()> {
        let mut config = profile.config.clone();
        config.environment.name = profile.name.clone();
        config.environment.uuid = profile.id.clone();
        config.image.distribution = profile.distribution.clone();
        config.image.sha256 = profile.sha256.clone();
        config.resources.cpus = environment::CpuCount::Count(profile.cpus);
        if profile.memory_mib == 0 {
            config.resources.memory = "auto".into();
            config.resources.memory_limit = None;
        } else {
            config.resources.memory = format!("{}MiB", profile.memory_mib);
            config.resources.memory_limit = Some(config.resources.memory.clone());
        }
        config.session.shell = if profile.shell.is_empty() {
            Vec::new()
        } else {
            vec![profile.shell.clone(), "-l".into()]
        };
        config.session.cwd = profile.cwd.clone();
        Self::persist(directory, &config)
    }
    fn persist(directory: &Path, config: &environment::Manifest) -> Result<()> {
        config.validate()?;
        let android = config.image.distribution == "android";
        if android != (config.environment.kind == trames_distro::boot::Target::Android)
            || android != (config.boot.mode == environment::Init::Android)
        {
            return Err("Boot type does not match the environment".into());
        }
        if config.network.mode == environment::NetworkMode::Bridge {
            return Err("Bridge networking is unavailable on Android".into());
        }
        let mib = environment::memory_mib(
            config
                .resources
                .memory_limit
                .as_deref()
                .unwrap_or(&config.resources.memory),
        )?;
        memory_limits(usize::try_from(mib.unwrap_or(0))?)?;
        if config.resources.cpus.resolve(32)? > 32 {
            return Err("CPU count must be all or 1–32".into());
        }
        let pending = directory.join("env.pending");
        fs::write(&pending, environment::encode(&config)?)?;
        fs::File::open(&pending)?.sync_all()?;
        fs::rename(pending, directory.join("env.toml"))?;
        let pending = directory.join("profile.pending");
        fs::write(&pending, json!({"id":config.environment.uuid}).to_string())?;
        fs::File::open(&pending)?.sync_all()?;
        fs::rename(pending, directory.join("profile.json"))?;
        fs::File::open(directory)?.sync_all()?;
        Ok(())
    }
    fn create(&self, request: &Value) -> Result<Value> {
        // New UUID + create_dir are create-only; importing one unpublished
        // image must not hold the catalog lock against other environments.
        let name = field(request, "name")?.trim();
        if name.is_empty() || name.chars().count() > 80 {
            return Err("Enter an environment name (1–80 characters)".into());
        }
        let distribution = field(request, "distribution")?;
        if !matches!(distribution, "alpine" | "debian" | "custom" | "android") {
            return Err("Unknown distribution".into());
        }
        let id = environment::uuid()?;
        let directory = self.directory(&id)?;
        fs::create_dir(&directory)?;
        let result = (|| {
            let mut vfs = Vfs::open_disk(directory.join("fs"), Default::default())?;
            let expected = request
                .get("sha256")
                .and_then(Value::as_str)
                .filter(|s| !s.is_empty());
            let source = Path::new(field(request, "archive")?);
            let sha256 = vfs.populate_staged(|vfs| {
                if distribution == "android"
                    && trames_distro::android_package::plan(source)?.is_some()
                {
                    return trames_distro::android_package::install(
                        source,
                        &self.cache.join("android-images"),
                        vfs,
                        expected,
                    );
                }
                trames_distro::rootfs::install_in(source, vfs, expected, &self.cache)
            })?;
            if distribution == "android" {
                trames_distro::android::validate_image(&mut vfs)?;
            } else {
                trames_distro::rootfs::validate_command(&mut vfs, &["/bin/sh".into()])?;
            }
            vfs.sync()?;
            let mut config = environment::Manifest::new(distribution);
            config.components.vulkan = environment::Switch::Enabled(false);
            config.components.vaapi = environment::Switch::Enabled(false);
            config.components.thunking = environment::Switch::Enabled(false);
            if let Some(text) = request["toml"].as_str().filter(|s| !s.is_empty()) {
                config = parse_manifest(text)?;
                if config.image.distribution != distribution {
                    return Err("Distribution mismatch".into());
                }
            }
            config.environment.uuid = id.clone();
            config.environment.name = name.into();
            config.image.sha256 = sha256;
            config.boot.mode = if distribution == "android" {
                environment::Init::Android
            } else if request["boot"] == "systemd" {
                environment::Init::Systemd
            } else {
                environment::Init::Shell
            };
            let systemd = config.boot.mode == environment::Init::Systemd;
            if distribution == "debian" {
                let setup = trames_distro::packages::debian_script(
                    request["packages"].as_str().unwrap_or("minimal"),
                    systemd,
                )?;
                if systemd || request["packages"].as_str().is_some_and(|p| p != "minimal") {
                    provision(
                        vfs,
                        setup,
                        managed_image(distribution, &config.image.sha256),
                    )?;
                }
            } else if systemd {
                trames_distro::rootfs::validate_command(
                    &mut vfs,
                    &["/usr/lib/systemd/systemd".into()],
                )?;
            }
            Self::persist(&directory, &config)?;
            Ok(json!({"id":id}))
        })();
        if result.is_err() {
            let _ = fs::remove_dir_all(directory);
        }
        result
    }
    fn open(&self, id: &str) -> Result<Value> {
        let _mutation = self.catalog.lock().unwrap();
        let profile = self.profile(id)?;
        let mut sessions = self.sessions.lock().unwrap();
        let live = if let Some(live) = sessions.get(id).filter(|s| s.active()) {
            if live.cancelled.load(Ordering::Relaxed) {
                return Err("Environment is stopping".into());
            }
            live.clone()
        } else {
            let live = Arc::new(Live::new());
            live.paused
                .store(self.paused.load(Ordering::Acquire), Ordering::Relaxed);
            let copy = live.clone();
            let store = self.directory(id)?.join("fs");
            let thread = std::thread::Builder::new()
                .name(format!("Trames-{}", profile.distribution))
                .spawn(move || {
                    let result = run(&profile, &store, copy.clone());
                    let mut phase = copy.phase.lock().unwrap();
                    *phase = match result {
                        Ok(()) => ("stopped".into(), None),
                        Err(e) if copy.cancelled.load(Ordering::Relaxed) => {
                            ("stopped".into(), Some(e.to_string()))
                        }
                        Err(e) => ("failed".into(), Some(e.to_string())),
                    };
                    let mut channels = copy.channels.lock().unwrap();
                    for channel in channels.values_mut() {
                        channel.phase = if phase.0 == "failed" {
                            "failed"
                        } else {
                            "exited"
                        };
                        channel.error.clone_from(&phase.1);
                    }
                    drop(channels);
                    drop(phase);
                    copy.notify();
                })?;
            *live.thread.lock().unwrap() = Some(thread);
            sessions.insert(id.into(), live.clone());
            live
        };
        let mut channels = live.channels.lock().unwrap();
        if channels.len() >= trames_distro::terminals::LIMIT {
            return Err("Close a terminal before opening another".into());
        }
        let terminal = live.next_terminal.fetch_add(1, Ordering::Relaxed);
        channels.insert(terminal, Channel::default());
        drop(channels);
        drop(sessions);
        live.notify();
        Ok(json!({"terminal":terminal}))
    }
    fn transfer(&self, request: &Value, action: &str) -> Result<Value> {
        use std::io::{Read, Write};
        let _guard = self.catalog.lock().unwrap();
        let id = field(request, "id")?;
        self.idle(id)?;
        self.profile(id)?;
        let mut vfs = Vfs::open_disk(self.directory(id)?.join("fs"), Default::default())?;
        for dir in ["/mnt", "/mnt/Android", "/mnt/Android/Shared"] {
            match vfs.mkdir_at(AT_FDCWD, dir.as_bytes(), 0o755) {
                Ok(()) | Err(Errno(17)) => {}
                Err(e) => return Err(e.into()),
            }
        }
        let dir = vfs.open_at(AT_FDCWD, b"/mnt/Android/Shared", trames_vfs::O_DIRECTORY, 0)?;
        if action == "shared_files" {
            let mut names = Vec::new();
            loop {
                let entries = vfs.getdents(dir, 65536)?;
                if entries.is_empty() {
                    break;
                }
                let mut remaining = entries.as_slice();
                while remaining.len() >= 20 {
                    let size = u16::from_le_bytes([remaining[16], remaining[17]]) as usize;
                    if size < 20 || size > remaining.len() {
                        return Err("Invalid directory entry".into());
                    }
                    if remaining[18] == 8 {
                        let raw = remaining[19..size]
                            .split(|c| *c == 0)
                            .next()
                            .unwrap_or_default();
                        if let Ok(name) = std::str::from_utf8(raw) {
                            names.push(name.to_owned());
                        }
                    }
                    remaining = &remaining[size..];
                }
            }
            names.sort();
            vfs.sync()?;
            return Ok(json!({"files":names}));
        }
        let name = field(request, "name")?;
        if name.is_empty()
            || name == "."
            || name == ".."
            || name.contains('/')
            || name.contains('\0')
        {
            return Err("Invalid filename".into());
        }
        let stage = Path::new(field(request, "stage")?);
        if stage.parent() != self.cache.parent()
            || !stage
                .file_name()
                .and_then(|s| s.to_str())
                .is_some_and(|s| s.starts_with("transfer-"))
        {
            return Err("Invalid transfer file".into());
        }
        if action == "import_file" {
            let mut input = fs::File::open(stage)?;
            let tmp = format!(".transfer-{}", environment::uuid()?);
            let fd = vfs.open_at(dir as i32, tmp.as_bytes(), 0xc1, 0o600)?;
            let result: Result<()> = (|| {
                let mut buf = [0u8; 65536];
                loop {
                    let n = input.read(&mut buf)?;
                    if n == 0 {
                        break;
                    }
                    let mut rest = &buf[..n];
                    while !rest.is_empty() {
                        let written = vfs.write(fd, rest)?;
                        if written == 0 {
                            return Err("Incomplete transfer".into());
                        }
                        rest = &rest[written..];
                    }
                }
                vfs.close(fd)?;
                vfs.rename_at(dir as i32, tmp.as_bytes(), dir as i32, name.as_bytes(), 1)?;
                Ok(())
            })();
            if result.is_err() {
                let _ = vfs.unlink_at(dir as i32, tmp.as_bytes(), false);
            }
            vfs.sync()?;
            result?;
        } else {
            let stat = vfs.stat_at_flags(dir as i32, name.as_bytes(), true)?;
            let mode = u32::from_le_bytes(stat[16..20].try_into()?);
            if mode & 0o170000 != 0o100000 {
                return Err("Not a regular file".into());
            }
            let fd = vfs.open_at(dir as i32, name.as_bytes(), trames_vfs::O_NOFOLLOW, 0)?;
            let mut out = fs::OpenOptions::new()
                .write(true)
                .truncate(true)
                .open(stage)?;
            loop {
                let bytes = vfs.read(fd, 65536)?;
                if bytes.is_empty() {
                    break;
                }
                out.write_all(&bytes)?;
            }
        }
        Ok(json!({}))
    }

    fn request(&self, request: Value) -> Result<Value> {
        match field(&request, "action")? {
            "list" => self.list(),
            "images" => Ok(json!({"images":[
                {"distribution":"alpine","name":"Alpine Linux","version":trames_distro::ALPINE_VERSION,"url":trames_distro::ALPINE_URL,"sha256":trames_distro::ALPINE_SHA256},
                {"distribution":"debian","name":"Debian","version":trames_distro::DEBIAN_VERSION,"url":trames_distro::DEBIAN_URL,"sha256":trames_distro::DEBIAN_SHA256}
            ]})),
            "ports" => {
                let mut ports = std::collections::BTreeSet::new();
                for live in self
                    .sessions
                    .lock()
                    .unwrap()
                    .values()
                    .filter(|l| l.active())
                {
                    if let Some(net) = live.network.get() {
                        for (_, socket) in net.inet_inodes() {
                            if let Some(info) =
                                socket.info().filter(|i| i.kind == 1 && i.state == 10)
                            {
                                if let Some(addr) = info.local {
                                    if addr.port() != 0
                                        && (addr.ip().is_unspecified() || addr.ip().is_loopback())
                                    {
                                        ports.insert(addr.port());
                                    }
                                }
                            }
                        }
                    }
                }
                Ok(json!({"ports":ports}))
            }
            "android_plan" => Ok(
                json!({"images":trames_distro::android_package::plan(Path::new(field(&request,"archive")?))?.map(|p|p.images).unwrap_or_default()}),
            ),
            "parse_config" => Ok(serde_json::to_value(parse_manifest(field(
                &request, "toml",
            )?)?)?),
            "config" => {
                let p = self.profile(field(&request, "id")?)?;
                Ok(json!({"toml":environment::encode(&p.config)?,"document":p.config}))
            }
            "configure" => {
                let _guard = self.catalog.lock().unwrap();
                let id = field(&request, "id")?;
                self.idle(id)?;
                let original = self.profile(id)?;
                let mut config = if let Some(text) = request["toml"].as_str() {
                    parse_manifest(text)?
                } else {
                    serde_json::from_value(request["document"].clone())?
                };
                if config.image.distribution != original.distribution {
                    return Err("Distribution cannot change".into());
                }
                config.environment.uuid = id.into();
                config.image = original.config.image;
                if config.boot.mode == environment::Init::Systemd
                    && original.config.boot.mode != config.boot.mode
                {
                    let mut vfs =
                        Vfs::open_disk(self.directory(id)?.join("fs"), Default::default())?;
                    if original.distribution == "debian" {
                        provision(
                            vfs,
                            trames_distro::packages::debian_script("minimal", true)?,
                            managed_image(&original.distribution, &original.sha256),
                        )?;
                    } else {
                        trames_distro::rootfs::validate_command(
                            &mut vfs,
                            &["/usr/lib/systemd/systemd".into()],
                        )?;
                    }
                }
                Self::persist(&self.directory(id)?, &config)?;
                Ok(json!({}))
            }
            "create" => self.create(&request),
            "open" => self.open(field(&request, "id")?),
            action @ ("shared_files" | "import_file" | "export_file") => {
                self.transfer(&request, action)
            }
            "network" => {
                let _mutation = self.catalog.lock().unwrap();
                let id = field(&request, "id")?;
                self.idle(id)?;
                let mut profile = self.profile(id)?;
                profile.config.network.mode = match field(&request, "mode")? {
                    "host" => environment::NetworkMode::Host,
                    "none" => environment::NetworkMode::None,
                    _ => return Err("Unknown network mode".into()),
                };
                Self::persist(&self.directory(id)?, &profile.config)?;
                Ok(json!({}))
            }
            "update" => {
                let _mutation = self.catalog.lock().unwrap();
                let id = field(&request, "id")?;
                self.idle(id)?;
                let mut p = self.profile(id)?;
                p.name = field(&request, "name")?.trim().into();
                p.cpus = request["cpus"]
                    .as_u64()
                    .filter(|n| (1..=32).contains(n))
                    .ok_or("CPU count must be 1–32")? as usize;
                p.memory_mib = request["memory_mib"]
                    .as_u64()
                    .map(usize::try_from)
                    .transpose()?
                    .ok_or("Memory must be an unsigned MiB count")?;
                p.shell = field(&request, "shell")?.into();
                p.cwd = field(&request, "cwd")?.into();
                if p.name.is_empty()
                    || p.name.chars().count() > 80
                    || (!p.shell.is_empty() && !p.shell.starts_with('/'))
                    || (!p.cwd.is_empty() && !p.cwd.starts_with('/'))
                    || p.shell.contains('\0')
                    || p.cwd.contains('\0')
                {
                    return Err("Use an environment name and absolute shell/directory paths".into());
                }
                self.save(&self.directory(id)?, &p)?;
                Ok(json!({}))
            }
            "delete" => {
                let _mutation = self.catalog.lock().unwrap();
                let id = field(&request, "id")?;
                self.idle(id)?;
                self.profile(id)?;
                fs::remove_dir_all(self.directory(id)?)?;
                self.sessions.lock().unwrap().remove(id);
                Ok(json!({}))
            }
            "stop" => {
                let live = self.live(field(&request, "id")?)?;
                let mut handle = live.thread.lock().unwrap();
                if live.active() {
                    *live.phase.lock().unwrap() = ("stopping".into(), None);
                    live.cancelled.store(true, Ordering::Release);
                    live.notify();
                }
                if let Some(thread) = handle.take() {
                    thread.join().map_err(|_| "Session thread failed")?;
                }
                Ok(json!({}))
            }
            "lifecycle" => {
                let paused = request["paused"].as_bool().ok_or("Missing paused state")?;
                self.paused.store(paused, Ordering::Release);
                for live in self.sessions.lock().unwrap().values() {
                    live.paused.store(paused, Ordering::Release);
                    live.notify();
                }
                Ok(json!({}))
            }
            "status" => {
                let live = self.live(field(&request, "id")?)?;
                let phase = live.phase.lock().unwrap();
                let channels = live.channels.lock().unwrap();
                Ok(
                    json!({"phase":phase.0,"error":phase.1,"paused":live.paused.load(Ordering::Acquire),"terminals":channels.iter().map(|(id,c)|json!({"id":id,"phase":c.phase,"error":c.error})).collect::<Vec<_>>()}),
                )
            }
            "close" | "resize" => {
                let id = field(&request, "id")?;
                let live = self.live(id)?;
                let terminal = request["terminal"].as_u64().ok_or("Missing terminal")?;
                let mut channels = live.channels.lock().unwrap();
                if request["action"] == "close" {
                    channels.remove(&terminal);
                } else {
                    let rows = request["rows"]
                        .as_u64()
                        .filter(|n| (1..=65535).contains(n))
                        .ok_or("Invalid rows")? as u16;
                    let columns = request["columns"]
                        .as_u64()
                        .filter(|n| (1..=65535).contains(n))
                        .ok_or("Invalid columns")? as u16;
                    channels
                        .get_mut(&terminal)
                        .ok_or("Terminal is closed")?
                        .size = Some((rows, columns));
                }
                drop(channels);
                live.notify();
                Ok(json!({}))
            }
            _ => Err("Unknown application request".into()),
        }
    }
}
fn field<'a>(v: &'a Value, key: &str) -> Result<&'a str> {
    v[key]
        .as_str()
        .ok_or_else(|| format!("Missing {key}").into())
}
const HOST_RESOLVER: &[u8] = b"nameserver 169.254.0.53\n";
const LEGACY_RESOLVER: &[u8] = b"nameserver 1.1.1.1\nnameserver 8.8.8.8\n";
const DEBIAN_IMAGE_RESOLVER: &[u8] = b"# https://1.1.1.1 (privacy-focused, highly-available DNS service)\nnameserver 1.1.1.1\nnameserver 1.0.0.1\n";
fn managed_image(distribution: &str, sha256: &str) -> bool {
    match distribution {
        "debian" => sha256 == trames_distro::DEBIAN_SHA256,
        "alpine" => sha256 == trames_distro::ALPINE_SHA256,
        _ => false,
    }
}

// Migrate only known product/default-image seeds. Imported or user-edited DNS
// remains intact; the host endpoint follows the active Android network/VPN.
fn prepare_resolver(vfs: &mut Vfs, managed: bool) -> Result<()> {
    let fd = match vfs.open_at(AT_FDCWD, b"/etc/resolv.conf", 0, 0) {
        Ok(fd) => fd,
        Err(Errno(2)) => {
            trames_distro::install_resolver(vfs, HOST_RESOLVER)?;
            return Ok(());
        }
        Err(error) => return Err(error.into()),
    };
    let contents = vfs.read(
        fd,
        LEGACY_RESOLVER.len().max(DEBIAN_IMAGE_RESOLVER.len()) + 1,
    );
    let closed = vfs.close(fd);
    let contents = contents?;
    closed?;
    if contents != LEGACY_RESOLVER && !(managed && contents == DEBIAN_IMAGE_RESOLVER) {
        return Ok(());
    }
    let fd = vfs.open_at(AT_FDCWD, b"/etc/resolv.conf", 0x201, 0)?;
    let result = (|| {
        let mut remaining = HOST_RESOLVER;
        while !remaining.is_empty() {
            let written = vfs.write(fd, remaining)?;
            if written == 0 {
                return Err(Errno(5));
            }
            remaining = &remaining[written..];
        }
        Ok(())
    })();
    let closed = vfs.close(fd);
    result?;
    closed?;
    Ok(())
}

fn memory_limits(mib: usize) -> Result<trames_session::MemoryLimits> {
    let bytes = match mib {
        0 => None,
        _ => Some(mib.checked_mul(1 << 20).ok_or("memory size overflow")?),
    };
    Ok(trames_session::MemoryLimits::configured(None, bytes)?)
}
fn parse_manifest(text: &str) -> Result<environment::Manifest> {
    if text.len() > 65536 {
        return Err("Configuration exceeds 64 KiB".into());
    }
    let mut document: Value = environment::decode(text)?;
    if let Some(flags) = document.get_mut("flags").and_then(Value::as_object_mut) {
        // Retired v1 tuning fields may remain in persisted profiles. Keep all
        // unrelated settings and continue rejecting genuinely unknown fields.
        for key in [
            "jit_cooperative",
            "jit_regions",
            "jit_memory_groups",
            "jit_loop_alignment",
            "jit_index_spans",
            "jit_shared_memory",
            "jit_shared_batches",
        ] {
            flags.remove(key);
        }
        // Runtime accepts extra profile fields. Android diagnoses mistyped
        // execution options using the current serialized flag names.
        let supported = serde_json::to_value(environment::Flags::default())?;
        if let Some(name) = flags
            .keys()
            .find(|name| supported.get(name.as_str()).is_none())
        {
            return Err(format!("Unknown execution flag {name}").into());
        }
    }
    let config: environment::Manifest = serde_json::from_value(document)?;
    config.validate()?;
    if !matches!(
        config.image.distribution.as_str(),
        "alpine" | "debian" | "custom" | "android"
    ) || (config.image.distribution == "android")
        != (config.environment.kind == trames_distro::boot::Target::Android)
    {
        return Err("Invalid ARM64 environment type".into());
    }
    Ok(config)
}
const SETUP_OUTPUT_LIMIT: usize = 16 * 1024;
#[derive(Clone, Default)]
struct SetupOutput(Arc<Mutex<VecDeque<u8>>>);
impl SetupOutput {
    fn record(&self, bytes: &[u8]) {
        let bytes = &bytes[bytes.len().saturating_sub(SETUP_OUTPUT_LIMIT)..];
        let mut tail = self.0.lock().unwrap();
        let excess = (tail.len() + bytes.len()).saturating_sub(SETUP_OUTPUT_LIMIT);
        tail.drain(..excess);
        tail.extend(bytes);
    }
    fn text(&self) -> String {
        let bytes: Vec<_> = self.0.lock().unwrap().iter().copied().collect();
        String::from_utf8_lossy(&bytes).trim().to_owned()
    }
}
impl GuestOutput for SetupOutput {
    fn source_console(&mut self) -> Arc<dyn ConsoleIo> {
        let output = self.clone();
        Arc::new(ConsoleCallbacks::new(
            |_| Ok(Vec::new()),
            move |_, bytes| {
                output.record(bytes);
                Ok(bytes.len())
            },
            |_, events| (events, [0, 0]),
        ))
    }
    fn write(&mut self, _: OutputFd, bytes: &[u8]) -> io::Result<usize> {
        self.record(bytes);
        Ok(bytes.len())
    }
}
fn provision(mut vfs: Vfs, script: String, managed: bool) -> Result<()> {
    trames_distro::boot::prepare_runtime_mounts(&mut vfs)?;
    vfs.configure_network(trames_net::NetworkMode::Full)?;
    prepare_resolver(&mut vfs, managed)?;
    let bytes = vfs.executable_file_at(AT_FDCWD, b"/bin/sh", 0)?.bytes()?;
    let argv = vec!["/bin/sh".into(), "-ec".into(), script];
    let env = [
        "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
        "HOME=/root",
        "LANG=C",
    ]
    .map(String::from);
    let mut guest = trames_session::Runtime::<Cpu>::load_with_options(
        &bytes,
        &argv,
        &env,
        vfs,
        Default::default(),
    )?;
    let mut output = SetupOutput::default();
    let exit = guest.run(&mut output, u64::MAX)?;
    guest.linux.vfs.sync()?;
    if exit.code != 0 {
        return Err(format!(
            "Debian package setup exited with {}\n{}",
            exit.code,
            output.text()
        )
        .into());
    }
    Ok(())
}
fn run(profile: &Profile, store: &Path, live: Arc<Live>) -> Result<()> {
    let mut vfs = Vfs::open_disk(store, Default::default())?;
    let android = profile.distribution == "android";
    if android {
        trames_distro::android::prepare(&mut vfs)?;
    } else {
        trames_distro::boot::prepare_runtime_mounts(&mut vfs)?;
    }
    let network = match profile.config.network.mode {
        environment::NetworkMode::Host => trames_net::NetworkMode::Full,
        environment::NetworkMode::None => trames_net::NetworkMode::Off,
        environment::NetworkMode::Bridge => {
            return Err("Android bridge networks are not configured".into())
        }
    };
    vfs.configure_network(network)?;
    if !android {
        prepare_resolver(
            &mut vfs,
            managed_image(&profile.distribution, &profile.sha256),
        )?;
    }
    live.network.set(vfs.root_network()).ok();
    let launcher = trames_distro::terminals::launcher_for_session(&profile.config.session);
    let systemd = profile.config.boot.mode == environment::Init::Systemd;
    let monitor = if systemd {
        Some(trames_distro::systemd::prepare(&mut vfs)?)
    } else {
        None
    };
    let terminals = if systemd {
        Some(NativeTerminals::for_systemd_launcher(&mut vfs, &launcher)?)
    } else {
        None
    };
    let argv = if android {
        trames_distro::android::command()
    } else if systemd {
        vec![
            "/usr/lib/systemd/systemd".into(),
            "--system".into(),
            "--unit=multi-user.target".into(),
        ]
    } else {
        vec!["/bin/sh".into(), "-c".into(), launcher]
    };
    let bytes = vfs
        .executable_file_at(AT_FDCWD, argv[0].as_bytes(), 0)?
        .bytes()?;
    let mut envp = vec![
        "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
        "HOME=/root",
        "USER=root",
        "LOGNAME=root",
        "SHELL=/bin/sh",
        "TERM=xterm-256color",
        "LANG=C.UTF-8",
    ]
    .into_iter()
    .map(String::from)
    .collect::<Vec<_>>();
    if android {
        envp = trames_distro::android::environment();
    }
    if systemd {
        envp.extend([
            "container=trames".into(),
            "NOTIFY_SOCKET=/run/host/notify".into(),
        ]);
    }
    let options = trames_session::RuntimeOptions {
        memory_limits: memory_limits(profile.memory_mib)?,
        ..Default::default()
    };
    let mut runtime =
        trames_session::Runtime::<Cpu>::load_with_options(&bytes, &argv, &envp, vfs, options)?;
    runtime
        .cpu
        .set_execution_options(trames_engine::ExecutionOptions {
            statistics: profile.config.flags.jit_stats,
            interpreter_data_tlb: profile.config.flags.interpreter_data_tlb,
            interpreter_cooperative: profile.config.flags.interpreter_cooperative,
            interpreter_cached_extensions: profile.config.flags.interpreter_cached_extensions,
            interpreter_fusion: profile.config.flags.interpreter_fusion,
            native_stub_fusion: profile.config.flags.native_stub_fusion,
        });
    runtime.cpu_count = profile.cpus;
    if android {
        runtime.linux.task_limit = trames_distro::android::TASK_LIMIT;
    } else {
        runtime.enable_terminal(Default::default())?;
    }
    *live.phase.lock().unwrap() = ("running".into(), None);
    let mut output = Output {
        android,
        live,
        monitor,
        terminals,
    };
    let result = runtime.run(&mut output, u64::MAX);
    // Source teardown has joined workers before releasing the original store lease.
    runtime.linux.vfs.sync()?;
    result?;
    Ok(())
}
struct Output {
    android: bool,
    monitor: Option<trames_distro::systemd::Monitor>,
    live: Arc<Live>,
    terminals: Option<NativeTerminals>,
}
impl Output {
    fn append(live: &Live, bytes: &[u8]) -> std::result::Result<usize, Errno> {
        let mut channels = live.channels.lock().unwrap();
        let Some(channel) = channels.values_mut().next() else {
            return Ok(bytes.len());
        };
        let n = bytes.len().min(QUEUE_LIMIT - channel.output.len());
        if n == 0 && !bytes.is_empty() {
            return Err(Errno(11));
        }
        channel.output.extend(&bytes[..n]);
        if n != 0 {
            live.output_revision.fetch_add(1, Ordering::Relaxed);
        }
        Ok(n)
    }
}
impl GuestOutput for Output {
    fn initialize(&mut self, vfs: &mut Vfs) -> io::Result<()> {
        if !self.android && self.terminals.is_none() {
            self.terminals = Some(NativeTerminals::new(vfs).map_err(io::Error::other)?);
        }
        Ok(())
    }
    fn source_console(&mut self) -> Arc<dyn ConsoleIo> {
        let live = self.live.clone();
        let poll = self.live.clone();
        Arc::new(
            ConsoleCallbacks::new(
                |_| Err(Errno(11)),
                move |_, bytes| Self::append(&live, bytes),
                move |stream, events| {
                    let channels = poll.channels.lock().unwrap();
                    let ready = if matches!(stream, trames_vfs::ConsoleStream::Input) {
                        0
                    } else if channels
                        .values()
                        .next()
                        .is_none_or(|c| c.output.len() < QUEUE_LIMIT)
                    {
                        4
                    } else {
                        0
                    };
                    (
                        events & ready,
                        [0, poll.output_revision.load(Ordering::Relaxed)],
                    )
                },
            )
            .readiness(self.live.readiness.clone()),
        )
    }
    fn waits_for_host(&self) -> bool {
        true
    }
    fn bind_host_wake(&mut self, wake: Arc<trames_linux::HostWake>) {
        self.live.wake.get_or_init(|| wake);
    }
    fn host_interest(&mut self, wait: &mut trames_linux::HostWait) -> io::Result<()> {
        if let Some(monitor) = &self.monitor {
            wait.retain([monitor.subscribe(wait.signal())]);
        }
        wait.retain([self.live.readiness.subscribe(wait.signal())]);
        if let Some(terminals) = &self.terminals {
            wait.retain(terminals.subscribe(wait.signal()));
        }
        Ok(())
    }
    fn poll_host(&mut self, _: &Vfs) -> io::Result<HostState> {
        if self.cancellation_requested() {
            return Ok(HostState::Cancelled);
        }
        if let Some(monitor) = &mut self.monitor {
            monitor
                .control(false)
                .map_err(|e| io::Error::other(e.to_string()))?;
        }
        if let Some(terminals) = &mut self.terminals {
            let changed = terminals.pump(&mut self.live.channels.lock().unwrap());
            if changed {
                self.live.notify();
            }
        }
        Ok(HostState::Running)
    }
    fn cancellation_requested(&self) -> bool {
        self.live.cancelled.load(Ordering::Acquire)
    }
    fn paused(&self) -> bool {
        self.live.paused.load(Ordering::Acquire)
    }
    fn write(&mut self, _: OutputFd, bytes: &[u8]) -> io::Result<usize> {
        Self::append(&self.live, bytes).map_err(|e| io::Error::from_raw_os_error(e.0 as i32))
    }
    fn poll_stdin(&mut self, _: &mut [u8]) -> io::Result<usize> {
        Err(io::ErrorKind::WouldBlock.into())
    }
    fn stdin_ready(&mut self) -> io::Result<bool> {
        Ok(false)
    }
}

fn dispatch(value: Value) -> Result<Value> {
    if value["action"] == "initialize" {
        let root = PathBuf::from(field(&value, "root")?);
        let cache = PathBuf::from(field(&value, "cache")?);
        if let Some(app) = APP.get() {
            if app.root != root || app.cache != cache {
                return Err("Application directories cannot change while running".into());
            }
        } else {
            let _ = APP.set(App::new(root, cache)?);
        }
        return Ok(json!({}));
    }
    APP.get()
        .ok_or("Application is not initialized")?
        .request(value)
}
/// # Safety
/// `request` is a NUL-terminated UTF-8 JSON string owned by the caller for this call.
#[no_mangle]
pub unsafe extern "C" fn trames_android_request(request: *const c_char) -> *mut c_char {
    let result = (|| {
        if request.is_null() {
            return Err("Missing request".into());
        }
        let text = unsafe { CStr::from_ptr(request) }.to_str()?;
        dispatch(serde_json::from_str(text)?)
    })();
    let value = match result {
        Ok(value) => json!({"ok":true,"value":value}),
        Err(error) => json!({"ok":false,"error":error.to_string()}),
    };
    CString::new(value.to_string()).unwrap().into_raw()
}
/// # Safety
/// `string` must be returned by trames_android_request and freed exactly once.
#[no_mangle]
pub unsafe extern "C" fn trames_android_string_free(string: *mut c_char) {
    if !string.is_null() {
        drop(unsafe { CString::from_raw(string) });
    }
}
/// # Safety
/// `id` is NUL-terminated UTF-8; `bytes` is readable for `len` bytes for this call.
#[no_mangle]
pub unsafe extern "C" fn trames_android_input(
    id: *const c_char,
    terminal: u64,
    bytes: *const u8,
    len: usize,
) -> usize {
    if id.is_null() || bytes.is_null() {
        return 0;
    }
    let Ok(id) = (unsafe { CStr::from_ptr(id) }).to_str() else {
        return 0;
    };
    let Some(app) = APP.get() else { return 0 };
    let Ok(live) = app.live(id) else { return 0 };
    live.input(terminal, unsafe { std::slice::from_raw_parts(bytes, len) })
}
/// # Safety
/// `id` is NUL-terminated UTF-8; `bytes` is writable for `len` bytes for this call.
#[no_mangle]
pub unsafe extern "C" fn trames_android_read(
    id: *const c_char,
    terminal: u64,
    bytes: *mut u8,
    len: usize,
) -> usize {
    if id.is_null() || bytes.is_null() {
        return 0;
    }
    let Ok(id) = (unsafe { CStr::from_ptr(id) }).to_str() else {
        return 0;
    };
    let Some(app) = APP.get() else { return 0 };
    let Ok(live) = app.live(id) else { return 0 };
    live.read(terminal, unsafe {
        std::slice::from_raw_parts_mut(bytes, len)
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::time::{Duration, Instant};
    #[test]
    fn auto_has_no_fixed_pool_and_explicit_limits_round_trip() {
        assert!(memory_limits(0).unwrap().is_host_managed());
        for mib in [64, 512, 16384] {
            let limits = memory_limits(mib).unwrap();
            assert_eq!(limits.total, mib << 20);
            assert_eq!(limits.per_process, limits.total);
        }
        assert!(memory_limits(usize::MAX).is_err());
    }
    #[test]
    fn retired_jit_tunings_do_not_break_existing_profiles() {
        let text = "[flags]\njit_cooperative = true\njit_regions = false\njit_shared_memory = true\njit_memory_groups = true\njit_loop_alignment = true\njit_index_spans = true\njit_shared_batches = true\njit_stats = true\ninterpreter_fusion = false\n";
        let config = parse_manifest(text).unwrap();
        assert!(config.flags.jit_stats);
        assert!(!config.flags.interpreter_fusion);
        assert!(parse_manifest("[flags]\njit_unknown_option = true\n").is_err());
        assert!(parse_manifest("[flags]\ninterpreter_fusoin = false\n").is_err());
        let all = environment::encode(&environment::Manifest::default()).unwrap();
        parse_manifest(&all).unwrap();
        let encoded = environment::encode(&config).unwrap();
        assert!(!encoded.contains("jit_regions"));
    }
    #[test]
    fn managed_debian_seed_uses_host_dns_and_custom_dns_is_preserved() {
        for (distribution, sha256, original, expected) in [
            (
                "debian",
                trames_distro::DEBIAN_SHA256,
                DEBIAN_IMAGE_RESOLVER,
                HOST_RESOLVER,
            ),
            (
                "custom",
                trames_distro::DEBIAN_SHA256,
                DEBIAN_IMAGE_RESOLVER,
                DEBIAN_IMAGE_RESOLVER,
            ),
            (
                "debian",
                "custom-archive",
                DEBIAN_IMAGE_RESOLVER,
                DEBIAN_IMAGE_RESOLVER,
            ),
            (
                "debian",
                trames_distro::DEBIAN_SHA256,
                b"# custom\nnameserver 192.0.2.53\n".as_slice(),
                b"# custom\nnameserver 192.0.2.53\n".as_slice(),
            ),
        ] {
            let mut vfs = Vfs::default();
            trames_distro::install_resolver(&mut vfs, original).unwrap();
            prepare_resolver(&mut vfs, managed_image(distribution, sha256)).unwrap();
            assert_eq!(resolver_bytes(&mut vfs), expected);
        }
    }
    #[test]
    fn setup_output_retains_bounded_console_error_context() {
        let mut output = SetupOutput::default();
        let console = output.source_console();
        console
            .write(
                trames_vfs::ConsoleStream::Error,
                &vec![b'x'; SETUP_OUTPUT_LIMIT * 2],
            )
            .unwrap();
        console
            .write(
                trames_vfs::ConsoleStream::Error,
                b"\nE: apt failure detail\n",
            )
            .unwrap();
        let bytes = output.0.lock().unwrap();
        assert_eq!(bytes.len(), SETUP_OUTPUT_LIMIT);
        drop(bytes);
        assert!(output.text().ends_with("E: apt failure detail"));
    }
    fn resolver_bytes(vfs: &mut Vfs) -> Vec<u8> {
        let fd = vfs.open_at(AT_FDCWD, b"/etc/resolv.conf", 0, 0).unwrap();
        let bytes = vfs.read(fd, 4096).unwrap();
        vfs.close(fd).unwrap();
        bytes
    }
    #[test]
    fn resolver_seeds_and_migrates_defaults_but_preserves_custom_configuration() {
        for original in [
            None,
            Some(LEGACY_RESOLVER),
            Some(b"# custom\nnameserver 192.0.2.53\nsearch private.example\n".as_slice()),
        ] {
            let mut vfs = Vfs::default();
            if let Some(bytes) = original {
                trames_distro::install_resolver(&mut vfs, bytes).unwrap();
            }
            prepare_resolver(&mut vfs, false).unwrap();
            let expected = original
                .filter(|bytes| *bytes != LEGACY_RESOLVER)
                .unwrap_or(HOST_RESOLVER);
            assert_eq!(resolver_bytes(&mut vfs), expected);
            prepare_resolver(&mut vfs, false).unwrap();
            assert_eq!(resolver_bytes(&mut vfs), expected);
        }
    }
    #[test]
    fn resolver_migration_keeps_the_original_guest_symlink() {
        let mut vfs = Vfs::default();
        vfs.mkdir_at(AT_FDCWD, b"/etc", 0o755).unwrap();
        vfs.import_file(b"/run/resolver.conf", LEGACY_RESOLVER.to_vec())
            .unwrap();
        vfs.symlink_at(b"/run/resolver.conf", AT_FDCWD, b"/etc/resolv.conf")
            .unwrap();
        prepare_resolver(&mut vfs, false).unwrap();
        assert_eq!(
            vfs.readlink_at(AT_FDCWD, b"/etc/resolv.conf").unwrap(),
            b"/run/resolver.conf"
        );
        assert_eq!(resolver_bytes(&mut vfs), HOST_RESOLVER);
    }

    #[test]
    fn terminal_bytes_keep_binary_data_and_apply_resource_backpressure() {
        let live = Live::new();
        live.channels.lock().unwrap().insert(1, Channel::default());
        let bytes: Vec<_> = (0..QUEUE_LIMIT + 17).map(|i| i as u8).collect();
        assert_eq!(live.input(1, &bytes), QUEUE_LIMIT);
        assert_eq!(live.input(1, b"full"), 0);
        assert_eq!(
            live.channels.lock().unwrap()[&1]
                .input
                .iter()
                .copied()
                .collect::<Vec<_>>(),
            bytes[..QUEUE_LIMIT]
        );
        assert_eq!(Output::append(&live, &bytes).unwrap(), QUEUE_LIMIT);
        let mut output = vec![0; QUEUE_LIMIT + 17];
        assert_eq!(live.read(1, &mut output), QUEUE_LIMIT);
        assert_eq!(output[..QUEUE_LIMIT], bytes[..QUEUE_LIMIT]);
        assert_eq!(live.read(1, &mut output), 0);
        assert_eq!(live.output_revision.load(Ordering::Relaxed), 2);
        let mut provider = Output {
            android: false,
            monitor: None,
            live: Arc::new(live),
            terminals: None,
        };
        let console = provider.source_console();
        assert_eq!(console.poll(trames_vfs::ConsoleStream::Output, 4).0, 4);
        assert_eq!(
            console
                .write(trames_vfs::ConsoleStream::Output, &bytes)
                .unwrap(),
            QUEUE_LIMIT
        );
        assert_eq!(console.poll(trames_vfs::ConsoleStream::Output, 4).0, 0);
    }
    struct Fixture {
        app: App,
        path: PathBuf,
    }
    impl Fixture {
        fn new() -> Self {
            let path = std::env::temp_dir().join(format!(
                "trames-android-app-{}",
                environment::uuid().unwrap()
            ));
            Self {
                app: App::new(path.join("data"), path.join("cache")).unwrap(),
                path,
            }
        }
    }
    impl Drop for Fixture {
        fn drop(&mut self) {
            for live in self.app.sessions.lock().unwrap().values() {
                live.cancelled.store(true, Ordering::Release);
                live.notify();
                if let Some(t) = live.thread.lock().unwrap().take() {
                    let _ = t.join();
                }
            }
            let _ = fs::remove_dir_all(&self.path);
        }
    }
    #[test]
    fn shared_file_transfer_uses_guest_abi_flags() {
        let fixture = Fixture::new();
        let id = environment::uuid().unwrap();
        let directory = fixture.app.directory(&id).unwrap();
        fs::create_dir_all(&directory).unwrap();
        let mut config = environment::Manifest::new("debian");
        config.environment.uuid = id.clone();
        App::persist(&directory, &config).unwrap();
        Vfs::open_disk(directory.join("fs"), Default::default())
            .unwrap()
            .sync()
            .unwrap();
        let stage = fixture.path.join("transfer-roundtrip");
        let bytes = b"PNG-like binary\0\xff payload";
        fs::write(&stage, bytes).unwrap();
        fixture
            .app
            .request(json!({"action":"import_file","id":id,"name":"image.png","stage":stage}))
            .unwrap();
        assert_eq!(
            fixture
                .app
                .request(json!({"action":"shared_files","id":id}))
                .unwrap()["files"],
            json!(["image.png"])
        );
        fs::write(&stage, []).unwrap();
        fixture
            .app
            .request(json!({"action":"export_file","id":id,"name":"image.png","stage":stage}))
            .unwrap();
        assert_eq!(fs::read(stage).unwrap(), bytes);
    }
    fn receive(live: &Live, terminal: u64, needle: &str) -> String {
        let end = Instant::now() + Duration::from_secs(30);
        let mut bytes = Vec::new();
        while Instant::now() < end {
            let mut buffer = [0; 8192];
            let count = live.read(terminal, &mut buffer);
            bytes.extend_from_slice(&buffer[..count]);
            if String::from_utf8_lossy(&bytes).contains(needle) {
                return String::from_utf8_lossy(&bytes).into_owned();
            }
            if !live.active() {
                panic!(
                    "Session ended: {:?}; output {}",
                    live.phase.lock().unwrap(),
                    String::from_utf8_lossy(&bytes)
                )
            }
            std::thread::sleep(Duration::from_millis(2));
        }
        panic!(
            "Missing marker {needle}; phase {:?}; output {}",
            live.phase.lock().unwrap(),
            String::from_utf8_lossy(&bytes)
        );
    }
    #[test]
    #[ignore = "explicit pinned ARM64 Alpine application acceptance; set TRAMES_ANDROID_TEST_ROOTFS"]
    fn alpine_application_sessions_share_persistent_files_and_reopen_cleanly() {
        let source = std::env::var("TRAMES_ANDROID_TEST_ROOTFS")
            .expect("Set TRAMES_ANDROID_TEST_ROOTFS to pinned Alpine archive");
        let fixture = Fixture::new();
        let app = &fixture.app;
        let before = std::env::var_os("TMPDIR");
        let created=app.create(&json!({"name":"工作空间 😀","distribution":"alpine","archive":source,"sha256":trames_distro::ALPINE_SHA256})).unwrap();
        assert_eq!(std::env::var_os("TMPDIR"), before);
        let id = created["id"].as_str().unwrap();
        assert_eq!(
            app.list().unwrap()["environments"][0]["name"],
            "工作空间 😀"
        );
        app.request(json!({"action":"lifecycle","paused":true}))
            .unwrap();
        let first = app.open(id).unwrap()["terminal"].as_u64().unwrap();
        assert!(app.live(id).unwrap().paused.load(Ordering::Acquire));
        app.request(json!({"action":"lifecycle","paused":false}))
            .unwrap();
        let live = app.live(id).unwrap();
        let command =
            b"echo durable-android > /root/retained; uname -m; printf '\\nfirst-%s\\n' marker\n";
        assert_eq!(live.input(first, command), command.len());
        let output = receive(&live, first, "first-marker");
        assert!(output.contains("aarch64"), "{output}");
        assert!(app.request(json!({"action":"delete","id":id})).is_err());
        let second = app.open(id).unwrap()["terminal"].as_u64().unwrap();
        assert_ne!(first, second);
        app.request(json!({"action":"resize","id":id,"terminal":second,"rows":31,"columns":97}))
            .unwrap();
        let command = b"cat /root/retained; stty size; printf '\\nsecond-%s\\n' marker\n";
        live.input(second, command);
        let output = receive(&live, second, "second-marker");
        assert!(output.contains("durable-android"), "{output}");
        assert!(output.contains("31 97"), "{output}");
        app.request(json!({"action":"close","id":id,"terminal":first}))
            .unwrap();
        let third = app.open(id).unwrap()["terminal"].as_u64().unwrap();
        assert!(third > second);
        app.request(json!({"action":"lifecycle","paused":true}))
            .unwrap();
        app.request(json!({"action":"lifecycle","paused":false}))
            .unwrap();
        app.request(json!({"action":"stop","id":id})).unwrap();
        assert!(!live.active());
        app.request(json!({"action":"update","id":id,"name":"Renamed","cpus":1,"memory_mib":256,"shell":"","cwd":"/root"})).unwrap();
        assert_eq!(app.profile(id).unwrap().memory_mib, 256);
        app.request(json!({"action":"update","id":id,"name":"Renamed","cpus":1,"memory_mib":0,"shell":"","cwd":"/root"})).unwrap();
        let restored = app.profile(id).unwrap();
        assert_eq!(restored.memory_mib, 0);
        assert_eq!(restored.config.resources.memory, "auto");
        assert!(restored.config.resources.memory_limit.is_none());
        let fourth = app.open(id).unwrap()["terminal"].as_u64().unwrap();
        let restarted = app.live(id).unwrap();
        restarted.input(
            fourth,
            b"cat /root/retained; printf '\\nreopened-%s\\n' marker\n",
        );
        let output = receive(&restarted, fourth, "reopened-marker");
        assert!(output.contains("durable-android"), "{output}");
        app.request(json!({"action":"stop","id":id})).unwrap();
        app.request(json!({"action":"delete","id":id})).unwrap();
        assert_eq!(
            app.list().unwrap()["environments"]
                .as_array()
                .unwrap()
                .len(),
            0
        );
        assert!(app
            .create(
                &json!({"name":"bad","distribution":"alpine","archive":source,"sha256":"wrong"})
            )
            .is_err());
        assert_eq!(
            fs::read_dir(app.root.join("environments")).unwrap().count(),
            0
        );
        assert_eq!(fs::read_dir(&app.cache).unwrap().count(), 0);
    }
}
