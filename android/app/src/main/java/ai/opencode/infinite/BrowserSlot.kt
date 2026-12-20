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
