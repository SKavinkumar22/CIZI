package com.cizi.assistant.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.View
import com.cizi.assistant.R
import com.cizi.assistant.ai.GeminiProtocol
import com.cizi.assistant.domain.Screen
import com.cizi.assistant.voice.Phase
import com.cizi.assistant.voice.RecognitionLanguage
import com.cizi.assistant.voice.VoicePolicy

fun MainActivity.startConversationMic() {
    val session = state
    val online = session.onlineConversation
    voice.cancel(false)
    fun begin(consent: Boolean) {
        fun start(granted: Boolean) {
            if (isDestroyed || state !== session || state.screen != Screen.CHAT || state.waiting ||
                !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) return
            if (!granted) {
                voice.showError(R.string.voice_permission_denied)
                dialog().setTitle(R.string.voice_permission_denied).setMessage(R.string.voice_permission_help)
                    .setNegativeButton(R.string.cancel,null)
                    .setPositiveButton(R.string.settings){_,_->
                        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                    }.show()
                return
            }
            voice.listen(session.onlineConversation, consent && online) { transcript ->
                if (state === session && state.screen == Screen.CHAT && !state.waiting) {
                    state.draft = VoicePolicy.transcript(
                        listOf(state.draft, transcript).filter { it.isNotBlank() }.joinToString(" "),
                        GeminiProtocol.MAX_TURN_CHARS
                    )
                    render()
                }
            }
        }
        if (voice.micGranted) start(true) else requestMicrophone(::start)
    }
    when {
        voice.onDevice -> begin(false)
        !voice.systemRecognizer -> {
            voice.showError(R.string.voice_recognizer_missing)
        }
        !online -> voice.listen(online=false, recognizedServiceConsent=false) {}
        else -> dialog().setTitle(R.string.voice_network_title).setMessage(R.string.voice_network_notice)
            .setNegativeButton(R.string.cancel,null)
            .setPositiveButton(R.string.voice_listen){_,_->begin(true)}.show()
    }
}

/** Bind status views once per chat render. Live RMS callbacks never rebuild the page. */
fun MainActivity.voiceConversationControls(): ((() -> Unit) -> Unit) {
    val strip = card(8).apply { visibility = View.GONE }
    val orb = Aurora(this,!motion,false)
    put(strip,orb,64)
    val status = label(strip,s(voice.status),14,sub)
    status.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    val partial = label(strip,"",15,ink,gap=4)
    val controls = row(strip,8,wide)
    val stop = action(controls,R.string.voice_stop,gap=0) {
        if (voice.capturing) voice.stopListening() else voice.cancel()
    }
    val cancel = action(controls,R.string.cancel,gap=4) { voice.cancel() }
    val lastReply = state.messages.lastOrNull { !it.mine && (it.localMemory || it.fromGemini) }
    val replay = if (lastReply != null) action(strip,R.string.voice_replay) {
        voice.speak(lastReply.text,prefs.name)
    } else null
    if (lastReply != null) voice.initializeTts()
    return { updateSend ->
        val update = {
            val active = voice.capturing || voice.playing
            val visible = active || voice.status != R.string.voice_idle || replay != null
            val newlyShown = visible && strip.visibility != View.VISIBLE
            strip.visibility = if (visible) View.VISIBLE else View.GONE
            if (newlyShown && active) scroll.post {
                if (strip.isAttachedToWindow) scroll.scrollTo(0,page.height)
            }
            orb.visibility = if (active || voice.phase != Phase.IDLE) View.VISIBLE else View.GONE
            if (orb.phase != voice.phase) orb.phase = voice.phase
            voice.amplitude?.let(orb::setAmplitude)
            val text = s(voice.status)
            if (status.text != text) status.text = text
            if (partial.text != voice.partial) partial.text = voice.partial
            partial.visibility = if (voice.partial.isBlank()) View.GONE else View.VISIBLE
            controls.visibility = if (active) View.VISIBLE else View.GONE
            stop.isEnabled = active && (!voice.capturing || voice.phase != Phase.PROCESSING)
            cancel.visibility = if (voice.capturing) View.VISIBLE else View.GONE
            replay?.isEnabled = !active && !state.waiting
            updateSend()
        }
        voiceUi = update
        update()
    }
}

