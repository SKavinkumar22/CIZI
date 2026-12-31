package com.cizi.assistant.ui

import android.graphics.drawable.GradientDrawable
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.widget.*
import com.cizi.assistant.R
import com.cizi.assistant.domain.*
import com.cizi.assistant.voice.Phase
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

fun MainActivity.stamp(day:LocalDate)=day.format(DateTimeFormatter.ofPattern("EEE, d MMM",resources.configuration.locales[0]))
fun MainActivity.time(minute:Int)= LocalTime.of(minute/60,minute%60).format(
    DateTimeFormatter.ofPattern(if(DateFormat.is24HourFormat(this)) "HH:mm" else "h:mm a",resources.configuration.locales[0]))

fun MainActivity.onboarding(){
    wordmark(label(top,"",weight=true))
    val skip=label(top,s(R.string.skip),16,sub,true,center=true)
    skip.minHeight=dp(48);skip.minWidth=dp(64)
    style(skip,shape(tint(sub,15)))
    skip.setOnClickListener { prefs.onboarded=true; render() }
    put(page,Aurora(this,!motion,false),152)
    label(page,s(R.string.tagline),23,ink,true,center=true)
    label(page,s(R.string.intro),16,sub,gap=12,center=true)
    val profile=card()
    label(profile,s(R.string.profile),14,accentColor,true)
    val box=field(profile,R.string.name)
    box.filters=arrayOf(android.text.InputFilter.LengthFilter(32))
    box.setText(prefs.name)
    action(profile,R.string.theme) {
        prefs.name=box.text.toString()
        choose(R.string.theme,themeNames,prefs.option("theme")) { prefs.select("theme",it);render(true) }
    }.text=s(R.string.choice,s(R.string.theme),themeNames[prefs.option("theme")])
    label(page,s(R.string.local),14,sub,gap=16)
    action(page,R.string.begin,true,18) {
        prefs.name=box.text.toString()
        prefs.onboarded=true
        render()
    }
}

fun MainActivity.orb(){
    val visual=Aurora(this,!motion,prefs.option("voice")==1)
    put(page,visual,if(state.screen==Screen.CHAT) 132 else if(resources.configuration.screenHeightDp < 640) 148 else 192)
    if(state.screen==Screen.HOME){
        if(motion) visual.phase=Phase.GREETING
        visual.contentDescription=s(R.string.open_chat)
        visual.isFocusable=true
        visual.setOnClickListener { open(Screen.CHAT) }
        action(page,R.string.talk_to,true,0){open(Screen.CHAT)}.apply {
            (layoutParams as LinearLayout.LayoutParams).setMargins(dp(if(wide)8 else 48),0,dp(if(wide)8 else 48),0)
        }
    } else visual.phase=Phase.OFFLINE
    label(page,s(R.string.open_chat),13,sub,gap=6,center=true)
}

fun MainActivity.home(){
    val now=LocalTime.now()
    val date=LocalDate.now()
    val greeting=s(listOf(R.string.morning,R.string.afternoon,R.string.evening)[Session.greeting(now.hour).ordinal])
    label(page,stamp(date).uppercase(resources.configuration.locales[0]),12,sub,true,10,center=true).letterSpacing=.1f
    label(page,if(prefs.name.isBlank())greeting else s(R.string.greeting,greeting,prefs.name),27,ink,true,5,center=true)
    val part=Session.greeting(now.hour).ordinal
    label(page,s(listOf(R.string.greet_am,R.string.greet_pm,R.string.greet_eve)[part]),15,sub,gap=6,center=true)
    orb()
    val today=state.tasks[date].orEmpty().sortedBy { it.minute }
    val upcoming=today.filter { !it.done && it.minute>=now.hour*60+now.minute }
    var actions=row(gap=14)
    for ((i,dest) in listOf(Screen.PLANNER,Screen.PLANNER,Screen.ALARMS,Screen.CHAT).withIndex()) {
        if(wide && i==2) actions=row(gap=6)
        val tile=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER;minimumHeight=dp(64)}
        val image=ImageView(this)
        image.setImageResource(listOf(R.drawable.ic_plus,R.drawable.ic_planner,R.drawable.ic_alarms,R.drawable.ic_chat)[i])
        image.setColorFilter(ink)
        put(tile,image,24,24)
        label(tile,s(listOf(R.string.task,R.string.planner,R.string.alarm,R.string.talk)[i]),13,ink,true,5,center=true)
        style(tile,glass(ink))
        tile.setOnClickListener {
            if(i<2) state.day=date
            open(dest)
            if(i==0) editor(false)
        }
        put(actions,tile,w=0,weight=1f,gap=if(i%2==0 && wide || i==0)0 else 8)
    }
    val hero=card(14)
    val line=row(hero)
    val info=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
    put(line,info,w=0,weight=1f)
    label(info,s(R.string.todays),19,ink,true)
    label(info,s(R.string.summary,today.count{it.done},today.size),15,sub,gap=6)
    if(today.isNotEmpty())put(line,Dial(this,today.count{it.done}*100/today.size,light),64,64)
    label(hero,s(listOf(R.string.brief,R.string.brief_pm,R.string.brief_eve)[part]),16,accentColor,true,10)
    val past=state.overdue(date,now.hour*60+now.minute)
    if(past>0)label(hero,s(R.string.past_open,past),14,sub,gap=6)
    upcoming.firstOrNull()?.let { label(hero,s(R.string.next_activity)+" · "+time(it.minute)+"  "+it.title,15,ink,gap=6) }
    if(upcoming.isEmpty() && past==0) label(hero,s(when {
        today.isEmpty()->R.string.brief_empty
        today.all { it.done }->R.string.suggest_done
        else->R.string.suggest_open
    }),14,sub,gap=6)
    style(hero,hero.background)
    hero.setOnClickListener { state.day=date;open(Screen.PLANNER) }
    weatherContextCard(page,date)
    if(today.isNotEmpty()) heading(R.string.upcoming)
    today.take(3).forEach { task ->
        val item=row(gap=12)
        label(item,time(task.minute),14,sub,true)
        val dot=View(this)
        dot.background=shape(if(task.done)sub else priorityColor(task.rank),5)
        put(item,dot,9,9,gap=14)
        label(item,if(task.done)"✓ "+task.title else task.title,16,if(task.done)sub else ink,true,14,true)
    }
    if(today.size>3)action(page,R.string.view){state.day=date;open(Screen.PLANNER)}
    heading(R.string.smart)
    val next=(0..1).firstOrNull { it !in state.decisions }
    label(page,s(when(next){0->R.string.focus;1->R.string.prep;else->R.string.reviewed}),16,sub,gap=8)
    action(page,R.string.view){open(Screen.INSIGHTS)}
    heading(R.string.tools)
    listOf(Screen.MAIL,Screen.MEMORY,Screen.TRAVEL,Screen.WEATHER,Screen.ANALYTICS).chunked(2).forEach { pair ->
        val line=row(gap=8,stack=wide)
        pair.forEachIndexed { i,dest->
            action(line,titles[dest.ordinal],false,8*i){open(dest)}.apply {
                setCompoundDrawablesRelativeWithIntrinsicBounds(0,icons[dest.ordinal],0,0)
                compoundDrawableTintList=android.content.res.ColorStateList.valueOf(sub)
                compoundDrawablePadding=dp(4)
            }
        }
    }
}