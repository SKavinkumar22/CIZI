package com.cizi.assistant.ui

import android.text.InputFilter
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.widget.*
import androidx.core.widget.doAfterTextChanged
import com.cizi.assistant.R
import com.cizi.assistant.domain.*
import com.cizi.assistant.providers.*
import com.cizi.assistant.ai.*
import java.time.LocalDate

import com.cizi.assistant.memory.MemoryIntent
import com.cizi.assistant.memory.respond
import com.cizi.assistant.alerts.AlertScheduler
import com.cizi.assistant.gmail.*

fun MainActivity.settings() {
    val profile=card()
    profile.background=glass(violet)
    label(profile,s(R.string.profile),14,accentColor,true)
    label(profile,prefs.name.ifBlank { s(R.string.name) },22,ink,true,8)
    action(profile,R.string.edit_name) {
        val box=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(16),0,dp(16),dp(16)) }
        val input=field(box,R.string.name)
        input.filters=arrayOf(InputFilter.LengthFilter(32))
        input.setText(prefs.name)
        dialog().setTitle(R.string.edit_name).setView(box).setNegativeButton(R.string.cancel,null)
            .setPositiveButton(R.string.save){_,_->prefs.name=input.text.toString();render(true)}.show()
    }
    fun setting(id:Int,symbol:Int,stack:Boolean=false):LinearLayout {
        val line=row(gap=Classic.step,stack=stack)
        line.background=glass()
        line.minimumHeight=dp(Classic.settingsRow)
        line.setPadding(dp(16),dp(4),dp(16),dp(4))
        label(line,s(id),16,ink,true,weight=true).apply {
            val glyph=getDrawable(symbol)?.mutate()
            glyph?.setBounds(0,0,dp(Classic.settingsIcon),dp(Classic.settingsIcon))
            setCompoundDrawablesRelative(glyph,null,null,null)
            compoundDrawableTintList=android.content.res.ColorStateList.valueOf(sub)
            compoundDrawablePadding=dp(Classic.step)
        }
        return line
    }
    fun option(id:Int,key:String,values:Array<String>){
        val symbol=when(key){
            "language"->R.drawable.ic_chat
            "theme"->R.drawable.ic_moon
            else->R.drawable.ic_wave
        }
        val line=setting(id,symbol,wide)
        style(line,glass())
        label(line,values[prefs.option(key)]+"  ›",15,accentColor,true)
        line.setOnClickListener {
            choose(id,values,prefs.option(key)){
                prefs.select(key,it)
                if(key=="language") recreate() else render(true)
            }
        }
    }
    option(R.string.theme,"theme",themeNames)
    setting(R.string.notifications,R.drawable.ic_bell).apply {
        style(this,glass())
        label(this,"›",24,sub)
        setOnClickListener { notices() }
    }
    heading(R.string.voice_language)
    option(R.string.language,"language", arrayOf("English","தமிழ்"))
    val reduce=setting(R.string.reduce,R.drawable.ic_settings)
    toggle(reduce,s(R.string.reduce),prefs.reduced){prefs.reduced=it;render(true)}
    option(R.string.voice,"voice",arrayOf(s(R.string.calm),s(R.string.bright)))
    label(page,s(R.string.style_note),14,sub,gap=10)
    voiceSettings()
    heading(R.string.services)
    label(page,s(R.string.offline),14,sub,gap=6)
    listOf(Screen.MAIL,Screen.TRAVEL,Screen.WEATHER,Screen.MEMORY,Screen.ANALYTICS,Screen.CHAT).forEach { link(it) }
    heading(R.string.privacy)
    label(page,s(R.string.local),15,sub,gap=8)
    heading(R.string.storage)
    label(page, s(R.string.backup_scope), 13, sub, gap = 6)
    action(page, R.string.backup_create) { promptBackupCreate() }
    action(page, R.string.backup_restore) {
        choosePersonalBackupToRestore()
    }
    label(page,s(R.string.demo_only),14,sub,gap=8)
    action(page,R.string.clear) {
        dialog().setMessage(R.string.confirm).setNegativeButton(R.string.cancel,null)
            .setPositiveButton(R.string.clear){_,_->prefs.clear();model.reset();recreate()}.show()
    }
    heading(R.string.brand_info)
    label(page,s(R.string.edition),16,accentColor,true,12)
    heading(R.string.ai_connection)
    val aiCard=card(8)
    label(aiCard,if(model.hasKey()) s(R.string.ai_connected) else s(R.string.ai_not_connected),15,
        if(model.hasKey()) accentColor else sub,true)
    label(aiCard,s(R.string.ai_connection_body),14,sub,gap=8)
    label(aiCard,"${s(R.string.ai_model)}: ${model.aiConfig.model}",14,ink,gap=8)
    label(aiCard,s(R.string.ai_usage,model.aiConfig.requestCount,model.aiConfig.successCount),13,sub,gap=8)
    model.aiConfig.lastApiMillis.takeIf { it >= 0 }?.let {
        label(page,s(R.string.chat_api_latency,it),14,sub,gap=6)
    }
    action(page,if(model.hasKey()) R.string.ai_replace_key else R.string.ai_enter_key){
        val box=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(16),0,dp(16),dp(8)) }
        label(box,s(R.string.ai_connection_body),14,sub)
        val key=EditText(this).apply {
            hint=s(R.string.ai_enter_key); contentDescription=hint
            inputType=android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true); setTextColor(ink); setHintTextColor(sub); background=shape(panel,14,tint(sub,80))
            setPadding(dp(12),dp(12),dp(12),dp(12))
        }
        put(box,key,gap=10)
        dialog().setTitle(R.string.ai_enter_key).setView(box).setNegativeButton(R.string.cancel,null)
            .setPositiveButton(R.string.save){_,_->
                try {
                    model.credentials.save(key.text.toString())
                    model.aiConfig.consented=false
                    key.text?.clear()
                    android.widget.Toast.makeText(this,R.string.ai_connected,android.widget.Toast.LENGTH_SHORT).show()
                    render(true)
                } catch (_:Exception) {
                    key.text?.clear()
                    android.widget.Toast.makeText(this,R.string.connection_failed,android.widget.Toast.LENGTH_LONG).show()
                }
            }.show()
    }
    action(page,R.string.ai_choose_model){
        val choices=model.aiConfig.run { GeminiProtocol.supportedModels.map { it + if(it==GeminiProtocol.DEFAULT_MODEL) " · recommended" else "" }.toTypedArray() }
        choose(R.string.ai_model,choices,GeminiProtocol.supportedModels.indexOf(model.aiConfig.model).coerceAtLeast(0)) {
            model.aiConfig.model=GeminiProtocol.supportedModels[it]; render(true)
        }
    }
    action(page,R.string.ai_test){
        if (!state.onlineConversation || !model.aiConfig.consented) {
            android.widget.Toast.makeText(this,R.string.chat_online_needed,android.widget.Toast.LENGTH_LONG).show()
            return@action
        }
        if(model.isRequestRunning()) { android.widget.Toast.makeText(this,R.string.loading,android.widget.Toast.LENGTH_SHORT).show(); return@action }
        if(!model.hasKey()) { android.widget.Toast.makeText(this,R.string.ai_not_connected,android.widget.Toast.LENGTH_SHORT).show(); return@action }
        dialog().setTitle(R.string.ai_test).setMessage(R.string.ai_test_body)
            .setNegativeButton(R.string.cancel,null)
            .setPositiveButton(R.string.ai_test){_,_->
                android.widget.Toast.makeText(this,R.string.loading,android.widget.Toast.LENGTH_SHORT).show()
                model.request(listOf(ChatTurn("user",GeminiProtocol.SYNTHETIC_TEST_PROMPT)),GeminiProtocol.SYNTHETIC_TEST_NAME){ result ->
                    if(!isFinishing && !isDestroyed && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
                        val text=when(result) {
                            is AiResult.Success -> s(R.string.ai_test_success)
                            is AiResult.Failure -> GeminiProtocol.userMessage(result.reason)
                        }
                        dialog().setMessage(text).setPositiveButton(R.string.ok,null).show()
                        render(true)
                    }
                }
            }.show()
    }
    if(model.hasKey()) action(page,R.string.ai_delete_key){
        dialog().setMessage(R.string.ai_delete_confirm).setNegativeButton(R.string.cancel,null)
            .setPositiveButton(R.string.ai_delete_key){_,_->
                try { model.deleteKey(); model.aiConfig.consented=false; render(true) }
                catch (_:Exception) { android.widget.Toast.makeText(this,R.string.connection_failed,android.widget.Toast.LENGTH_LONG).show() }
            }.show()
    }
    action(page,R.string.ai_usage_reset){ model.aiConfig.resetUsage(); render(true) }

}

