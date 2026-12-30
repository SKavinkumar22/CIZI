package com.cizi.assistant

import com.cizi.assistant.domain.*
import com.cizi.assistant.data.DemoRepository
import com.cizi.assistant.notifications.Decision
import com.cizi.assistant.providers.*
import com.cizi.assistant.security.Policy
import org.junit.Test
import org.junit.Assert.*

class SessionTest {
    private val s = Session()
    @Test fun primaryBack() {
        for (page in Screen.entries.take(5).drop(1)) {
            s.open(page)
            assertTrue(s.back())
            assertEquals(Screen.HOME,s.screen)
        }
        assertFalse(s.back())
    }
    @Test fun contextBack() {
        for (page in Screen.entries.drop(5)) {
            s.open(Screen.SETTINGS)
            s.open(page)
            s.open(page)
            assertTrue(s.back())
            assertEquals(Screen.SETTINGS,s.screen)
        }
    }
    @Test fun invalidTask() {
        assertFalse(s.add(" ", 45, Rank.NORMAL))
        assertFalse(s.add("Test", 1440, Rank.HIGH))
    }
    @Test fun timeOrder() {
        s.add("B", 500, Rank.NORMAL)
        s.add("A", 300, Rank.LOW)
        assertFalse(s.add("C",300,Rank.HIGH))
        assertEquals("A",s.schedule().first().title)
    }
    @Test fun separateDays() {
        s.add("Read",10,Rank.LOW)
        s.schedule().first().done=true
        s.day=s.today.plusDays(1)
        assertTrue(s.schedule().isEmpty())
        s.day=s.today
        assertTrue(s.schedule().first().done)
    }
    @Test fun decisions() {
        Decision.entries.forEach { choice ->
            val demo = Session()
            assertTrue(demo.decide(0,choice))
            assertFalse(demo.decide(0,choice))
            assertEquals(choice,demo.decisions[0])
            assertTrue(demo.tasks.isEmpty())
        }
    }
    @Test fun editAlarm() {
        assertTrue(s.saveAlarm(null,300,"A"))
        s.alarms[0].enabled=false
        assertTrue(s.saveAlarm(0,310,"B"))
        assertFalse(s.alarms.single().enabled)
        assertFalse(s.saveAlarm(null,310,"C"))
    }
    @Test fun chat() {
        assertFalse(s.submit(" "))
        assertTrue(s.submit("Hello"))
        assertFalse(s.submit("again"))
        s.finish(null)
        assertTrue(s.error)
        s.waiting=true
        s.finish("sample")
        assertFalse(s.error)
        assertEquals(2,s.messages.size)
    }
    @Test fun submittedTurnCanBeDispatchedOnceAndRetriedAfterFailure() {
        val session=Session()
        assertTrue(session.submit("synthetic test"))
        assertTrue(session.waiting)
        assertFalse(session.requestActive)
        assertTrue(session.beginRequest())
        assertTrue(session.requestActive)
        assertFalse(session.beginRequest())
        session.finish(null)
        assertTrue(session.error)
        assertFalse(session.waiting)
        assertFalse(session.requestActive)
        assertTrue(session.beginRequest())
        assertFalse(session.beginRequest())
        session.finish("Synthetic response")
        assertFalse(session.error)
        assertFalse(session.requestActive)
        assertEquals("Synthetic response",session.messages.last().text)
    }
    @Test fun geminiReplyCarriesDistinctProvenance() {
        val session = Session()
        assertTrue(session.submit("வணக்கம்"))
        assertTrue(session.beginRequest())
        session.finish("வணக்கம்!", fromGemini = true)
        assertFalse(session.messages.first().fromGemini)
        assertTrue(session.messages.last().fromGemini)
        assertFalse(session.waiting)
        assertFalse(session.submit("  "))
        assertTrue(session.submit("Preview"))
        session.finish("Local preview")
        assertFalse(session.messages.last().fromGemini)
    }

    @Test fun clearConversationResetsDispatchState() {
        val session=Session()
        assertTrue(session.submit("synthetic test"))
        assertTrue(session.beginRequest())
        session.clearConversation()
        assertTrue(session.messages.isEmpty())
        assertFalse(session.waiting)
        assertFalse(session.requestActive)
        assertFalse(session.error)
        assertFalse(session.beginRequest())
    }
    @Test fun localOnly() {
        assertFalse(Policy.networkAllowed || Policy.microphoneAllowed)
        assertEquals(Reply.GENERIC,demoReply("set an alarm"))
        assertEquals(Reply.PLAN,demoReply("Today"))
    }
    @Test fun greetings() {
        assertEquals(Greeting.MORNING, Session.greeting(11))
        assertEquals(Greeting.AFTERNOON, Session.greeting(12))
        assertEquals(Greeting.EVENING, Session.greeting(17))
    }
    @Test fun fixtures() {
        val demo = DemoRepository.seed(List(6) {"Demo $it"})
        assertEquals(3,demo.schedule().size)
        assertEquals(2,demo.alarms.size)
    }
}
