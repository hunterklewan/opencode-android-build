package ai.opencode.infinite.runtime

internal fun canRecover(child:Boolean, active:Boolean, busy:Boolean, retry:Boolean,
    outcome:String, started:Long, created:Long, samples:Int, elapsed:Long):Boolean =
    child && !active && !busy && !retry && outcome=="succeeded" && started>0 &&
        created>=started && samples>=2 && elapsed>=60000L

// Advisory only. Silence is not proof that a process has stalled.
internal fun shellWarning(ageMinutes:Long,quietMinutes:Long,hasSize:Boolean,idle:Boolean):Boolean =
    (hasSize && quietMinutes>=10) || (ageMinutes>=30 && idle) || (!hasSize && ageMinutes>=10)