fun MainActivity.gmailScreen() {
    val activity = this
    heading(R.string.mail)
    val linked = model.gmailVerified()
    val inbox = model.gmailInbox
    label(page, s(if (linked) R.string.gmail_linked else R.string.gmail_not_linked), 14,
        if (linked) accentColor else amber, true, 8)
    label(page, s(R.string.gmail_content_local), 13, sub, gap = 6)
    if (!linked) {
        val consent = card(10)
        label(consent, s(R.string.gmail_no_data), 14, sub)
        action(consent, R.string.gmail_connect, true, 8) {
            dialog().setTitle(R.string.gmail_connect_title).setMessage(R.string.gmail_consent_body)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.gmail_connect) { _, _ -> fetchGmailInbox() }.show()
        }
    } else {
        action(page, R.string.gmail_refresh, true, 8) { fetchGmailInbox() }
        action(page, R.string.gmail_disconnect, false, 4) {
            dialog().setTitle(R.string.gmail_disconnect).setMessage(R.string.gmail_disconnect_confirm)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.gmail_disconnect) { _, _ ->
                    com.cizi.assistant.gmail.GmailAuthorization.revoke(activity) { result ->
                        com.cizi.assistant.gmail.GmailBriefingScheduler.setEnabled(activity, false)
                        model.clearGmailSession()
                        if (state.screen == Screen.MAIL) render(true)
                        result.exceptionOrNull()?.let {
                            android.widget.Toast.makeText(activity, "Local Gmail access cleared. Google revocation could not be confirmed.", android.widget.Toast.LENGTH_LONG).show()
                        }
                    }
                }.show()
        }
    }
    if (model.gmailBusy()) label(page, s(R.string.loading), 14, accentColor, gap = 8)
    if (inbox != null) {
        val summary = GmailPolicy.summarize(inbox.messages)
        val counts = card(12)
        label(counts, s(R.string.gmail_scanned, inbox.scannedCount), 15, ink, true)
        label(counts, s(R.string.gmail_estimate, inbox.unreadEstimate), 13, sub, gap = 4)
        label(counts, "Important: ${summary.important}   Routine: ${summary.routine}   Promotions: ${summary.promotions}", 14, sub, gap = 8)
        label(counts, "Pending actions: ${summary.actions.size}", 14, accentColor, true, gap = 6)
        summary.actions.take(8).forEach { label(counts, "• $it", 13, amber, gap = 3) }
        inbox.messages.map(GmailPolicy::classify).forEach { item ->
            val message = card(8)
            label(message, item.priority.name.lowercase().replaceFirstChar { it.uppercase() }, 12, accentColor, true)
            label(message, item.item.subject, 16, ink, true, gap = 4)
            label(message, item.item.sender, 12, sub, gap = 3)
            if (item.item.snippet.isNotBlank()) label(message, item.item.snippet, 13, sub, gap = 5)
            item.action?.let { label(message, "Action: $it", 13, amber, true, gap = 5) }
        }
    } else if (linked) {
        val empty = card(10)
        label(empty, s(R.string.gmail_no_data), 14, sub)
    }
    val prefs = getSharedPreferences(GmailBriefingScheduler.PREFS, android.content.Context.MODE_PRIVATE)
    val schedule = card(14)
    label(schedule, s(R.string.gmail_briefing_title), 17, ink, true)
    label(schedule, s(R.string.gmail_briefing_description), 13, sub, gap = 5)
    val toggle = Switch(this).apply {
        text = s(R.string.gmail_briefing_enable)
        setTextColor(ink)
        isChecked = prefs.getBoolean(GmailBriefingScheduler.ENABLED, false)
        minHeight = dp(48)
        isEnabled = linked
        setOnCheckedChangeListener { _, checked ->
            if (!GmailBriefingScheduler.setEnabled(activity, checked)) {
                isChecked = false
                android.widget.Toast.makeText(activity, R.string.gmail_connect_first, android.widget.Toast.LENGTH_LONG).show()
            } else if (checked) requestAlertPermissionIfNeeded()
        }
    }
    put(schedule, toggle, gap = 8)
}
private fun MainActivity.gmailScreenContext() = this

