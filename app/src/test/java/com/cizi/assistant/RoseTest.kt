package com.cizi.assistant

import android.content.SharedPreferences
import com.cizi.assistant.domain.*
import com.cizi.assistant.storage.Preferences
import com.cizi.assistant.ui.Rose
import java.lang.reflect.Proxy
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class RoseTest {
    private val date=LocalDate.of(2026,12,31)
    private val s=Session(date)

    @Test fun restartReadsExistingKeys(){
        val map=mutableMapOf<String,Any>()
        val file=Proxy.newProxyInstance(javaClass.classLoader,
            arrayOf(SharedPreferences::class.java,SharedPreferences.Editor::class.java)){ proxy,method,args->
            when(method.name){
                "edit"->proxy
                "putInt","putString","putBoolean"->{map[args[0] as String]=args[1];proxy}
                "apply"->null
                else->map[args[0]] ?: args[1]
            }
        } as SharedPreferences
        Preferences(file).apply { name="  Rose  ";onboarded=true;select("theme",1);reduced=true }
        val next=Preferences(file)
        assertEquals("Rose",next.name)
        assertTrue(next.onboarded && next.reduced)
        assertTrue(Rose.light(next.option("theme"),false))
        next.select("theme",0)
        assertFalse(Rose.light(Preferences(file).option("theme"),true))
    }
    @Test fun systemThemeAndReducedMotion(){
        assertTrue(Rose.light(2,true))
        assertFalse(Rose.light(2,false))
        assertFalse(Rose.animate(false,false))
        assertFalse(Rose.animate(true,true))
        assertTrue(Rose.animate(false,true))
    }
    @Test fun keyboardInsetsAndCompactLayout(){
        assertEquals(600,Rose.inset(96,600))
        assertEquals(96,Rose.inset(96,0))
        assertTrue(Rose.compact(320,1f))
        assertTrue(Rose.compact(360,1.4f))
        assertFalse(Rose.compact(360,1f))
    }
    @Test fun quickActionAndBack(){
        s.open(Screen.CHAT)
        s.draft="note"
        s.open(Screen.MEMORY)
        assertTrue(s.back())
        assertEquals(Screen.CHAT,s.screen)
        assertEquals("note",s.draft)
    }
    @Test fun sortedEditKeepsCheckAndRejectsConflicts(){
        s.add("later",600,Rank.NORMAL)
        s.add("early",300,Rank.LOW)
        val first=s.schedule().first()
        first.done=true
        assertFalse(s.edit(first,"test",600,Rank.LOW))
        assertTrue(s.edit(first," revised ",700,Rank.HIGH))
        assertEquals(Task("revised",700,Rank.HIGH,true),s.schedule().last())
        assertFalse(s.edit(first,"stale",200,Rank.LOW))
        s.tasks[date]?.remove(s.schedule().last())
        assertEquals("later",s.schedule().single().title)
    }
    @Test fun pastDueIsNotComplete(){
        s.add("first",500,Rank.LOW)
        assertEquals(0,s.overdue(date,500))
        assertEquals(1,s.overdue(date,501))
        s.schedule().first().done=true
        assertEquals(0,s.overdue(date,501))
    }
    @Test fun calendarRangesCrossYear(){
        for(i in listOf(-20L,0L,1L,5L)){
            s.day=date.plusDays(i);s.add("sample",600,Rank.NORMAL)
        }
        assertEquals(setOf(date),s.periodData(date).keys)
        s.period=1
        assertEquals(setOf(date,date.plusDays(1)),s.periodData(date).keys)
        s.period=2
        assertEquals(setOf(date,date.minusDays(20)),s.periodData(date).keys)
    }
    @Test fun disabledAlarmStaysDisabled(){
        s.saveAlarm(null,600,"Work")
        s.alarms.first().enabled=false
        assertTrue(s.saveAlarm(0,720,"Lunch"))
        assertFalse(s.alarms.first().enabled)
        s.alarms.removeAt(0)
        assertTrue(s.alarms.isEmpty())
    }
    @Test fun failedReplyAndRecovery(){
        assertTrue(s.submit("Hello"))
        assertTrue(s.waiting)
        assertFalse(s.submit("repeat"))
        s.finish(null)
        assertTrue(s.error && !s.waiting)
        s.waiting=true
        s.finish("Demo")
        assertFalse(s.error || s.waiting)
        assertEquals(2,s.messages.size)
    }
}