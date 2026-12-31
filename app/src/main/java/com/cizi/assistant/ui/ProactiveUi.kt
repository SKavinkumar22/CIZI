package com.cizi.assistant.ui

import android.widget.LinearLayout
import com.cizi.assistant.R
import com.cizi.assistant.travel.DailyScheduleSummary
import com.cizi.assistant.travel.PreparationChecklist
import java.time.LocalDate
import java.time.LocalTime

/** Local schedule-only guidance. It does not contact an AI or location provider. */
fun MainActivity.proactiveScheduleCard(parent: LinearLayout, date: LocalDate) {
    val tasks = state.scheduleAt(date)
    val now = LocalTime.now()
    val summary = DailyScheduleSummary.from(tasks, now.hour * 60 + now.minute)
    val panel = card(16)
    label(panel, s(R.string.daily_summary, summary.total, summary.completed, summary.overdue),
        14, sub, true)
    val next = summary.next
    if (next == null) {
        label(panel, s(R.string.assistant_empty), 14, sub, gap = 6)
    } else {
        label(panel, s(R.string.assistant_next, next.title, time(next.minute)), 15, ink, true, gap = 6)
        label(panel, s(R.string.assistant_checklist), 13, accentColor, true, gap = 4)
        PreparationChecklist.forTitle(next.title).take(3).forEach {
            label(panel, "• $it", 13, sub, gap = 2)
        }
    }

}