fun MainActivity.detail(dest: Screen) {
    if (dest == Screen.MAIL) { gmailScreen(); return }
    if (dest == Screen.MEMORY) { memoryScreen(); return }
    val image=ImageView(this)
    image.setImageResource(icons[dest.ordinal])
    image.setColorFilter(accentColor)
    val intro=card(24)
    put(intro,image,56,gap=8)
    label(intro,s(titles[dest.ordinal]),20,accentColor,true,12,center=true)
    val text=when(dest){
        Screen.MAIL -> R.string.mail_body
        Screen.TRAVEL -> R.string.travel_body
        Screen.MEMORY -> R.string.memory_body
        else -> R.string.today_note
    }
    label(intro,s(text),15,sub,gap=12,center=true)
    val rows=when(dest){
        Screen.MAIL -> listOf(R.string.account to R.string.offline, R.string.email_brief to R.string.unavailable)
        Screen.MEMORY -> listOf(R.string.profile to R.string.on_device, R.string.preferences to R.string.on_device, R.string.conversation_history to R.string.session_only)
        Screen.TRAVEL -> listOf(R.string.location to R.string.unset, R.string.routes to R.string.unavailable, R.string.weather to R.string.unavailable)
        else -> emptyList()
    }
    if(rows.isNotEmpty()){
        val summary=card()
        for((key,value) in rows){
            val line=row(summary,8,wide)
            label(line,s(key),15,ink,true,weight=true)
            label(line,s(value),14,sub)
        }
    }
    if(dest==Screen.ANALYTICS){
        progress(state.tasks[LocalDate.now()].orEmpty())
        action(page,R.string.today){state.day=LocalDate.now();open(Screen.PLANNER)}
    }
    if(dest==Screen.TRAVEL) action(page,R.string.open_navigation) {
        val box=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(16),0,dp(16),dp(8)) }
        val destination=field(box,R.string.destination)
        destination.filters=arrayOf(InputFilter.LengthFilter(120))
        dialog().setTitle(R.string.destination).setView(box)
            .setNegativeButton(R.string.cancel,null)
            .setPositiveButton(R.string.open_navigation) { _,_ ->
                val target=destination.text.toString().trim()
                if(target.isNotBlank()) {
                    val uri=android.net.Uri.parse("geo:0,0?q="+android.net.Uri.encode(target))
                    val intent=android.content.Intent(android.content.Intent.ACTION_VIEW,uri)
                    try { startActivity(intent) }
                    catch (_:android.content.ActivityNotFoundException) {
                        android.widget.Toast.makeText(this,R.string.navigation_unavailable,
                            android.widget.Toast.LENGTH_LONG).show()
                    }
                }
            }.show()
    }
    if(dest==Screen.MEMORY)action(page,R.string.profile){open(Screen.SETTINGS)}
}

