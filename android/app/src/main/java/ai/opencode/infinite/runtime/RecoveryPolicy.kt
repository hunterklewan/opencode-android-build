package ai.opencode.infinite.runtime

internal fun canRecover(child:Boolean, active:Boolean, busy:Boolean, retry:Boolean,
    outcome:String, started:Long, created:Long, samples:Int, elapsed:Long):Boolean =
    child && !active && !busy && !retry && outcome=="succeeded" && started>0 &&
        created>=started && samples>=2 && elapsed>=60000L

// Advisory only. Silence is not proof that a process has stalled.
internal fun shellWarning(ageMinutes:Long,quietMinutes:Long,hasSize:Boolean,idle:Boolean):Boolean =
    (hasSize && quietMinutes>=10) || (ageMinutes>=30 && idle) || (!hasSize && ageMinutes>=10)

internal fun eligibleProbe(mode:String, enabled:Boolean, idle:Boolean, age:Long, quiet:Long,
                          limit:Int, size:Long?, samples:Int):Boolean =
    mode=="Auto Recovery" && enabled && idle && limit in 5..120 && age>=limit &&
        quiet>=limit && size!=null && size>=0 && samples>=2

internal fun disposableCandidate(path:String):Boolean {
    val file=path.substringAfterLast('/').lowercase()
    val temp=path.split('/').any { it in setOf("tmp","temp","__pycache__",".cache") }
    return temp && !file.startsWith('.') && file.substringAfterLast('.') in
        setOf("tmp","temp","part","pyc","log","png","jpg","webp","exr")
}

internal fun shouldClose(force:Boolean,selected:Boolean,finished:Boolean,auto:Boolean):Boolean =
    if(force) selected else finished && (selected || auto)
