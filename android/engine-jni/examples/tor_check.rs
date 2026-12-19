// Android device smoke test only. No credentials, user traffic or exit IPs are logged.
#[path = "../../../web/crates/infinite-core/src/engine/android_http.rs"]
mod android_http;
fn main() {
    let port: u16 = std::env::args().nth(1).expect("local test port").parse().unwrap();
    let proxy = format!("socks5h://oi0:x@127.0.0.1:{port}");
    let fetch = |url, limit| android_http::curl_android(&["-s", "-m", limit, "-x", &proxy, url]);
    let (ok, trace) = fetch("https://www.cloudflare.com/cdn-cgi/trace", "6");
    let trace_ok = ok && trace.lines().any(|s| s.strip_prefix("ip=").and_then(|ip|ip.parse::<std::net::IpAddr>().ok()).is_some());
    let (ok, ip) = fetch("https://api.ipify.org", "6");
    let ip_ok = ok && ip.trim().parse::<std::net::IpAddr>().is_ok();
    let (ok, reply) = fetch("https://check.torproject.org/api/ip", "20");
    let tor = ok && serde_json::from_str::<serde_json::Value>(&reply).ok().and_then(|v|v["IsTor"].as_bool()) == Some(true);
    println!("trace={trace_ok} ipify={ip_ok} Tor={tor}");
    if !(tor && (trace_ok || ip_ok)) { std::process::exit(1); }
}
