//! JNI bridge that exposes the real `infinite-core` engine (the shared engine used by the
//! Rune and Electron desktop shells) to the Android application.
//!
//! All calls cross the boundary as JSON in/JSON out so the Kotlin side stays a thin shell over
//! the same functions the desktop shells call. A single Tokio runtime is created on first use;
//! each call runs its async work to completion on that runtime.

use std::panic::{catch_unwind, AssertUnwindSafe};
use std::sync::{Arc, OnceLock};

use serde_json::{json, Value};
use tokio::runtime::Runtime;

use infinite_core::engine;
use infinite_core::host::HostPaths;

static RUNTIME: OnceLock<Runtime> = OnceLock::new();

fn runtime() -> &'static Runtime {
    RUNTIME.get_or_init(|| {
        // Two workers are enough for the bridge: calls are short and already serialised by the
        // Kotlin executor, and the engine's own tasks get their own threads.
        tokio::runtime::Builder::new_multi_thread()
            .worker_threads(2)
            .thread_name("oci-engine")
            .enable_all()
            .build()
            .expect("tokio runtime")
    })
}

/// Callback registered by Kotlin: `void onStatus(String json)` on the receiver object.
struct JavaCallback {
    vm: Arc<java_vm::JavaVM>,
    receiver: Arc<java_vm::GlobalRef>,
}

// The JVM pointer is valid for the process lifetime; JNI calls are attached per-thread below.
unsafe impl Send for JavaCallback {}
unsafe impl Sync for JavaCallback {}

mod java_vm {
    pub use jni::objects::GlobalRef;
    pub use jni::JavaVM;
}

static CALLBACK: OnceLock<JavaCallback> = OnceLock::new();
static RESTART: OnceLock<JavaCallback> = OnceLock::new();
static EVENTS: OnceLock<JavaCallback> = OnceLock::new();

fn call_java(cb: &JavaCallback, method: &str, sig: &str, payload: Option<&str>) {
    // Callbacks run on the engine's long-lived worker threads: stay attached instead of
    // attach/detach once per status event, which is measurable during a rotation.
    let Ok(mut env) = cb.vm.attach_current_thread_permanently() else {
        return;
    };
    match payload {
        Some(text) => {
            let Ok(s) = env.new_string(text) else { return };
            if env
                .call_method(cb.receiver.as_obj(), method, sig, &[(&s).into()])
                .is_err()
            {
                // A Java exception left pending would poison every later JNI call on this thread.
                let _ = env.exception_clear();
            }
        }
        None => {
            if env
                .call_method(cb.receiver.as_obj(), method, sig, &[])
                .is_err()
            {
                let _ = env.exception_clear();
            }
        }
    }
}

fn status_to_java(ev: infinite_core::engine::StatusEvent) {
    let Some(cb) = CALLBACK.get() else { return };
    let payload = json!({
        "rotating": ev.rotating,
        "recovering": ev.recovering,
        "attempt": ev.attempt,
        "budget": ev.budget,
        "forever": ev.forever,
        "message": ev.message,
        "ip": ev.ip,
    });
    call_java(
        cb,
        "onStatus",
        "(Ljava/lang/String;)V",
        Some(&payload.to_string()),
    );
}

fn restart_to_java() {
    if let Some(cb) = RESTART.get() {
        call_java(cb, "onRestartSidecar", "()V", None);
    }
}

fn install_status_hook() {
    engine::set_status_hook(Arc::new(status_to_java));
}

#[no_mangle]
pub extern "C" fn Java_ai_opencode_infinite_engine_NativeEngine_nativeStatusHook(
    env: jni::JNIEnv,
    _class: jni::objects::JClass,
    receiver: jni::objects::JObject,
) {
    let Ok(vm) = env.get_java_vm() else { return };
    let Ok(global) = env.new_global_ref(receiver) else {
        return;
    };
    let cb = JavaCallback {
        vm: Arc::new(vm),
        receiver: Arc::new(global),
    };
    let _ = CALLBACK.set(cb);
    install_status_hook();
}

#[no_mangle]
pub extern "C" fn Java_ai_opencode_infinite_engine_NativeEngine_nativeRestartHook(
    env: jni::JNIEnv,
    _class: jni::objects::JClass,
    receiver: jni::objects::JObject,
) {
    let Ok(vm) = env.get_java_vm() else { return };
    let Ok(global) = env.new_global_ref(receiver) else {
        return;
    };
    let _ = RESTART.set(JavaCallback {
        vm: Arc::new(vm),
        receiver: Arc::new(global),
    });
}

