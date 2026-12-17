use jni::{objects::{JObject, JString}, sys::{jboolean, jint}, JNIEnv};

// Deliberately accept only a single invocation, never pipelines or shell expressions.
fn probe(command: &str) -> bool {
    if command.len() > 4096 || command.chars().any(|c| c.is_control() || ";&|<>$`*?[]{}()!#\\".contains(c)) {
        return false;
    }
    let mut words = command.split_ascii_whitespace();
    let executable = words.next().unwrap_or("").rsplit('/').next().unwrap_or("");
    if !matches!(executable,"godot"|"godot4"|"godot-headless"|"godot4-headless") { return false; }
    let (mut headless, mut script) = (false, false);
    while let Some(word) = words.next() {
        match word {
            "--headless" => headless = true,
            "--quiet" | "--verbose" | "--quit" => (),
            "--path" => if !matches!(words.next(), Some(s) if !s.starts_with('-')) { return false; },
            "--script" | "-s" if !script => {
                let path = words.next().unwrap_or("").trim_matches(['\'', '"']);
                let Some(file) = path.rsplit('/').next().and_then(|s| s.strip_suffix(".gd")) else { return false };
                if !file.split(['_', '-','.']).any(|p| matches!(p,"probe"|"test"|"tests"|"debug"|"smoke"|"check")) ||
                    ["export","import","render","build","bake"].iter().any(|p|file.contains(*p)) { return false }
                script = true;
            }
            _ => return false,
        }
    }
    headless && script
}

fn valid(kind:i32, text:&str) -> bool {
    let ident = |s:&str| !s.is_empty() && s.bytes().all(|b| b.is_ascii_alphanumeric() || b"_-".contains(&b));
    match kind {
        0 => probe(text),
        1 => ident(text) && !matches!(text, "vision" | "rustudio"),
        2 => {
            let part = |s:&str| !s.is_empty() && !s.starts_with(['.', '-']) &&
                s.bytes().all(|b| b.is_ascii_lowercase() || b.is_ascii_digit() || b"._-".contains(&b));
            let name = match text.strip_prefix('@') {
                Some(rest) => match rest.split_once('/') {
                    Some((scope, name)) if part(scope) => name,
                    _ => return false,
                },
                None => text,
            };
            match name.split_once('@') {
                Some((n,v)) => part(n) && !v.is_empty() && v.bytes().all(|b| b.is_ascii_alphanumeric() || b"._-".contains(&b)),
                None => part(name),
            }
        }
        3 => text.starts_with('/') && !text.chars().any(char::is_control),
        _ => false
    }
}

#[no_mangle]
pub extern "system" fn Java_ai_opencode_infinite_runtime_Assist_check(
    mut env:JNIEnv, _:JObject, kind:jint, raw:JString,
) -> jboolean {
    let Ok(s) = env.get_string(&raw) else { return 0; };
    let value:String = s.into();
    valid(kind, &value) as jboolean
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn only_headless_probes() {
        assert!(probe("godot --headless --path . --script res://debug_female_src.gd"));
        assert!(probe("/data/bin/godot4 --headless -s test.gd"));
        for s in ["blender --headless -s test.gd", "godot --headless -s export_test.gd",
            "godot --headless --export-release android", "godot -s probe.gd",
            "godot --headless -s test.gd && make", "godot --headless -s game.gd",
            "godot --headless --import -s debug.gd"] { assert!(!probe(s)); }
    }
    #[test]
    fn extension_inputs() {
        assert!(valid(2,"@scope/test@1.3.0"));
        assert!(!valid(2,"a;sh"));
        assert!(!valid(1,"rustudio"));
        assert!(valid(3,"/storage/emulated/0/เกม"));
    }
}
