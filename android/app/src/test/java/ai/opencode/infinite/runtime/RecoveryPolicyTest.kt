package ai.opencode.infinite.runtime

import org.junit.Assert.*
import org.junit.Test

class RecoveryPolicyTest {
    @Test fun onlyStableSuccessfulIdleChild() {
        fun ok(child:Boolean=true,active:Boolean=false,busy:Boolean=false,retry:Boolean=false,
            outcome:String="succeeded",created:Long=101L,samples:Int=2,elapsed:Long=60000L) =
            canRecover(child,active,busy,retry,outcome,100L,created,samples,elapsed)
        assertTrue(ok())
        assertFalse(ok(child=false))
        assertFalse(ok(active=true))
        assertFalse(ok(busy=true))
        assertFalse(ok(retry=true))
        assertFalse(ok(outcome="failed"))
        assertFalse(ok(outcome="interrupted"))
        assertFalse(ok(created=99))
        assertFalse(ok(samples=1))
        assertFalse(ok(elapsed=59999))
    }
    @Test fun shellIsVisibleEvenWhenWorkerIsIdle() {
        assertTrue(shellWarning(480,0,true,true))
        assertTrue(shellWarning(10,10,true,false))
        assertTrue(shellWarning(12,0,false,true))
        assertFalse(shellWarning(9,9,true,true))
        assertFalse(shellWarning(40,1,true,false))
    }
}