#[no_mangle]
pub extern "C" fn Java_ai_opencode_infinite_engine_NativeEngine_nativeEventHook(
    env: jni::JNIEnv,
    _class: jni::objects::JClass,
    receiver: jni::objects::JObject,
) {
    let Ok(vm) = env.get_java_vm() else { return };
    let Ok(global) = env.new_global_ref(receiver) else {
        return;
    };
    let _ = EVENTS.set(JavaCallback {
        vm: Arc::new(vm),
        receiver: Arc::new(global),
    });
}

fn dispatch(cmd: &str, args: Value) -> Result<Value, String> {
    match cmd {
        "init" => {
            let paths = HostPaths {
                user_data_dir: args["userDataDir"].as_str().map(Into::into),
                resources_dir: args["resourcesDir"].as_str().map(Into::into),
                app_path: args["appPath"].as_str().map(Into::into),
                state_dir: args["stateDir"].as_str().map(Into::into),
                data_dir: args["dataDir"].as_str().map(Into::into),
                config_dir: args["configDir"].as_str().map(Into::into),
                cache_dir: args["cacheDir"].as_str().map(Into::into),
            };
            infinite_core::host::set_host_paths(paths);
            infinite_core::host::set_browser_opener(Arc::new(|url: &str| {
                if let Some(cb) = EVENTS.get() {
                    call_java(cb, "onOpenUrl", "(Ljava/lang/String;)V", Some(url));
                }
            }));
            Ok(Value::Null)
        }
        "getOptions" => engine::get_options(),
        "setOptions" => runtime().block_on(engine::set_options(args)),
        "getMode" => engine::get_mode(),
        "setMode" => runtime().block_on(engine::set_mode(
            args["mode"].as_str().unwrap_or("NONE").to_string(),
        )),
        "switchMode" => runtime().block_on(engine::switch_mode(
            args["mode"].as_str().unwrap_or("NONE").to_string(),
        )),
        "cutToNone" => runtime().block_on(engine::cut_to_none()),
        "checkIp" => runtime().block_on(engine::check_ip()),
        "newIp" => runtime().block_on(engine::new_ip()),
        "rotate" => runtime().block_on(engine::rotate(
            args["mode"].as_str().unwrap_or("NONE").to_string(),
        )),
        "rotateOnly" => runtime().block_on(engine::rotate_only()),
        "cancelRotation" => {
            engine::cancel_rotation();
            Ok(Value::Null)
        }
        "isRotating" => Ok(json!(engine::is_rotating())),
        "isRecovering" => Ok(json!(engine::is_recovering())),
        "proxyEnv" => engine::proxy_env(),
        "serviceEnv" => engine::service_env(),
        "prepareMode" => runtime().block_on(engine::prepare_mode()),
        "applyMode" => runtime().block_on(engine::apply_mode(
            args["mode"].as_str().unwrap_or("NONE").to_string(),
        )),
        "leaveMode" => runtime().block_on(engine::leave_mode(
            args["previous"].as_str().unwrap_or("NONE").to_string(),
            args["next"].as_str().unwrap_or("NONE").to_string(),
        )),
        "shutdownChildren" => engine::shutdown_children(),
        "lock" => Ok(json!(engine::lock(
            args["by"].as_str().map(ToOwned::to_owned),
            Some(now_ms())
        ))),
        "unlockEpoch" => {
            let _ = engine::unlock_epoch(args["epoch"].as_f64().unwrap_or(0.0));
            Ok(Value::Null)
        }
        "forceUnlock" => Ok(json!(engine::force_unlock(Some(now_ms())))),
        "lockHolder" => Ok(json!(engine::lock_holder(Some(now_ms())))),
        "probeIp" => Ok(json!(runtime().block_on(engine::probe_ip(
            args["command"]
                .as_array()
                .map(|a| a
                    .iter()
                    .filter_map(|v| v.as_str().map(ToOwned::to_owned))
                    .collect())
                .unwrap_or_default(),
            args.get("model").cloned().filter(|v| !v.is_null()),
        )))),
        "cleanupProbeSessions" => Ok(json!(runtime().block_on(engine::cleanup_probe_sessions())?)),
        "huntIp" => runtime().block_on(engine::hunt_ip(
            args["command"]
                .as_array()
                .map(|a| {
                    a.iter()
                        .filter_map(|v| v.as_str().map(ToOwned::to_owned))
                        .collect()
                })
                .unwrap_or_default(),
            args["forceProbe"].as_bool(),
            args["model"].as_str().map(ToOwned::to_owned),
            args["timeStr"].as_str().map(ToOwned::to_owned),
        )),
        "autoConnect" => runtime().block_on(engine::auto_connect()),
        "setAutoRoute" => {
            engine::set_auto_route(args["on"].as_bool().unwrap_or(false))?;
            Ok(Value::Null)
        }
        "autoStatus" => engine::auto_status(
            args["text"].as_str().unwrap_or("").to_string(),
            args["done"].as_bool(),
            args["timeStr"].as_str().map(ToOwned::to_owned),
        ),
        "limitRetry" => Ok(json!(engine::limit_retry(
            args["block"].as_str().unwrap_or("").to_string()
        )?)),
        "limitSession" => Ok(json!(engine::limit_session(
            args["block"].as_str().unwrap_or("").to_string()
        )?)),
        "isSessionBlocked" => Ok(json!(engine::is_session_blocked(
            args["session"].as_str().unwrap_or("").to_string(),
            args["fromStream"].as_bool().unwrap_or(false),
            Some(now_ms()),
        )?)),
        "sessionModel" => runtime().block_on(engine::session_model(
            args["session"].as_str().unwrap_or("").to_string(),
        )),
        "findTrailingBarrenResumeId" => Ok(json!(engine::find_trailing_barren_resume_id(
            args["messages"].as_array().cloned().unwrap_or_default()
        )?)),
        "resumeSession" => Ok(json!(runtime().block_on(engine::resume_session(
            args["session"].as_str().unwrap_or("").to_string()
        ))?)),
        "decide" => engine::decide(args),
        "setSidecar" => {
            let _ = engine::set_sidecar(
                args["url"].as_str().map(ToOwned::to_owned),
                args["password"].as_str().map(ToOwned::to_owned),
            );
            Ok(Value::Null)
        }
        "knownIp" => engine::known_ip(),
        "diagnosticsLogs" => engine::diagnostics_logs(),
        "cleanTrailingRetries" => Ok(json!(runtime().block_on(
            engine::clean_trailing_retries(args["session"].as_str().unwrap_or("").to_string())
        )?)),
        "fetchList" => runtime().block_on(engine::fetch_list(
            args["url"].as_str().unwrap_or("").to_string(),
        )),
        "parseSocks" => engine::parse_socks(args["token"].as_str().unwrap_or("").to_string()),
        "burnedExpired" => engine::burned_expired(
            args["burnedAt"].as_f64().unwrap_or(0.0),
            Some(serde_json::json!(now_ms())),
        ),
        "clearBurned" => runtime().block_on(engine::clear_burned()),
        "providersEnsure" => runtime().block_on(infinite_core::providers::ensure_providers()),
        "providersStatus" => runtime().block_on(infinite_core::providers::provider_status()),
        "providersSave" => runtime().block_on(infinite_core::providers::save_providers(
            args["deepaiKey"].as_str().unwrap_or("").to_string(),
            args["omnirouteUrl"].as_str().unwrap_or("").to_string(),
            args["omnirouteKey"].as_str().unwrap_or("").to_string(),
            args["refreshOmni"].as_bool().unwrap_or(true),
        )),
        "deepaiLogin" => {
            std::thread::spawn(|| {
                let result = runtime().block_on(infinite_core::providers::deepai_login());
                let payload = match result {
                    Ok(value) => value,
                    Err(error) => json!({ "ok": false, "message": error }),
                };
                if let Some(cb) = EVENTS.get() {
                    call_java(
                        cb,
                        "onDeepAiResult",
                        "(Ljava/lang/String;)V",
                        Some(&payload.to_string()),
                    );
                }
            });
            Ok(json!({ "started": true }))
        }
        "agentsMdState" => Ok(infinite_core::agents_md::state()),
        "agentsMdSetEnabled" => {
            infinite_core::agents_md::set_enabled(args["enabled"].as_bool().unwrap_or(false))?;
            Ok(infinite_core::agents_md::state())
        }
        "agentsMdSetContent" => {
            infinite_core::agents_md::set_content(args["content"].as_str().unwrap_or(""))?;
            Ok(infinite_core::agents_md::state())
        }
        "agentsMdReset" => {
            infinite_core::agents_md::reset_content()?;
            Ok(infinite_core::agents_md::state())
        }
        "agentsMdSavePreset" => {
            infinite_core::agents_md::save_preset(
                args["name"].as_str().unwrap_or(""),
                args["content"].as_str().unwrap_or(""),
            )?;
            Ok(infinite_core::agents_md::state())
        }
        "agentsMdDeletePreset" => {
            infinite_core::agents_md::delete_preset(args["id"].as_str().unwrap_or(""))?;
            Ok(infinite_core::agents_md::state())
        }
        "agentsMdSelectPreset" => {
            let id = args["id"].as_str().unwrap_or("");
            if let Some(text) = infinite_core::agents_md::preset_content(id) {
                infinite_core::agents_md::set_content(&text)?;
            }
            Ok(infinite_core::agents_md::state())
        }
        "agentsMdSync" => {
            infinite_core::agents_md::sync()?;
            Ok(infinite_core::agents_md::state())
        }
        "tokenStats" => {
            let s = infinite_core::watch::get_token_stats();
            let counts = |c: &infinite_core::watch::TokenCounts| {
                json!({
                    "input": c.input, "output": c.output, "reasoning": c.reasoning,
                    "cacheRead": c.cache_read, "cacheWrite": c.cache_write, "total": c.total,
                })
            };
            Ok(json!({
                "allTime": counts(&s.all_time),
                "ip": s.ip,
                "ipTokens": counts(&s.ip_tokens),
                "ipCount": s.ip_count,
            }))
        }
        "flushTokens" => {
            infinite_core::watch::flush_tokens();
            Ok(Value::Null)
        }
        "routesDiagnostics" => runtime().block_on(route_diagnostics()),
        "startWatch" => {
            let url = args["url"].as_str().unwrap_or("").to_string();
            let password = args["password"].as_str().map(ToOwned::to_owned);
            let _ = engine::set_sidecar(Some(url), password);
            // The embedded server gets a new port whenever the Android service restarts, so the
            // watcher reads the live registration instead of pinning the first URL it saw.
            let sidecar = Arc::new(|| engine::sidecar_pair());
            infinite_core::watch::start_background_watch(
                sidecar,
                Arc::new(restart_to_java),
                Arc::new(|ev| status_to_java(ev)),
            );
            Ok(Value::Null)
        }
        other => Err(format!("unknown command: {other}")),
    }
}

