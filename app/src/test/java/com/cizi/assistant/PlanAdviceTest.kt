package com.cizi.assistant

import com.cizi.assistant.domain.PlanAdvice
import com.cizi.assistant.domain.Rank
import com.cizi.assistant.domain.Task
import org.junit.Assert.*
import org.junit.Test

class PlanAdviceTest {
    @Test fun noSavedActivitiesProducesNoPersonalSuggestion() {
        assertTrue(PlanAdvice.from(emptyList(),emptyList(),600).isEmpty())
    }

    @Test fun onlyActualUnfinishedActivitiesDriveSuggestions() {
        val first=Task("Synthetic A",660,Rank.HIGH)
        val second=Task("Synthetic B",680,Rank.NORMAL)
        val next=Task("Synthetic C",480,Rank.NORMAL)
        val advice=PlanAdvice.from(listOf(first,second),listOf(next),600)
        assertEquals(3,advice.size)
        assertEquals(first,(advice[0] as PlanAdvice.UpcomingPriority).task)
        assertEquals(second,(advice[1] as PlanAdvice.CloseActivities).second)
        assertEquals(next,(advice[2] as PlanAdvice.EarlyTomorrow).task)
        assertTrue(PlanAdvice.from(listOf(first.copy(done=true)),emptyList(),600).isEmpty())
    }
}
