package com.cizi.assistant.ui

import android.app.TimePickerDialog
import android.content.res.ColorStateList
import android.text.format.DateFormat
import android.widget.*
import com.cizi.assistant.R
import com.cizi.assistant.alerts.AlertScheduler
import com.cizi.assistant.domain.*
import com.cizi.assistant.notifications.Decision
import java.time.LocalDate
import java.time.LocalTime

private val ranks=listOf(R.string.high,R.string.normal,R.string.low)
private val outcomes=listOf(R.string.approved,R.string.rejected,R.string.postponed)

fun MainActivity.editor(alarm:Boolean, index:Int?=null) {
    val old=index?.takeIf { alarm }?.let { state.alarms[it] }
    val task=index?.takeUnless { alarm }?.let { state.schedule()[it] }
    var minute=old?.minute ?: task?.minute ?: if(alarm) 420 else 600
    var priority=task?.rank ?: Rank.NORMAL
    var date=task?.startDate ?: state.day
    var repeatDays=old?.repeatDays ?: task?.repeatDays ?: 0
    var remindBefore=task?.remindBefore ?: 0
    val form=LinearLayout(this).apply {
        orientation=LinearLayout.VERTICAL
        setPadding(dp(18),dp(12),dp(18),dp(14))
        setBackgroundColor(bg)
    }
    val name=field(form,R.string.title)
    name.setText(task?.title ?: old?.label.orEmpty())
    lateinit var clock: TextView
    clock=action(form,R.string.edit) {
        TimePickerDialog(this,dialogTheme,
            { _,h,m->minute=60*h+m;clock.text=time(minute) },minute/60,minute%60,DateFormat.is24HourFormat(this)).show()
    }
    clock.text=time(minute)
    if(!alarm) {
        lateinit var dateButton:TextView
        dateButton=action(form,R.string.calendar){
            android.app.DatePickerDialog(this,dialogTheme,{_,y,m,d->
                date=LocalDate.of(y,m+1,d); dateButton.text=date.toString()
            },date.year,date.monthValue-1,date.dayOfMonth).show()
        }
        dateButton.text=date.toString()
    }
    val repeatChoices=arrayOf("Once", "Every day", "Weekdays")
    val repeatValues=intArrayOf(0,127,31)
    lateinit var repeatButton:TextView
    repeatButton=action(form,R.string.repeat){
        choose(R.string.repeat,repeatChoices,repeatValues.indexOf(repeatDays).coerceAtLeast(0)){
            repeatDays=repeatValues[it]; repeatButton.text=repeatChoices[it]
        }
    }
    repeatButton.text=repeatChoices[repeatValues.indexOf(repeatDays).coerceAtLeast(0)]
    if(!alarm) {
        lateinit var button:TextView
        fun caption()=s(R.string.priority)+" · "+s(ranks[priority.ordinal])
        button=action(form,R.string.priority){
            choose(R.string.priority,ranks.map { s(it) }.toTypedArray(),priority.ordinal) {
                priority=Rank.entries[it];button.text=caption()
            }
        }
        button.text=caption()
        val options=intArrayOf(0,10,30,60)
        val names=arrayOf("No reminder", "10 minutes before", "30 minutes before", "1 hour before")
        lateinit var reminder:TextView
        reminder=action(form,R.string.reminder){
            choose(R.string.reminder,names,options.indexOf(remindBefore).coerceAtLeast(0)) {
                remindBefore=options[it]; reminder.text=names[it]
            }
        }
        reminder.text=names[options.indexOf(remindBefore).coerceAtLeast(0)]
    }
    label(form,s(R.string.local_schedule_note),13,sub,gap=8)
    val modal=dialog().setTitle(if(task!=null)R.string.edit_task else if(!alarm)R.string.add else if(old==null)R.string.new_alarm else R.string.edit)
        .setView(ScrollView(this).apply { addView(form) }).setNegativeButton(R.string.cancel,null)
        .setPositiveButton(R.string.save,null).show()
    modal.getButton(-1).setOnClickListener {
        val value=name.text.toString().trim()
        if(value.isBlank() || value.length>160) { name.error=s(R.string.invalid); return@setOnClickListener }
        if(!alarm && state.scheduleAt(date).any { it.minute==minute && it.id!=task?.id }) {
            name.error=s(R.string.invalid); return@setOnClickListener
        }
        modal.getButton(-1).isEnabled=false
        if(alarm) {
            val proposed=com.cizi.assistant.alarms.Alarm(minute,value,old?.enabled ?: true,
                old?.id ?: 0,repeatDays)
            model.withPlan({ saveAlarm(proposed) }) { result ->
                if(result.isSuccess) {
                    val saved=result.getOrThrow()
                    if(index==null) state.alarms.add(saved) else state.alarms[index]=saved
                    runCatching { AlertScheduler.alarm(this,saved) }
                    requestAlertPermissionIfNeeded()
                    requestExactAlarmAccessIfNeeded()
                    modal.dismiss();render(true)
                } else {
                    modal.getButton(-1).isEnabled=true
                    android.widget.Toast.makeText(this,R.string.plan_save_error,android.widget.Toast.LENGTH_LONG).show()
                }
            }
        } else {
            val proposed=Task(value,minute,priority,task?.done ?: false,task?.id ?: 0,date,
                repeatDays,remindBefore)
            model.withPlan({ saveTask(proposed) }) { result ->
                if(result.isSuccess) {
                    val saved=result.getOrThrow()
                    state.putPlannedTask(saved)
                    runCatching { AlertScheduler.task(this,saved) }
                    if(saved.remindBefore>0) {
                        requestAlertPermissionIfNeeded()
                        requestExactAlarmAccessIfNeeded()
                    }
                    modal.dismiss();render(true)
                } else {
                    modal.getButton(-1).isEnabled=true
                    android.widget.Toast.makeText(this,R.string.plan_save_error,android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}

fun MainActivity.progress(tasks:List<Task>):()->Unit {
    val count=tasks.count { it.done }
    val c=card()
    val summary=label(c,s(R.string.summary,count,tasks.size),17,ink,true)
    summary.accessibilityLiveRegion=android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE
    val bar=ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal)
    bar.max=tasks.size.coerceAtLeast(1)
    bar.progress=count
    bar.progressTintList=ColorStateList.valueOf(accentColor)
    bar.progressBackgroundTintList=ColorStateList.valueOf(tint(sub,60))
    put(c,bar,16,gap=8)
    return {
        val done=tasks.count { it.done }
        bar.setProgress(done,motion)
        summary.text=s(if(done>0 && done==tasks.size) R.string.summary_complete else R.string.summary,
            done,tasks.size)
    }
}

private fun MainActivity.confirmRemoval(remove:()->Unit){
    dialog().setMessage(R.string.remove_prompt).setNegativeButton(R.string.cancel,null)
        .setPositiveButton(R.string.remove){_,_->remove()}.show()
}

fun MainActivity.planner(){
    val dates=row(gap=10)
    fun change(offset:Long) { state.day=state.day.plusDays(offset);render() }
    icon(dates,R.drawable.ic_back,R.string.previous){change(-1)}
    label(dates,stamp(state.day)+"  ▾",17,ink,true,gap=4,weight=true,center=true).apply {
        minHeight=dp(48)
        contentDescription=s(R.string.calendar)+" "+state.day
        style(this,shape(tint(accentColor,12)))
        setOnClickListener {
            val d=state.day
            android.app.DatePickerDialog(this@planner,dialogTheme,{_,y,m,n->
                state.day=LocalDate.of(y,m+1,n);render()
            },d.year,d.monthValue-1,d.dayOfMonth).show()
        }
    }
    icon(dates,R.drawable.ic_next,R.string.next){change(1)}
    if(state.day!=LocalDate.now()) action(page,R.string.today){state.day=LocalDate.now();render()}
    val list=state.schedule()
    weatherContextCard(page,state.day)
    val refresh=progress(list)
    action(page,R.string.add,true,14){editor(false)}
    label(page,s(R.string.local_schedule_note),13,sub,gap=12)
    if(list.isEmpty()) label(page,s(R.string.none),17,sub,gap=36,center=true)
    for((index,t) in list.withIndex()){
        val entry=row().apply { gravity=android.view.Gravity.TOP }
        val accent=priorityColor(t.rank)
        val track=FrameLayout(this)
        track.addView(android.view.View(this).apply {setBackgroundColor(tint(accent,75))},
            FrameLayout.LayoutParams(dp(2),-1,android.view.Gravity.CENTER))
        track.addView(android.view.View(this).apply {background=shape(accent)},
            FrameLayout.LayoutParams(dp(10),dp(10),android.view.Gravity.CENTER))
        put(entry,track,-1,12)
        val box=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            background=glass(accent)
            setPadding(dp(12),dp(4),dp(8),dp(4))
        }
        put(entry,box,w=0,weight=1f,gap=8)
        (box.layoutParams as LinearLayout.LayoutParams).topMargin=dp(8)
        val line=row(box,stack=wide)
        label(line,time(t.minute),16,sub,true,weight=true)
        label(line,s(ranks[t.rank.ordinal]),13,accent,true).apply {
            background=shape(tint(accent,22),12)
            setPadding(dp(8),dp(4),dp(8),dp(4))
        }
        val overdue=label(box,s(R.string.overdue),13,amber,true,4)
        val controls=row(box,stack=wide)
        val check=CheckBox(this).apply {
            text=t.title
            setTextColor(if(t.done)sub else ink)
            textSize=18f
            buttonTintList=ColorStateList.valueOf(accentColor)
            minHeight=dp(48)
            isChecked=t.done
            fun reflect(done:Boolean){
                overdue.visibility=if(t.overdueAt(state.day,java.time.LocalDateTime.now())) android.view.View.VISIBLE else android.view.View.GONE
                setTextColor(if(done)sub else ink)
                paint.isStrikeThruText=done
                invalidate()
            }
            reflect(t.done)
            setOnCheckedChangeListener { _, value->
                isEnabled=false
                model.withPlan({ markDone(t,state.day,value) }) { result ->
                    if(result.getOrDefault(false)) {
                        t.done=value
                        state.markPlannedDone(t,state.day,value)
                        runCatching { AlertScheduler.task(this@planner,t.copy(done=value),
                            if(value) setOf(t.id to state.day) else emptySet()) }
                        reflect(value); refresh(); confirmTouch()
                    } else android.widget.Toast.makeText(this@planner,R.string.plan_save_error,
                        android.widget.Toast.LENGTH_LONG).show()
                    render(true)
                }
            }
        }
        put(controls,check,w=if(wide)-1 else 0,weight=if(wide)0f else 1f)
        val buttons=if(wide)row(controls) else controls
        icon(buttons,R.drawable.ic_pencil,R.string.edit_task){editor(false,index)}.contentDescription=s(R.string.edit_task)+" · "+t.title
        icon(buttons,R.drawable.ic_trash,R.string.remove){confirmRemoval {
            model.withPlan({ deleteTask(t.id) }) { result ->
                if(result.getOrDefault(false)) {
                    AlertScheduler.cancel(this,"task",t.id)
                    state.removePlannedTask(t.id);render(true)
                }
                else android.widget.Toast.makeText(this,R.string.plan_save_error,android.widget.Toast.LENGTH_LONG).show()
            }
        }}.contentDescription=s(R.string.remove)+" · "+t.title
    }
    link(Screen.ANALYTICS)
}

fun MainActivity.insights(){
    val filters=row(gap=10,stack=wide)
    listOf(R.string.today,R.string.week,R.string.month).forEachIndexed { i,id->
        action(filters,id,i==state.period,if(i==0)0 else 4){state.period=i;render()}.isSelected=i==state.period
    }
    val data=state.periodData(LocalDate.now())
    val tasks=data.values.flatten()
    val stats=card()
    val done=tasks.count { it.done }
    if(tasks.isEmpty()) label(stats,s(R.string.no_stats),16,sub)
    else {
        val meter=row(stats,stack=wide)
        put(meter,Dial(this,100*done/tasks.size,light),72,if(wide)-1 else 72)
        val info=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        if(wide) put(meter,info,gap=8) else put(meter,info,w=0,weight=1f,gap=12)
        label(info,s(R.string.summary,done,tasks.size),17,ink,true,center=wide)
        label(info,s(R.string.days,data.values.count { day->day.any { it.done } }),14,accentColor,gap=4,center=wide)
    }
    label(stats,s(R.string.untracked),14,sub,gap=10)
    weatherContextCard(page,LocalDate.now())
    proactiveScheduleCard(page,LocalDate.now())
    heading(R.string.ai)
    val savedAdvice=PlanAdvice.from(state.scheduleAt(LocalDate.now()),
        state.scheduleAt(LocalDate.now().plusDays(1)),LocalTime.now().let { it.hour*60+it.minute })
    if(savedAdvice.isNotEmpty()) {
        label(page,s(R.string.saved_plan_insight),14,sub,gap=12)
        savedAdvice.forEach { item ->
            val c=card(20)
            label(c,s(when(item) {
                is PlanAdvice.UpcomingPriority -> R.string.priority_soon
                is PlanAdvice.CloseActivities -> R.string.close_activities
                is PlanAdvice.EarlyTomorrow -> R.string.early_tomorrow
            }),18,ink,true)
            label(c,when(item) {
                is PlanAdvice.UpcomingPriority -> s(R.string.priority_soon_detail,item.task.title,time(item.task.minute))
                is PlanAdvice.CloseActivities -> s(R.string.close_activities_detail,item.first.title,item.second.title)
                is PlanAdvice.EarlyTomorrow -> s(R.string.early_tomorrow_detail,item.task.title,time(item.task.minute))
            },15,sub,gap=8)
            action(c,R.string.view){
                state.day=if(item is PlanAdvice.EarlyTomorrow) LocalDate.now().plusDays(1) else LocalDate.now()
                open(Screen.PLANNER)
            }
        }
    }
    label(page,s(R.string.advice),14,sub,gap=12)
    listOf(R.string.focus,R.string.prep).forEachIndexed { i,title ->
        val c=card(20)
        label(c,s(ranks[i]),13,priorityColor(Rank.entries[i]),true)
        label(c,s(title),21,ink,true,10)
        label(c,s(if(i==0)R.string.focus_reason else R.string.prep_reason),16,sub,gap=10)
        val choice=state.decisions[i]
        if(choice==null) {
            val actions=row(c,10,wide)
            listOf(R.string.approve,R.string.reject,R.string.later).forEachIndexed { j,id ->
                action(actions,id,j==0,if(j==0)0 else 5){state.decide(i,Decision.entries[j]);render(true)}
            }
        } else label(c,s(outcomes[choice.ordinal]),16,accentColor,true,16).apply {
            if (choice == Decision.APPROVED) {
                setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_check,0,0,0)
                compoundDrawableTintList=ColorStateList.valueOf(accentColor)
                compoundDrawablePadding=dp(8)
            }
        }
    }
}

fun MainActivity.alarms(){
    val banner=row(gap=8)
    put(banner,ImageView(this).apply { setImageResource(R.drawable.mark) },44,44)
    label(banner,s(R.string.local_alarm_note),14,sub,true,12,true)
    action(page,R.string.new_alarm,true,14){editor(true)}
    val now=LocalTime.now().let { it.hour*60+it.minute }
    if(state.alarms.isEmpty()) label(page,s(R.string.empty_alarm),16,sub,gap=20)
    for ((i,item) in state.alarms.withIndex().sortedBy { (it.value.minute-now+1440)%1440 }) {
        val c=card(18)
        val line=row(c)
        val clock=label(line,time(item.minute),if(wide)24 else 28,if(item.enabled)ink else sub,true,weight=true)
        toggle(line,item.label+" · "+time(item.minute),item.enabled){enabled->
            model.withPlan({ saveAlarm(item.copy(enabled=enabled)) }) { result ->
                if(result.isSuccess) {
                    item.enabled=enabled
                    runCatching { AlertScheduler.alarm(this,item) }
                    clock.setTextColor(if(enabled)ink else sub)
                }
                else android.widget.Toast.makeText(this,R.string.plan_save_error,android.widget.Toast.LENGTH_LONG).show()
                render(true)
            }
        }
        val tools=row(c)
        val symbol=ImageView(this)
        symbol.setImageResource(when(item.minute){
            in 0..539->R.drawable.ic_sun
            in 540..1079->R.drawable.ic_work
            else->R.drawable.ic_moon
        })
        symbol.setColorFilter(amber)
        put(tools,symbol,22,22)
        label(tools,item.label,16,ink,true,8,true)
        icon(tools,R.drawable.ic_pencil,R.string.edit){editor(true,i)}.contentDescription=s(R.string.edit)+" · "+item.label
        icon(tools,R.drawable.ic_trash,R.string.remove){confirmRemoval {
            model.withPlan({ deleteAlarm(item.id) }) { result ->
                if(result.getOrDefault(false)) {
                    AlertScheduler.cancel(this,"alarm",item.id)
                    state.alarms.removeAll { it.id==item.id };render(true)
                }
                else android.widget.Toast.makeText(this,R.string.plan_save_error,android.widget.Toast.LENGTH_LONG).show()
            }
        }}.contentDescription=s(R.string.remove)+" · "+item.label
    }
}

fun MainActivity.toggle(p:LinearLayout,desc:String,value:Boolean,change:(Boolean)->Unit){
    val toggle=Switch(this).apply {
        contentDescription=desc
        isChecked=value
        thumbTintList=ColorStateList.valueOf(if(value)accentColor else sub)
        trackTintList=ColorStateList.valueOf(tint(if(value)accentColor else sub,100))
        setOnCheckedChangeListener { _,b ->
            thumbTintList=ColorStateList.valueOf(if(b)accentColor else sub)
            trackTintList=ColorStateList.valueOf(tint(if(b)accentColor else sub,100))
            confirmTouch()
            if(!motion) jumpDrawablesToCurrentState()
            change(b)
        }
    }
    put(p,toggle,48,64)
}