async fn route_diagnostics() -> Result<Value, String> {
    // Mirrors the Rune Status list with Android's actual helper availability.
    let opts = engine::get_options().unwrap_or_else(|_| json!({}));
    let socks = opts["socks"].as_str().unwrap_or("").trim();
    let custom = opts["custom"].as_str().unwrap_or("").trim();
    let warp_ready = infinite_core::warp_direct::tunnel_path()
        .ok()
        .and_then(|v| v.as_str().map(|s| std::path::Path::new(s).is_file()))
        .unwrap_or(false);
    let tor_ready = infinite_core::host::resource_dirs()
        .iter()
        .any(|dir| dir.join("libtor.so").is_file() || dir.join("tor").is_file());
    let psiphon_ready = engine::psiphon_installed();
    let lantern_ready = engine::lantern_installed();
    let rows: Vec<Value> = [
        (
            "WARP",
            "WARP",
            false,
            warp_ready,
            if warp_ready {
                "Cloudflare WARP tunnel (wireproxy), bundled with the app."
            } else {
                "The bundled wireproxy helper is missing from this install."
            },
        ),
        (
            "WARP_PLUS",
            "WARP Plus",
            false,
            infinite_core::host::resource_dirs().iter().any(|dir| dir.join("libwarpplus.so").is_file()),
            "Separate WARP Plus tunnel • manual selection",
        ),
        (
            "TOR",
            "Tor",
            false,
            tor_ready,
            if tor_ready {
                "Tor network. Changes exit node on rotation."
            } else {
                "Tor is not bundled in this build."
            },
        ),
        (
            "PROXY",
            "Proxy",
            true,
            true,
            if custom.is_empty() {
                "Free proxy list (custom list empty)."
            } else {
                "Using your custom HTTP/HTTPS proxy list."
            },
        ),
        (
            "SOCKS",
            "SOCKS5",
            true,
            !socks.is_empty(),
            if socks.is_empty() {
                "Add a SOCKS5 list in Settings."
            } else {
                "SOCKS5 list configured."
            },
        ),
        (
            "MULLVAD",
            "Mullvad",
            true,
            false,
            "Switching Mullvad needs its desktop app; Android has no equivalent CLI.",
        ),
        (
            "WINDSCRIBE",
            "Windscribe",
            true,
            false,
            "Switching Windscribe needs its desktop app; Android has no equivalent CLI.",
        ),
        (
            "PSIPHON",
            "Psiphon",
            false,
            psiphon_ready,
            if psiphon_ready {
                "Psiphon client detected."
            } else {
                "Psiphon's desktop client is not available on Android."
            },
        ),
        (
            "LANTERN",
            "Lantern",
            false,
            lantern_ready,
            if lantern_ready {
                "Lantern client detected."
            } else {
                "Lantern's desktop client is not available on Android."
            },
        ),
        (
            "URNETWORK",
            "URnetwork",
            false,
            false,
            "URnetwork needs its desktop client and OS keyring.",
        ),
        (
            "NONE",
            "None (Direct)",
            false,
            true,
            "Direct internet connection without proxy.",
        ),
    ]
    .iter()
    .map(|(id, label, advanced, ready, detail)| {
        json!({
            "id": id, "label": label, "advanced": advanced, "ready": ready, "detail": detail,
        })
    })
    .collect();
    Ok(json!({ "rows": rows, "options": opts }))
}

