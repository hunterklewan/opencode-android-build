package ai.opencode.infinite.runtime

import org.junit.Assert.*
import org.junit.Test
import ai.opencode.infinite.engine.persistOptions

class RecoveryPolicyTest {
    @Test fun settingsReadBackAfterEmptyAcknowledgement() {
        var disk = mapOf("fast" to 0, "attempts" to 35)
        val saved = persistOptions({ disk.toMutableMap() }) { disk = it + ("fast" to 1) }
        assertEquals(35, saved?.get("attempts"))
        assertEquals(1, saved?.get("fast"))
        assertNull(persistOptions<String>({ null }) { fail("must not write defaults") })
        var reads=0
        assertNull(persistOptions({ if(++reads==1) "current" else null }) {})
    }
    @Test fun closeOnlySelectedOrEligibleJobs() {
        assertFalse(shouldClose(true,false,true,true))
        assertTrue(shouldClose(true,true,false,false))
        assertFalse(shouldClose(false,true,false,true))
        assertFalse(shouldClose(false,false,true,false))
        assertTrue(shouldClose(false,false,true,true))
        assertTrue(shouldClose(false,true,true,false))
    }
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
    @Test fun godotTimeoutRequiresOptInAndConfirmedSilence() {
        fun ok(mode:String="Auto Recovery",enabled:Boolean=true,idle:Boolean=true,
               age:Long=10,quiet:Long=10,size:Long?=12,samples:Int=2) =
            eligibleProbe(mode,enabled,idle,age,quiet,10,size,samples)
        assertTrue(ok())
        assertFalse(ok("Safe"))
        assertFalse(ok("Off"))
        assertFalse(ok(enabled=false))
        assertFalse(ok(idle=false))
        assertFalse(ok(quiet=9))
        assertFalse(ok(age=9))
        assertFalse(ok(size=null))
        assertFalse(ok(samples=1))
    }
    @Test fun cleanupProtectsSourceAndFinalOutput() {
        assertTrue(disposableCandidate("/project/tmp/frame.png"))
        assertFalse(disposableCandidate("/project/tmp/main.gd"))
        assertFalse(disposableCandidate("/project/tmp/asset.blend"))
        assertFalse(disposableCandidate("/project/render.mp4"))
        assertFalse(disposableCandidate("/project/art/texture.png"))
    }
    @Test fun mediaSeeking() {
        assertEquals(0L..99L,ai.opencode.infinite.videoRange(null,100))
        assertEquals(10L..99L,ai.opencode.infinite.videoRange("bytes=10-",100))
        assertEquals(95L..99L,ai.opencode.infinite.videoRange("bytes=-5",100))
        assertEquals(12L..15L,ai.opencode.infinite.videoRange("bytes=12-15",100))
        assertNull(ai.opencode.infinite.videoRange("bytes=101-",100))
        assertNull(ai.opencode.infinite.videoRange("bytes=9-4",100))
    }
    @Test fun audioAndVideoTypes() {
        for ((ext,mime) in mapOf("MP3" to "audio/mpeg", "wav" to "audio/wav", "ogg" to "audio/ogg",
            "opus" to "audio/ogg", "oga" to "audio/ogg", "m4a" to "audio/mp4", "flac" to "audio/flac",
            "aac" to "audio/aac", "mp4" to "video/mp4", "webm" to "video/webm", "m4v" to "video/mp4")) {
            assertEquals(mime,ai.opencode.infinite.playbackMime(ext))
        }
        assertNull(ai.opencode.infinite.playbackMime("txt"))
    }
}