fun MainActivity.voiceSettings() {
    heading(R.string.voice_audio)
    val panel = card(8)
    label(panel,s(R.string.voice_privacy),14,sub)
    label(panel,s(when {
        voice.onDevice -> R.string.voice_on_device_available
        voice.systemRecognizer -> R.string.voice_system_available
        else -> R.string.voice_recognizer_missing
    }),14,ink,gap=8)
    label(panel,s(if (voice.micGranted) R.string.voice_permission_granted else R.string.voice_permission_pending),14,sub,gap=4)
    val ttsState = label(panel,s(voice.ttsStatus),14,sub,gap=4)
    val operation = label(panel,"",14,sub,gap=4)
    val selection = label(panel,"",13,sub,gap=4)
    val playback = label(panel,"",13,sub,gap=4)
    operation.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    voiceUi = {
        val status = s(voice.ttsStatus)
        if (ttsState.text != status) ttsState.text = status
        val detail = s(voice.status)
        if (operation.text != detail) operation.text = detail
        if (selection.text != voice.outputDiagnostic) selection.text = voice.outputDiagnostic
        if (playback.text != voice.playbackDiagnostic) playback.text = voice.playbackDiagnostic
    }
    voice.initializeTts()
    val config = voice.prefs
    action(panel,R.string.voice_recognition_language) {
        choose(R.string.voice_recognition_language,RecognitionLanguage.entries.map { it.label }.toTypedArray(),
            config.language.ordinal) { config.language=RecognitionLanguage.entries[it];render(true) }
    }.text=s(R.string.choice,s(R.string.voice_recognition_language),config.language.label)
    fun outputOption(title: Int, language: String, selected: String, save: (String) -> Unit) {
        action(panel,title) {
            val voices = voice.installedVoices().filter { it.locale.language == language }
            if (voices.isEmpty()) {
                voice.showError(R.string.voice_no_packages)
                return@action
            }
            val labels = arrayOf(s(R.string.voice_auto_select),*voices.map {
                "${it.locale.toLanguageTag()} · ${it.name}"
            }.toTypedArray())
            choose(title,labels,voices.indexOfFirst { it.name == selected }+1) {
                save(voices.getOrNull(it-1)?.name.orEmpty())
                render(true)
            }
        }.text=s(R.string.choice,s(title),selected.ifBlank { s(R.string.voice_auto_select) })
    }
    outputOption(R.string.voice_choose_english,"en",config.englishVoice){config.englishVoice=it}
    outputOption(R.string.voice_choose_tamil,"ta",config.tamilVoice){config.tamilVoice=it}
    fun audioOption(title: Int, values: List<Float>, current: Float, save: (Float) -> Unit) {
        val percentages = values.map { "${(it*100).toInt()}%" }.toTypedArray()
        val selected = values.indices.minBy { kotlin.math.abs(values[it]-current) }
        action(panel,title) {
            choose(title,percentages,selected) { save(values[it]);render(true) }
        }.text=s(R.string.choice,s(title),percentages[selected])
    }
    audioOption(R.string.voice_rate,listOf(.8f,.9f,1f,1.1f,1.2f),config.rate){config.rate=it}
    audioOption(R.string.voice_pitch,listOf(.8f,.9f,1f,1.1f,1.2f),config.pitch){config.pitch=it}
    audioOption(R.string.voice_volume,listOf(.25f,.5f,.75f,1f),config.volume){config.volume=it}
    action(panel,R.string.voice_automatic) {
        config.automatic=!config.automatic
        render(true)
    }.text=s(R.string.choice,s(R.string.voice_automatic),s(if(config.automatic) R.string.voice_on else R.string.voice_off))
    action(panel,R.string.voice_pronunciation){
        val form=android.widget.LinearLayout(this).apply {
            orientation=android.widget.LinearLayout.VERTICAL
            setPadding(dp(16),0,dp(16),dp(8))
        }
        val input=field(form,R.string.voice_pronunciation).apply {
            filters=arrayOf(android.text.InputFilter.LengthFilter(80))
            setText(config.pronunciation)
        }
        val name=prefs.name.ifBlank { s(R.string.app_name) }
        action(form,R.string.voice_preview){
            voice.speak(s(R.string.voice_name_sample,name),name,input.text.toString())
        }
        val editor=dialog().setTitle(R.string.voice_pronunciation).setView(form)
            .setNegativeButton(R.string.cancel,null)
            .setNeutralButton(R.string.voice_reset){_,_->config.pronunciation="";render(true)}
            .setPositiveButton(R.string.save){_,_->config.pronunciation=input.text.toString();render(true)}.create()
        editor.setOnDismissListener { voice.cancel() }
        editor.show()
    }.text=s(R.string.choice,s(R.string.voice_pronunciation),config.pronunciation.ifBlank { s(R.string.voice_original_name) })
    action(panel,R.string.voice_preview_english) {
        voice.speak(s(R.string.voice_english_identity_sample),"SampleUser")
    }
    action(panel,R.string.voice_preview_tamil) {
        voice.speak(s(R.string.voice_tamil_identity_sample),"நண்பரே")
    }
    action(panel,R.string.voice_stop){voice.cancel()}
}
