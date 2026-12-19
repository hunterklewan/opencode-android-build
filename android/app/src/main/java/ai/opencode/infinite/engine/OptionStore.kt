package ai.opencode.infinite.engine

// setOptions acknowledges the write without returning any settings.
internal fun <T:Any> persistOptions(read:()->T?, write:(T)->Unit):T? {
    val current = read() ?: return null
    write(current)
    return read()
}
