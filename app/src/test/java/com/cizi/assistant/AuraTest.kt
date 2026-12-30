package com.cizi.assistant

import com.cizi.assistant.voice.*
import com.cizi.assistant.domain.*
import com.cizi.assistant.ui.Classic
import org.junit.Assert.*
import org.junit.Test

class AuraTest {
    @Test fun smoothTransitions(){
        assertEquals(.5f,Energy.blend(.5f,1f,0))
        assertEquals(.75f,Energy.blend(.5f,1f,120))
        assertEquals(1f,Energy.blend(.5f,1f,260))
    }
    @Test fun accessibleActiveStates(){
        assertTrue(Classic.compact(320,1f))
        assertTrue(Classic.compact(400,1.3f))
        assertEquals(460,Classic.inset(100,460))
        assertEquals(listOf(Screen.HOME,Screen.PLANNER,Screen.INSIGHTS,Screen.ALARMS,Screen.SETTINGS),Screen.entries.take(5))
    }
    @Test fun noBackgroundFrames(){
        assertTrue(Energy.active(true,true,true,true,Phase.IDLE,0))
        for(i in 0..3) assertFalse(Energy.active(i!=0,i!=1,i!=2,i!=3,Phase.IDLE,0))
    }
    @Test fun greetingReturnsToIdle(){
        assertEquals(Phase.GREETING,Energy.phaseAt(Phase.GREETING,100))
        assertEquals(Phase.IDLE,Energy.phaseAt(Phase.GREETING,1200))
    }
    @Test fun safeMicrophoneRange(){
        for(p in listOf(Phase.LISTENING,Phase.SPEAKING)){
            assertTrue(Energy.strength(p,0,1f)>Energy.strength(p,0,0f))
            assertEquals(Energy.strength(p,0,0f),Energy.strength(p,0,Float.NaN))
            assertEquals(Energy.strength(p,0,1f),Energy.strength(p,0,2f))
        }
    }
    @Test fun dimAndSleep(){
        assertTrue(Energy.strength(Phase.OFFLINE,0,0f)<1f)
        assertTrue(Energy.strength(Phase.SLEEP,1200,0f)<.1f)
        assertFalse(Energy.active(true,true,true,true,Phase.SLEEP,1200))
    }
    @Test fun frameBudgetAndAccessibility(){
        assertEquals(33L,Energy.interval(true))
        assertEquals(16L,Energy.interval(false))
        assertFalse(Classic.animate(true,true))
        assertTrue(Classic.touch>=48)
    }
    @Test fun chatReturnsToDashboard(){
        val session=Session()
        session.open(Screen.CHAT)
        session.submit("test")
        assertFalse(session.submit("duplicate"))
        session.finish(null)
        assertTrue(session.error && session.back())
        assertEquals(Screen.HOME,session.screen)
    }
}