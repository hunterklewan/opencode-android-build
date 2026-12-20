use super::*;
use super::round_policy::{step, Step};

// Exactly one recovery worker per process. Other sessions join the pending set.
static WORKER: tokio::sync::Mutex<()> = tokio::sync::Mutex::const_new(());

fn report(text: String, active: bool, attempt: i64, budget: i64) {
    emit_status_event(StatusEvent {
        rotating: false, recovering: Some(active), message: text,
        attempt: Some(attempt as u64), budget: Some(budget as u64),
        ..Default::default()
    });
}

pub(crate) async fn run(id: &str, stream: bool) {
    let token = rotate_cancel_token();
    let cfg = load_saved();
    if !cfg.auto || !cfg.retry_rounds || session_blocked_ref(id, stream, None)
        .ok().and_then(|x| x.as_bool()) != Some(false) { return; }
    pending_insert(id);
    let queued_chat = !pending_is_empty();
    let _worker = WORKER.lock().await;
    if rotation_cancelled(token) || (queued_chat && pending_is_empty()) { return; }
    let _guard = RecoveryGuard::enter();
    let mut round = 1u64;
    let mut attempt = 0i64;
    let mut budget = cfg.attempts.clamp(15,50);
    let mut had_chat = !pending_is_empty();
    loop {
        if rotation_cancelled(token) { break; }
        let current = load_saved();
        if !current.auto || !current.retry_rounds { break; }
        had_chat |= !pending_is_empty();
        if had_chat && pending_is_empty() { break; }
        if is_rotating() || lock_holder(None).ok().is_some_and(|v| v.as_str().is_some_and(|s| !s.is_empty())) {
            if cancellable_sleep(Duration::from_millis(500), Some(token)).await { break; }
            continue;
        }
        if attempt == 0 { budget = current.attempts.clamp(15,50); }
        attempt += 1;
        let prefix = format!("รอบ {round} · {attempt}/{budget}");
        report(format!("{prefix} · ตรวจการเชื่อมต่อ"), true, attempt, budget);
        // Keep the selected route. check_ip reconnects a down WARP without forcing
        // a new registration. A provider limit is never a reason to switch routes.
        let connected = check_ip().await.ok().and_then(|v| v["ok"].as_bool()) == Some(true);
        if rotation_cancelled(token) { break; }
        let state = if !connected {
            "failed".to_string()
        } else if pending_is_empty() {
            "ok".to_string()
        } else if let Some(cmd) = cli_command() {
            probe_state(cmd, Some(token)).await
        } else {
            "unchecked".to_string()
        };
        if rotation_cancelled(token) { break; }
        let reason = match state.as_str() {
            "limit" => "ผู้ให้บริการแจ้งลิมิต",
            "unchecked" => "ไม่พบเครื่องมือตรวจโมเดล",
            "ok" => "ยังส่งงานกลับแชทไม่ได้",
            _ if connected => "ตรวจโมเดลไม่สำเร็จ",
            _ => "เชื่อมต่อเครือข่ายไม่ได้",
        };
        let mut next = step(&state,attempt,budget);
        if next == Step::Done {
            for sid in pending_take_all() {
                if rotation_cancelled(token) { break; }
                if resume_session(sid.clone()).await.ok().and_then(|v|v.as_bool()) != Some(true)
                    && !rotation_cancelled(token) { pending_insert(&sid); }
            }
            if rotation_cancelled(token) { break; }
            if pending_is_empty() {
                report(format!("{prefix} · เชื่อมต่อสำเร็จ"), false, attempt, budget);
                return;
            }
            next = step("failed",attempt,budget);
        }
        let rest = next == Step::Rest;
        let delay = match next {
            Step::Stop | Step::Done => break,
            Step::Retry(s) => s,
            Step::Rest => 180,
        };
        report(format!("{prefix} · {reason} · ลองใหม่ใน {delay} วินาที"), true, attempt, budget);
        if cancellable_sleep(Duration::from_secs(delay),Some(token)).await { break; }
        if rest { round = round.saturating_add(1); attempt = 0; }
    }
    report("หยุดการลองใหม่แล้ว".into(), false, attempt, budget);
}
