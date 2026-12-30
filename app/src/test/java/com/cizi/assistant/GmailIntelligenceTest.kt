package com.cizi.assistant

import com.cizi.assistant.gmail.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime

class GmailIntelligenceTest {
    @Test fun officialHiringAndUnofficialRumourAreSeparated() {
        val official=MailItem("1","hr@example.test","Accenture onboarding action required","Complete forms",0,true)
        val rumour=MailItem("2","Reddit forum","Accenture onboarding confirmed","Rumour",0,false)
        assertEquals(MailPriority.CRITICAL,GmailPolicy.classify(official).priority)
        assertEquals(MailPriority.ROUTINE,GmailPolicy.classify(rumour).priority)
    }
    @Test fun summaryUsesOnlyUnreadCountsAndExtractsActions() {
        val items=listOf(MailItem("1","hr","Interview invitation","Please review",0,true),MailItem("2","store","Sale","Discount",0,false),MailItem("3","x","old","",0,false,false))
        val summary=GmailPolicy.summarize(items)
        assertEquals(2,summary.unreadCount); assertEquals(1,summary.important); assertEquals(1,summary.promotions)
        assertTrue(summary.actions.contains("Review interview details"))
    }
    @Test fun briefingsUseSevenTwoAndNine() {
        assertEquals(LocalDateTime.of(2026,12,30,7,0),GmailPolicy.nextBriefing(LocalDateTime.of(2026,12,29,21,1)))
        assertEquals(14,GmailPolicy.nextBriefing(LocalDateTime.of(2026,12,29,8,0)).hour)
    }
    @Test fun briefingSchedulesAtLocalHoursAndDeduplicates() {
        assertEquals(listOf(7,14,21), GmailBriefingScheduler.hours)
        assertEquals(LocalDateTime.of(2026,12,30,7,0), GmailBriefingScheduler.nextAt(7,LocalDateTime.of(2026,12,29,21,1)))
        assertEquals(LocalDateTime.of(2026,12,30,14,0), GmailBriefingScheduler.nextAt(14,LocalDateTime.of(2026,12,30,7,0)))
        assertTrue(BriefingDeliveryPolicy.shouldDeliver(true,null,"2026-12-30"))
        assertFalse(BriefingDeliveryPolicy.shouldDeliver(true,"2026-12-30","2026-12-30"))
        assertFalse(BriefingDeliveryPolicy.shouldDeliver(false,null,"2026-12-30"))
    }
}
