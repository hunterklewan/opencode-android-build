package ai.opencode.infinite

internal data class BrowserSlot(val left:Float, val top:Float, val right:Float, val bottom:Float, val portrait:Boolean = false) {
    val visible get() = (left >= 0.1f || (portrait && top > 0f)) && right > left && bottom > top
}

// The host may receive the same stream as the AndroidView above it. Decide only
// on DOWN so dragging out or dismissing the pane cannot leak an UP to the host.
internal class BrowserTouchGate {
    private var blocked = false

    fun filter(down: Boolean, end: Boolean, slot: BrowserSlot?, x: Float, y: Float, w: Int, h: Int): Boolean {
        if (down) {
            blocked = slot != null && slot.visible && w > 0 && h > 0 &&
                x >= slot.left*w && x < slot.right*w &&
                y >= slot.top*h && y < slot.bottom*h
        }
        val result = blocked
        if (end) blocked = false
        return result
    }
}

internal fun browserAllowed(enabled: Boolean, background: Boolean, foreground: Boolean) =
    enabled && (foreground || background)

internal fun testOrigin(value:String, serverPort:Int):String? = runCatching {
    val u = java.net.URI(value)
    val host = u.host?.lowercase() ?: return null
    if(u.rawUserInfo!=null || u.port==serverPort || u.port==8788) return null
    val loop = host=="127.0.0.1" || host=="localhost"
    val octets = host.split('.').mapNotNull { it.toIntOrNull() }
    val lan = octets.size==4 && octets.all { it in 0..255 } && octets.joinToString(".")==host &&
        (octets[0]==10 || (octets[0]==192 && octets[1]==168) || (octets[0]==172 && octets[1] in 16..31))
    if(loop && u.scheme in listOf("http","https") && u.port in 1024..65535)
        "${u.scheme}://$host:${u.port}"
    else if(lan && u.scheme=="https" && (u.port==-1 || u.port in 1..65535))
        "https://$host"+if(u.port==-1 || u.port==443) "" else ":${u.port}"
    else null
}.getOrNull()
