// Separate from the user's SOCKS list and the built-in wireproxy profile.
use super::{load_saved, local_listening, net, spawn_socks_bridge, stop_socks_bridge};
use serde_json::{Value, json};
use std::process::{Child, Command, Stdio};
use std::sync::Mutex;
use std::time::Duration;

pub(super) const HTTP: u16 = 18126;
pub(super) const SOCKS: u16 = 18127;
static CHILD: Mutex<Option<Child>> = Mutex::new(None);
static START: tokio::sync::Mutex<()> = tokio::sync::Mutex::const_new(());

pub(super) fn alive() -> bool {
    CHILD.lock().is_ok_and(|mut c| c.as_mut().is_some_and(|p| matches!(p.try_wait(), Ok(None))))
}

pub(super) fn stop() {
    if let Ok(mut slot) = CHILD.lock() {
        if let Some(mut p) = slot.take() {
            let _ = p.kill();
            let _ = p.wait();
        }
    }
    stop_socks_bridge(HTTP);
}

fn launch() -> Result<(), String> {
    let mut slot = CHILD.lock().map_err(|_| "WARP Plus lock")?;
    if load_saved().mode != "WARP_PLUS" { return Err("Route changed".into()); }
    if slot.as_mut().is_some_and(|p| matches!(p.try_wait(), Ok(None))) { return Ok(()); }
    if local_listening(SOCKS) || local_listening(HTTP) { return Err("WARP Plus port busy".into()); }
    let exe = crate::host::resource_dirs().into_iter().map(|p| p.join("libwarpplus.so"))
        .find(|p| p.is_file()).ok_or("WARP Plus missing")?;
    let dir = super::state_dir().join("warp-plus");
    std::fs::create_dir_all(&dir).map_err(|e| e.to_string())?;
    let p = Command::new(exe).current_dir(&dir)
        .arg("--bind").arg(format!("127.0.0.1:{SOCKS}")).arg("--cache-dir").arg(&dir)
        .stdin(Stdio::null()).stdout(Stdio::null()).stderr(Stdio::null())
        .spawn().map_err(|e| format!("WARP Plus: {e}"))?;
    *slot = Some(p);
    spawn_socks_bridge(HTTP, false);
    Ok(())
}

pub(super) async fn connect() -> Value {
    let _guard = START.lock().await;
    if let Err(msg) = launch() { return json!({"ok":false,"message":msg}); }
    for _ in 0..100 {
        if load_saved().mode != "WARP_PLUS" || !alive() { break; }
        if local_listening(SOCKS) && local_listening(HTTP) {
            let url = format!("http://127.0.0.1:{HTTP}");
            if let Some(ip) = net::exit_ip(Some(&url), "8", 10000).await {
                if alive() && load_saved().mode == "WARP_PLUS" {
                    return json!({"ok":true,"message":"WARP Plus connected","ip":ip});
                }
            }
            break;
        }
        tokio::time::sleep(Duration::from_millis(250)).await;
    }
    stop();
    json!({"ok":false,"message":"WARP Plus unavailable • check network or choose another route"})
}
