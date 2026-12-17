package ai.opencode.infinite.runtime

internal object Assist {
    private val loaded = runCatching { System.loadLibrary("oc_assist") }.isSuccess
    private external fun check(kind:Int, value:String):Boolean
    fun accepts(kind:Int, value:String):Boolean = loaded && runCatching { check(kind,value) }.getOrDefault(false)
}
