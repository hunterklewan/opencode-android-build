package ai.opencode.infinite

/**
 * Removes credentials from text that is about to reach logcat, a notification, a log file or a
 * diagnostics dump.
 *
 * The app's own URLs carry `auth_token=`, provider keys cross the JNI boundary as JSON, and the
 * engine's stdout can echo request headers. None of that belongs in a release log even though the
 * log is app-private: logs get copied into bug reports and diagnostics screenshots.
 *
 * Kept free of Android types so the rules can be unit tested on the JVM.
 */
object LogRedaction {

    private val ANSI = Regex("\u001B\\[[0-9;?]*[ -/]*[@-~]")

    private val RULES: List<Regex> = listOf(
        // auth_token in a query string, before the next parameter, fragment or quote.
        Regex("(?i)(auth_token\"?\\s*[=:]\\s*\"?)[^\\s&\"'#]+"),
        // Basic/Bearer credentials on an Authorization header, with or without the scheme.
        Regex("(?i)((?:proxy-)?authorization\"?\\s*[:=]\\s*\"?)(?:basic|bearer)?\\s*[A-Za-z0-9._~+/=-]+"),
        Regex("(?i)(\\bbearer\\s+)[A-Za-z0-9._~+/=-]+"),
        // JSON and key=value forms for the field names providers and proxies use.
        Regex(
            "(?i)((?:password|passwd|secret|api[_-]?key|apikey|access[_-]?token|refresh[_-]?token|" +
                "client[_-]?secret)\"?\\s*[:=]\\s*\"?)[^\\s\"'&,}]+",
        ),
        // Session cookies are credentials too, and the engine logs request headers on errors.
        Regex("(?i)((?:set-)?cookie\"?\\s*[:=]\\s*\"?)[^\\r\\n\"']+"),
    )

    // Common provider key shapes, even when the label is absent. These have no capture group, so
    // they are replaced as a whole rather than through the labelled rules above.
    private val KEY_SHAPES = Regex(
        "\\b(?:sk-[A-Za-z0-9_-]{16,}|(?:ghp|gho|ghu|ghs|ghr)_[A-Za-z0-9]{20,}|" +
            "xox[baprs]-[A-Za-z0-9-]{10,})\\b",
    )

    /** Redacts known patterns and any exact [secrets] the caller owns (the server password). */
    fun redact(text: String, secrets: List<String> = emptyList()): String {
        if (text.isEmpty()) return text
        var result = ANSI.replace(text, "")
        for (secret in secrets) {
            if (secret.length >= 8) result = result.replace(secret, "<redacted>")
        }
        result = KEY_SHAPES.replace(result, "<redacted>")
        for (rule in RULES) {
            result = rule.replace(result) { match -> match.groupValues[1] + "<redacted>" }
        }
        return result
    }

    /** Removes terminal colour codes so a log tail rendered in Compose stays readable. */
    fun stripAnsi(text: String): String = ANSI.replace(text, "")
}
