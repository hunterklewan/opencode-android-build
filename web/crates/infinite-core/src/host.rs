//! Host path resolution shared across Electron and Rune shells.

#![forbid(unsafe_code)]

use std::path::PathBuf;
use std::sync::{Arc, Mutex, OnceLock};

/// Host hook that opens a URL in the platform browser. Android uses it for the DeepAI sign-in
/// page, which `xdg-open`/`open` cannot serve there.
type BrowserOpener = Arc<dyn Fn(&str) + Send + Sync>;

static BROWSER_OPENER: OnceLock<BrowserOpener> = OnceLock::new();

pub fn set_browser_opener(opener: BrowserOpener) {
    let _ = BROWSER_OPENER.set(opener);
}

pub fn browser_opener() -> Option<&'static BrowserOpener> {
    BROWSER_OPENER.get()
}

#[derive(Clone, Debug, Default)]
pub struct HostPaths {
    pub user_data_dir: Option<PathBuf>,
    pub resources_dir: Option<PathBuf>,
    pub app_path: Option<PathBuf>,
    pub state_dir: Option<PathBuf>,
    pub data_dir: Option<PathBuf>,
    pub config_dir: Option<PathBuf>,
    pub cache_dir: Option<PathBuf>,
}

static HOST_PATHS: OnceLock<Mutex<HostPaths>> = OnceLock::new();

fn lock() -> &'static Mutex<HostPaths> {
    HOST_PATHS.get_or_init(|| Mutex::new(HostPaths::default()))
}

/// Registers host-provided directories (used by Rune on startup or Electron overrides).
pub fn set_host_paths(paths: HostPaths) {
    if let Ok(mut guard) = lock().lock() {
        *guard = paths;
    }
}

pub fn get_host_paths() -> HostPaths {
    lock().lock().map(|g| g.clone()).unwrap_or_default()
}

pub fn home_dir() -> PathBuf {
    std::env::var_os("USERPROFILE")
        .or_else(|| std::env::var_os("HOME"))
        .map(PathBuf::from)
        .unwrap_or_else(|| PathBuf::from("."))
}

pub fn user_data_dir() -> PathBuf {
    if let Some(p) = get_host_paths().user_data_dir {
        return p;
    }
    std::env::var_os("OPENCODE_USER_DATA")
        .map(PathBuf::from)
        .unwrap_or_else(|| {
            if cfg!(target_os = "windows") {
                std::env::var_os("APPDATA")
                    .map(PathBuf::from)
                    .unwrap_or_else(|| home_dir().join("AppData").join("Roaming"))
                    .join("ai.opencode.desktop")
            } else {
                home_dir().join(".config").join("OpenCode")
            }
        })
}

pub fn state_dir() -> PathBuf {
    if let Some(p) = get_host_paths().state_dir {
        return p;
    }
    std::env::var_os("LOCALAPPDATA")
        .or_else(|| std::env::var_os("XDG_STATE_HOME"))
        .map(PathBuf::from)
        .unwrap_or_else(|| {
            if cfg!(target_os = "windows") {
                home_dir().join("AppData").join("Local")
            } else {
                home_dir().join(".local").join("state")
            }
        })
        .join("opencode-infinite")
}

pub fn data_dir() -> PathBuf {
    if let Some(p) = get_host_paths().data_dir {
        return p;
    }
    std::env::var_os("XDG_DATA_HOME")
        .map(PathBuf::from)
        .unwrap_or_else(|| home_dir().join(".local").join("share"))
        .join("opencode")
}

pub fn config_dir() -> PathBuf {
    if let Some(p) = get_host_paths().config_dir {
        return p;
    }
    std::env::var_os("XDG_CONFIG_HOME")
        .map(PathBuf::from)
        .unwrap_or_else(|| home_dir().join(".config"))
        .join("opencode")
}

pub fn cache_dir() -> PathBuf {
    if let Some(p) = get_host_paths().cache_dir {
        return p;
    }
    std::env::var_os("XDG_CACHE_HOME")
        .map(PathBuf::from)
        .unwrap_or_else(|| home_dir().join(".cache"))
        .join("opencode")
}

/// The environment a spawned CLI/tool expects. Android app processes carry no `HOME` or XDG
/// variables, and the compiled CLI resolves its data, state, config and temp roots from them.
#[cfg(target_os = "android")]
pub fn apply_tool_env(cmd: &mut std::process::Command) {
    let home = user_data_dir().join("home");
    let tmp = cache_dir().join("tmp");
    let _ = std::fs::create_dir_all(&home);
    let _ = std::fs::create_dir_all(&tmp);
    cmd.env("HOME", &home);
    cmd.env("XDG_STATE_HOME", state_dir());
    cmd.env("XDG_DATA_HOME", data_dir());
    cmd.env("XDG_CONFIG_HOME", config_dir());
    cmd.env("XDG_CACHE_HOME", cache_dir());
    cmd.env("TMPDIR", &tmp);
    cmd.env("PATH", "/system/bin:/system/xbin:/product/bin:/vendor/bin");
    cmd.env("SHELL", "/system/bin/sh");
}

/// Desktop shells already run with the user's real environment; nothing to add.
#[cfg(not(target_os = "android"))]
pub fn apply_tool_env(_cmd: &mut std::process::Command) {}

/// Candidate resource directories (explicit host resources, Electron env, exe-adjacent, shared workspace dev dir).
pub fn resource_dirs() -> Vec<PathBuf> {
    let mut out = Vec::new();
    let hp = get_host_paths();
    if let Some(p) = hp.resources_dir {
        out.push(p);
    }
    if let Some(p) = hp.app_path {
        out.push(p.join("resources"));
    }
    if let Some(p) = std::env::var_os("OPENCODE_RESOURCES_PATH") {
        out.push(PathBuf::from(p));
    }
    if let Some(p) = std::env::var_os("OPENCODE_APP_PATH") {
        out.push(PathBuf::from(p).join("resources"));
    }
    if let Ok(exe) = std::env::current_exe()
        && let Some(dir) = exe.parent()
    {
        out.push(dir.to_path_buf());
        out.push(dir.join("resources"));
        out.push(dir.join("shared"));
    }
    if let Ok(mut cur) = std::env::current_dir() {
        for _ in 0..8 {
            out.push(cur.join("resources").join("shared"));
            out.push(cur.join("packages").join("desktop").join("resources"));
            if !cur.pop() {
                break;
            }
        }
    }
    out
}
