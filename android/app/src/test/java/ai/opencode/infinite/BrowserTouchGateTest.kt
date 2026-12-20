package ai.opencode.infinite

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserTouchGateTest {
    @Test fun userSwitchControlsForegroundAndBackground() {
        for (bg in listOf(true,false)) {
            assertFalse(browserAllowed(false,bg,false))
            assertFalse(browserAllowed(false,bg,true))
            assertTrue(browserAllowed(true,bg,true))
        }
        assertTrue(browserAllowed(true,true,false))
        assertFalse(browserAllowed(true,false,false))
    }

    private val pane = BrowserSlot(.4f,.1f,.95f,.9f)
    private val gate = BrowserTouchGate()

    @Test fun boundariesAndResizes() {
        for ((w,h) in listOf(2560 to 1192,1600 to 2152,1000 to 500)) {
            fun hit(x:Float,y:Float) = gate.filter(true,false,pane,x*w,y*h,w,h)
            assertFalse(hit(.2f,.5f)) // chat
            assertFalse(hit(.6f,.05f)) // strip
            assertTrue(hit(.4f,.1f))
            assertTrue(hit(.65f,.55f))
            assertTrue(hit(.94f,.89f))
            assertFalse(hit(.95f,.5f))
            assertFalse(hit(.6f,.9f))
        }
    }

    @Test fun streamKeepsItsOwnerUntilUpOrCancel() {
        assertTrue(gate.filter(true,false,pane,600f,500f,1000,1000))
        assertTrue(gate.filter(false,false,pane,0f,0f,1000,1000))
        assertTrue(gate.filter(false,true,null,0f,0f,1000,1000))
        assertFalse(gate.filter(true,false,null,600f,500f,1000,1000))
        assertFalse(gate.filter(false,true,pane,600f,500f,1000,1000))
        assertFalse(gate.filter(true,false,BrowserSlot(0f,0f,0f,0f),600f,500f,1000,1000))
    }
}
