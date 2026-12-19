use std::time::Duration;

/// In-process replacement for the `curl -s -m <secs> [-x <proxy>] <url>` calls the engine makes.
pub(super) fn curl_android(args: &[&str]) -> (bool, String) {
    let mut proxy: Option<String> = None;
    let mut timeout = 30u64;
    let mut url: Option<String> = None;
    let mut i = 0;
    while i < args.len() {
        match args[i] {
            "-m" | "--max-time" => {
                if let Some(value) = args.get(i + 1) {
                    timeout = value.parse().unwrap_or(30);
                    i += 1;
                }
            }
            "-x" | "--proxy" => {
                if let Some(value) = args.get(i + 1) {
                    proxy = Some((*value).to_string());
                    i += 1;
                }
            }
            value if value.starts_with("http://") || value.starts_with("https://") => {
                url = Some(value.to_string());
            }
            _ => {}
        }
        i += 1;
    }
    let Some(url) = url else {
        return (false, String::new());
    };
    let mut builder = reqwest::blocking::Client::builder()
        .timeout(Duration::from_secs(timeout.max(1)))
        .no_proxy();
    if let Some(proxy) = proxy {
        match reqwest::Proxy::all(&proxy) {
            Ok(configured) => builder = builder.proxy(configured),
            Err(error) => return (false, error.to_string()),
        }
    }
    match builder.build().and_then(|client| client.get(&url).send()) {
        Ok(response) => {
            let ok = response.status().is_success();
            let body = response.text().unwrap_or_default();
            (ok, body)
        }
        Err(error) => (false, error.to_string()),
    }
}