fn now_ms() -> f64 {
    std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_millis() as f64)
        .unwrap_or(0.0)
}

/// The text a panicking command supplied, so the Kotlin layer can show it instead of a generic
/// "engine panicked" that hides the failing call. The payload is one of the two types `panic!`
/// accepts for formatted messages; anything else (a resumed panic with a custom payload) is
/// reported without reading it.
fn panic_text(payload: Box<dyn std::any::Any + Send>) -> String {
    if let Some(text) = payload.downcast_ref::<&str>() {
        return (*text).to_string();
    }
    if let Some(text) = payload.downcast_ref::<String>() {
        return text.clone();
    }
    "unknown panic payload".to_string()
}

#[no_mangle]
pub extern "C" fn Java_ai_opencode_infinite_engine_NativeEngine_call(
    mut env: jni::JNIEnv,
    _class: jni::objects::JClass,
    request: jni::objects::JString,
) -> jni::sys::jstring {
    let text: String = match env.get_string(&request) {
        Ok(s) => s.into(),
        Err(_) => {
            return env
                .new_string("{\"ok\":false,\"error\":\"bad request\"}")
                .map(|s| s.into_raw())
                .unwrap_or(std::ptr::null_mut())
        }
    };
    let parsed: Value = serde_json::from_str(&text).unwrap_or_else(|_| json!({}));
    let cmd = parsed["cmd"].as_str().unwrap_or("");
    let args = parsed.get("args").cloned().unwrap_or_else(|| json!({}));
    let result = catch_unwind(AssertUnwindSafe(|| dispatch(cmd, args)));
    let response = match result {
        Ok(Ok(value)) => json!({ "ok": true, "value": value }),
        Ok(Err(error)) => json!({ "ok": false, "error": error }),
        Err(payload) => {
            let message = panic_text(payload);
            let message: String = message.chars().take(300).collect();
            json!({ "ok": false, "error": format!("engine panicked in {cmd}: {message}") })
        }
    };
    env.new_string(response.to_string())
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

/// Release a string returned by `call`.
#[no_mangle]
pub extern "C" fn Java_ai_opencode_infinite_engine_NativeEngine_free(
    _env: jni::JNIEnv,
    _class: jni::objects::JClass,
    _ptr: jni::sys::jlong,
) {
    // jstring lifetime is managed by the JVM; nothing to release.
}

#[cfg(test)]
mod tests {
    use super::panic_text;

    #[test]
    fn panic_text_reads_static_and_owned_messages() {
        assert_eq!(panic_text(Box::new("boom")), "boom");
        assert_eq!(
            panic_text(Box::new(String::from("owned boom"))),
            "owned boom"
        );
    }

    #[test]
    fn panic_text_handles_custom_payloads() {
        assert_eq!(panic_text(Box::new(42u8)), "unknown panic payload");
    }
}