private fun MainActivity.executeConfirmedPlanCommand(command: PlanCommand, session: Session) {
    model.withPlan({
        val snapshot=load()
        when(command) {
            is PlanCommand.DeleteTask -> snapshot.tasks.filter { (command.date == null || it.startDate==command.date) && it.title.contains(command.query,true) }
            is PlanCommand.CancelAlarm -> snapshot.alarms.filter { it.label.contains(command.query,true) }
            else -> emptyList<Any>()
        }
    }) { found ->
        val items=found.getOrDefault(emptyList<Any>())
        if(items.size!=1) {
            session.finish("I found ${items.size} matching saved items. Nothing was changed; please use a more specific title.")
            render()
            return@withPlan
        }
        val item=items.single()
        model.withPlan({
            when(item) {
                is Task -> deleteTask(item.id)
                is com.cizi.assistant.alarms.Alarm -> deleteAlarm(item.id)
                else -> false
            }
        }) { deleted ->
            val success=deleted.getOrDefault(false)
            if(success) when(item) {
                is Task -> { AlertScheduler.cancel(this,"task",item.id); session.removePlannedTask(item.id) }
                is com.cizi.assistant.alarms.Alarm -> { AlertScheduler.cancel(this,"alarm",item.id); session.alarms.removeAll { it.id==item.id } }
            }
            val reply=if(!success) "I couldn't change that saved item." else when(item) {
                is Task -> "Deleted ${item.title}."
                is com.cizi.assistant.alarms.Alarm -> "Cancelled ${item.label}."
                else -> "Done."
            }
            session.finish(reply)
            render()
        }
    }
}
fun MainActivity.conversation() {
    val modelState=state
    if (voice.prefs.automatic) voice.initializeTts()
    fun speakAutomatically(reply: String) {
        if (voice.prefs.automatic && state.screen == Screen.CHAT &&
            lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
            voice.speak(reply, prefs.name)
        }
    }
    fun selectMode() {
        if (state.waiting || model.isRequestRunning()) return
        voice.cancel()
        if (state.onlineConversation) {
            dialog().setTitle(R.string.chat_local_only).setMessage(R.string.chat_mode_reset)
                .setNegativeButton(R.string.cancel,null)
                .setPositiveButton(R.string.chat_local_only){_,_->
                    if (state.selectConversationMode(false)) render()
                }.show()
        } else {
            if (!model.hasKey()) {
                dialog().setTitle(R.string.ai_connection).setMessage(R.string.ai_not_connected)
                    .setNegativeButton(R.string.cancel,null)
                    .setPositiveButton(R.string.ai_connection){_,_->open(Screen.SETTINGS)}.show()
                return
            }
            dialog().setTitle(R.string.chat_online_mode)
                .setMessage(s(R.string.chat_mode_reset)+"\n\n"+s(R.string.chat_mode_consent))
                .setNegativeButton(R.string.cancel,null)
                .setPositiveButton(R.string.chat_online_mode){_,_->
                    if (state.selectConversationMode(true, informedConsent=true)) {
                        model.aiConfig.consented=true
                        render()
                    }
                }.show()
        }
    }
    action(page,if(state.onlineConversation) R.string.chat_local_only else R.string.chat_online_mode) {
        selectMode()
    }.isEnabled=!state.waiting
    if(state.messages.isEmpty()) {
        label(page,s(R.string.talk_title),25,ink,true,24,center=true)
        label(page,s(if(state.onlineConversation) R.string.talk_sub_online else R.string.talk_sub),
            16,sub,gap=14,center=true)
        orb()
    }
    for(item in state.messages) {
        val line=row(gap=16)
        line.gravity=if(item.mine) Gravity.END else Gravity.START
        val bubble=LinearLayout(this).apply{
            orientation=LinearLayout.VERTICAL
            setPadding(dp(16),dp(12),dp(16),dp(16))
            background=if(item.mine) shape(if(light)tint(violet,20) else Classic.graphite,20,tint(accentColor,58)) else glass(violet)
        }
        label(bubble,s(R.string.chat_time,s(if(item.mine) R.string.you else if(item.localMemory) R.string.local_memory_reply else if(item.fromGemini) R.string.chat_cizi else R.string.assistant),time(item.sent.hour*60+item.sent.minute)),13,if(item.mine)ink else accentColor,true)
        label(bubble,item.text,17,ink,gap=4).apply {
            breakStrategy=android.graphics.text.LineBreaker.BREAK_STRATEGY_SIMPLE
            hyphenationFrequency=android.text.Layout.HYPHENATION_FREQUENCY_NONE
            isFallbackLineSpacing=true
            textDirection=android.view.View.TEXT_DIRECTION_FIRST_STRONG
        }
        put(line,bubble,w=0,weight=.88f)
        line.weightSum=1f
    }
    fun requestReply() {
        if(!modelState.beginRequest()) return
        val prompt=modelState.messages.lastOrNull()?.takeIf { it.mine } ?: return
        modelState.phase=com.cizi.assistant.voice.Phase.THINKING
        val turns=modelState.geminiMessages().map { ChatTurn(if(it.mine) "user" else "model",it.text) }
        val started=model.request(turns,prefs.name,onProcessing={
            if(!isDestroyed && state===modelState && modelState.waiting) {
                modelState.phase=com.cizi.assistant.voice.Phase.PROCESSING
                page.post { if(!isDestroyed && state===modelState && modelState.waiting && state.screen==Screen.CHAT) render() }
            }
        }){ result ->
            if(!isDestroyed && state===modelState && modelState.waiting && modelState.messages.lastOrNull()===prompt) {
                when(result) {
                    is AiResult.Success -> {
                        modelState.phase=com.cizi.assistant.voice.Phase.IDLE
                        modelState.finish(result.text, fromGemini=true)
                        speakAutomatically(result.text)
                    }
                    is AiResult.Failure -> {
                        modelState.phase=if(result.reason==AiFailure.OFFLINE) com.cizi.assistant.voice.Phase.OFFLINE else com.cizi.assistant.voice.Phase.ERROR
                        modelState.errorText=GeminiProtocol.userMessage(result.reason)
                        modelState.finish(null)
                    }
                }
                if(state.screen==Screen.CHAT) render()
            }
        }
        if(!started && modelState.waiting) {
            modelState.errorText=GeminiProtocol.userMessage(AiFailure.UNKNOWN)
            modelState.finish(null)
        }
        render()
    }
    fun retryReply() {
        if (!state.onlineConversation || !model.aiConfig.consented || !model.hasKey()) {
            android.widget.Toast.makeText(this,R.string.chat_online_needed,android.widget.Toast.LENGTH_LONG).show()
            return
        }
        requestReply()
    }
    if(state.localMemoryPending) {
        label(page,s(R.string.memory_loading),15,sub,gap=12)
    } else if(state.waiting){
        put(page,Aurora(this,!motion,false).apply { phase=modelState.phase },64)
        label(page,s(if(state.phase==com.cizi.assistant.voice.Phase.PROCESSING) R.string.chat_processing else R.string.chat_thinking),15,accentColor,gap=12,center=true).accessibilityLiveRegion=android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE
        action(page,R.string.cancel_request){
            model.cancelRequest()
            modelState.phase=com.cizi.assistant.voice.Phase.CANCELLED
            modelState.errorText=GeminiProtocol.userMessage(AiFailure.CANCELLED)
            modelState.finish(null)
            render()
        }
    } else if(state.error) {
        put(page,Aurora(this,!motion,false).apply { phase=modelState.phase },96)
        label(page,state.errorText.ifBlank { s(R.string.failed) },15,amber,true,8)
        action(page,R.string.retry){retryReply()}
    } else if(state.messages.isEmpty()) {
        action(page,R.string.offline_preview){
            state.previewReply(s(R.string.offline_preview_message))
            render()
        }
    }
    val audioControls = voiceConversationControls()
    val microphone = icon(dock,R.drawable.ic_mic,R.string.voice_microphone) {
        if (!state.waiting) {
            if (voice.capturing) voice.stopListening()
            else startConversationMic()
        }
    }
    microphone.isEnabled=!state.waiting
    val input=field(dock,R.string.message)
    input.inputType=android.text.InputType.TYPE_CLASS_TEXT or
        android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
    input.maxLines=4
    input.filters=arrayOf(android.text.InputFilter.LengthFilter(GeminiProtocol.MAX_TURN_CHARS))
    input.imeOptions=EditorInfo.IME_ACTION_NONE
    input.setText(state.draft)
    input.setSelection(input.length())
    input.doAfterTextChanged { modelState.draft=it.toString() }
    fun send(){
        if(state.waiting || voice.capturing || !input.isAttachedToWindow)return
        voice.cancel()
        val text=input.text.toString()
        if(text.isBlank()) { input.error=s(R.string.empty); return }
        if (model.planConfirmation.hasPending()) {
            when (val resolution = model.planConfirmation.resolve(text)) {
                is DestructiveConfirmation.Resolution.Confirmed -> {
                    if (state.submit(text, localMemory=true)) executeConfirmedPlanCommand(resolution.command, modelState)
                    return
                }
                DestructiveConfirmation.Resolution.Cancelled -> {
                    if (state.submit(text, localMemory=true)) {
                        state.finish("Okay, I left your saved item unchanged.")
                        render()
                    }
                    return
                }
                DestructiveConfirmation.Resolution.NeedsConfirmation -> {
                    if (state.submit(text, localMemory=true)) {
                        state.finish("Please reply confirm to continue, or cancel to leave your saved item unchanged.")
                        render()
                    }
                    return
                }
                DestructiveConfirmation.Resolution.None -> Unit
            }
        }
        val travelDestination = com.cizi.assistant.travel.TravelIntent.destination(text)
        if (travelDestination != null) {
            if (!state.submit(text, localMemory = true)) return
            val travelPrefs = getSharedPreferences("cizi.travel.offline", android.content.Context.MODE_PRIVATE)
            val travelKeys = com.cizi.assistant.security.EncryptedTravelCredentialStore(applicationContext)
            val selectedOrigin = model.weatherLocation()
            val origins = (model.savedWeatherPlaces() + listOfNotNull(selectedOrigin?.let {
                com.cizi.assistant.weather.SavedWeatherPlace("Selected", it)
            })).distinctBy { Triple(it.label, it.location.latitude, it.location.longitude) }
            val preferredOrigin = origins.firstOrNull { it.label == travelPrefs.getString("origin_label", null) } ?: origins.firstOrNull()
            val origin = preferredOrigin?.location
            val allowed = travelPrefs.getBoolean("travel_external_allowed", false)
            if (!allowed || !travelKeys.isConfigured()) {
                state.finish("To calculate a real route, open Travel, review its provider disclosure, and enable live travel requests. No route was requested.")
            } else if (origin == null) {
                state.finish("Choose a manual route origin in Weather first. I did not access GPS or request a route.")
            } else {
                val selectedMode = runCatching { com.cizi.assistant.travel.TravelMode.valueOf(travelPrefs.getString("mode", "CAR") ?: "CAR") }
                    .getOrDefault(com.cizi.assistant.travel.TravelMode.CAR)
                val key = runCatching { travelKeys.load() }.getOrNull()
                if (key == null) state.finish("The encrypted Geoapify key could not be read. No route was requested.")
                else if (!model.withTravel({
                    val client = com.cizi.assistant.travel.GeoapifyTravelClient(key)
                    val matches = client.search(travelDestination)
                    val exact = matches.filter { it.name.equals(travelDestination, true) || it.name.startsWith("$travelDestination,", true) }
                    val chosen = exact.singleOrNull() ?: if (matches.size == 1) matches.single() else null
                    if (chosen == null) throw com.cizi.assistant.travel.TravelProviderFailure("Several or no matching places were found. Choose the destination in Travel before calculating a route.")
                    client.route(com.cizi.assistant.travel.TravelPlace(origin.name, origin.latitude, origin.longitude), chosen, selectedMode)
                }) { result ->
                    val reply = result.fold(
                        onSuccess = { route -> "${String.format(java.util.Locale.US, "%.1f", route.distanceKm)} km, about ${route.durationMinutes} minutes by ${selectedMode.label.lowercase()}. This is a provider estimate without live traffic incidents. I have not saved a departure reminder."
                        },
                        onFailure = { it.message ?: "I could not calculate the route. Your plan is unchanged." }
                    )
                    modelState.finish(reply)
                    speakAutomatically(reply)
                    if (!isDestroyed && state === modelState && state.screen == Screen.CHAT) render()
                }) state.finish("A travel request is already running. Please wait before trying again.")
            }
            if (!isDestroyed && state.screen == Screen.CHAT) render()
            return
        }
        if (com.cizi.assistant.weather.WeatherIntent.matches(text)) {
            if (!state.submit(text, localMemory=true)) return
            val requestedPlace = com.cizi.assistant.weather.WeatherIntent.locationQuery(text)
            val selected = model.weatherLocation()
            val selectedBaseName = selected?.name?.substringBefore(",")?.trim()
            val placeMatches = requestedPlace == null || selectedBaseName?.equals(requestedPlace, true) == true
            if (!placeMatches && requestedPlace != null) {
                state.finish("Your saved weather location is ${selected?.name ?: "not set"}. Open Weather to choose $requestedPlace before I answer; I won't guess or use GPS.")
                render()
                return
            }
            val snapshot = model.weatherSnapshot()
            if (selected != null && model.weatherRequestsAllowed() && (snapshot == null || snapshot.isStale(System.currentTimeMillis()))) {
                if (model.withWeather({ refresh() }) { result ->
                    val answer = weatherConversationReply(result.getOrNull() ?: model.weatherSnapshot(), text) +
                        if (result.isFailure && model.weatherSnapshot() != null) " I could not refresh, so this uses the saved forecast." else ""
                    modelState.finish(answer)
                    speakAutomatically(answer)
                    if (!isDestroyed && state === modelState && state.screen == Screen.CHAT) render()
                }) {
                    if (!isDestroyed && state.screen == Screen.CHAT) render()
                } else {
                    val answer = weatherConversationReply(snapshot, text)
                    state.finish(answer)
                    render()
                }
            } else {
                val answer = weatherConversationReply(snapshot, text)
                state.finish(answer)
                render()
            }
            return
        }
        val planCommand=PlanCommandParser.parse(text,java.time.LocalDate.now())
        if(planCommand !is PlanCommand.NotCommand) {
            val echo=text
            if(!state.submit(echo,localMemory=true)) return
            if(planCommand is PlanCommand.DeleteTask || planCommand is PlanCommand.CancelAlarm) {
                model.planConfirmation.stage(planCommand)
                state.finish("Please confirm by replying: confirm or cancel.")
                render()
                return
            }
            model.withPlan({
                when(planCommand) {
                    is PlanCommand.AddTask -> saveTask(Task(planCommand.title,planCommand.minute,Rank.NORMAL,
                        startDate=planCommand.date))
                    is PlanCommand.AddAlarm -> saveAlarm(com.cizi.assistant.alarms.Alarm(planCommand.minute,
                        planCommand.label,true,repeatDays=if(planCommand.daily)127 else 0))
                    is PlanCommand.ListTasks -> load().let { snapshot -> snapshot.tasks.filter { it.startDate==state.day || it.repeatDays!=0 } }
                    is PlanCommand.ListAlarms -> load().alarms
                    is PlanCommand.CompleteTask -> {
                        val matches=load().tasks.filter { it.startDate==planCommand.date && it.title.contains(planCommand.query,true) }
                        if(matches.size==1) { check(markDone(matches.single(),planCommand.date,true)); matches } else matches
                    }
                    PlanCommand.Clarify -> throw IllegalArgumentException("clarify")
                    else -> emptyList<Any>()
                }
            }) { result ->
                val reply=if(result.isFailure) {
                    if(planCommand is PlanCommand.Clarify || result.exceptionOrNull() is IllegalArgumentException)
                        "Please clarify the item, date, or time. I have not changed your plan."
                    else "I couldn't save that change. Your existing plan is unchanged."
                } else when(val value=result.getOrThrow()) {
                    is Task -> { state.putPlannedTask(value); AlertScheduler.task(this,value); "Added ${value.title} on ${value.startDate} at ${time(value.minute)}." }
                    is com.cizi.assistant.alarms.Alarm -> { state.alarms.add(value); AlertScheduler.alarm(this,value); "Alarm set for ${value.label} at ${time(value.minute)}." }
                    is List<*> -> when(planCommand) {
                        is PlanCommand.ListTasks -> if(value.isEmpty()) "There are no saved activities for this date." else value.filterIsInstance<Task>().joinToString("\n") { "${time(it.minute)} ${it.title}" }
                        is PlanCommand.ListAlarms -> if(value.isEmpty()) "There are no saved alarms." else value.filterIsInstance<com.cizi.assistant.alarms.Alarm>().joinToString("\n") { "${time(it.minute)} ${it.label}" }
                        is PlanCommand.CompleteTask -> if(value.size==1) { val t=value.filterIsInstance<Task>().single(); state.markPlannedDone(t,planCommand.date,true); "Marked ${t.title} complete." } else "I found ${value.size} matching activities. Please use a more specific title."
                        else -> "Done."
                    }
                    else -> "Done."
                }
                if(planCommand is PlanCommand.CompleteTask && result.isSuccess) {
                    val matches=result.getOrNull() as? List<*>
                    matches?.filterIsInstance<Task>()?.singleOrNull()?.let { state.markPlannedDone(it,planCommand.date,true) }
                }
                state.finish(reply)
                if(!isDestroyed && state.screen==Screen.CHAT) render()
            }
            return
        }
        val intent = MemoryIntent.parse(text)
        if (intent != null) {
            val echo = if (com.cizi.assistant.memory.MemoryPolicy.hasSensitiveText(text))
                s(R.string.memory_redacted) else text
            if (!state.submit(echo, localMemory=true)) return
            render()
            model.withMemory({ respond(intent) }) { outcome ->
                if (modelState.localMemoryPending) {
                    if (outcome.isSuccess && (intent is MemoryIntent.Save || intent is MemoryIntent.Forget)) {
                        val current = modelState.messages.lastOrNull()
                        modelState.messages.removeAll { it.localMemory && it !== current }
                    }
                    val reply = outcome.getOrElse {
                        if (it is IllegalArgumentException) s(R.string.memory_invalid)
                        else s(R.string.memory_error)
                    }
                    modelState.finish(reply)
                    speakAutomatically(reply)
                }
                if (!isDestroyed && state === modelState && state.screen == Screen.CHAT) render()
            }
            return
        }
        if (!state.onlineConversation || !model.aiConfig.consented) {
            android.widget.Toast.makeText(this,R.string.chat_local_help,android.widget.Toast.LENGTH_LONG).show()
            return
        }
        if(!model.hasKey()) {
            dialog().setTitle(R.string.ai_connection).setMessage(R.string.ai_not_connected)
                .setNegativeButton(R.string.cancel,null)
                .setPositiveButton(R.string.ai_connection){_,_->open(Screen.SETTINGS)}.show()
        } else if(state.submit(text)) requestReply()
    }
    input.setOnEditorActionListener { _,id,_ -> if(id==EditorInfo.IME_ACTION_SEND){send();true}else false }
    val sendControl = icon(dock,R.drawable.ic_send,R.string.send){send()}.apply {
        isEnabled=!state.waiting
        alpha=if(isEnabled)1f else .45f
    }
    audioControls {
        sendControl.isEnabled = !state.waiting && !voice.capturing
        microphone.contentDescription = s(if (voice.capturing) R.string.voice_stop else R.string.voice_microphone)
    }
    val overflow=icon(top,R.drawable.ic_more,R.string.chat_options){}
    overflow.setOnClickListener {
        android.widget.PopupMenu(this,overflow).apply {
            menu.add(0,1,0,R.string.clear_chat).isEnabled=!state.localMemoryPending && (state.messages.isNotEmpty() || state.draft.isNotBlank())

            setOnMenuItemClickListener {
                dialog().setTitle(R.string.clear_chat_title)
                    .setNegativeButton(R.string.cancel,null)
                    .setPositiveButton(R.string.clear){_,_->
                        model.cancelRequest()
                        voice.cancel(false)
                        state.clearConversation()
                        state.phase=com.cizi.assistant.voice.Phase.IDLE
                        render()
                    }.show()
                true
            }
        }.show()
    }
}
