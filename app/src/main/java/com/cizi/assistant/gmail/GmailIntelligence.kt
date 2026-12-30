package com.cizi.assistant.gmail

import java.time.LocalDateTime

/** Read-only Gmail boundary. Implementations must be explicitly authorized by the user. */
data class MailItem(val id:String,val sender:String,val subject:String,val snippet:String,val receivedAt:Long,
    val official:Boolean=false,val unread:Boolean=true)
enum class MailPriority { CRITICAL, IMPORTANT, ROUTINE, PROMOTION }
data class ClassifiedMail(val item:MailItem,val priority:MailPriority,val action:String?)
data class MailSummary(val unreadCount:Int,val important:Int,val routine:Int,val promotions:Int,
    val actions:List<String>,val highlights:List<String>)
interface ReadOnlyMailSource { fun unread(max:Int):List<MailItem> }
object GmailPolicy {
    fun classify(mail:MailItem):ClassifiedMail {
        val text=(mail.subject+" "+mail.snippet).lowercase()
        val priority=when {
            !mail.official && ("reddit" in mail.sender.lowercase() || "forum" in mail.sender.lowercase()) -> MailPriority.ROUTINE
            mail.official && listOf("interview invitation","offer letter","onboarding","action required","deadline").any{text.contains(it)} -> MailPriority.CRITICAL
            listOf("reply requested","please respond","client feedback","project deadline").any{text.contains(it)} -> MailPriority.IMPORTANT
            listOf("sale","discount","newsletter","promotion").any{text.contains(it)} -> MailPriority.PROMOTION
            else -> MailPriority.ROUTINE
        }
        val action=when {
            "interview" in text -> "Review interview details"
            "onboarding" in text -> "Review onboarding steps"
            "reply requested" in text || "please respond" in text -> "Reply to this email"
            "deadline" in text -> "Check the stated deadline"
            else -> null
        }
        return ClassifiedMail(mail,priority,action)
    }
    fun summarize(items:List<MailItem>):MailSummary {
        val classified=items.filter{it.unread}.map(::classify)
        return MailSummary(classified.size,classified.count{it.priority in setOf(MailPriority.CRITICAL,MailPriority.IMPORTANT)},
            classified.count{it.priority==MailPriority.ROUTINE},classified.count{it.priority==MailPriority.PROMOTION},
            classified.mapNotNull{it.action}.distinct(),classified.filter{it.priority==MailPriority.CRITICAL}.take(3).map{it.item.subject})
    }
    fun nextBriefing(now:LocalDateTime):LocalDateTime = listOf(7,14,21).map{now.toLocalDate().atTime(it,0)}
        .firstOrNull{it.isAfter(now)} ?: now.toLocalDate().plusDays(1).atTime(7,0)
}
/** Pure local deduplication rule for scheduled briefing notifications. */
object BriefingDeliveryPolicy {
    fun shouldDeliver(enabled: Boolean, previouslyDeliveredDate: String?, today: String): Boolean =
        enabled && previouslyDeliveredDate != today
}
