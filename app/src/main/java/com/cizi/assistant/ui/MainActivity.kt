package com.cizi.assistant.ui

import android.animation.ValueAnimator
import androidx.core.view.doOnPreDraw
import android.app.AlertDialog
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.*
import android.os.Bundle
import android.view.*
import android.view.inputmethod.InputMethodManager
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModelProvider
import com.cizi.assistant.R
import com.cizi.assistant.domain.*
import com.cizi.assistant.storage.Preferences
import com.cizi.assistant.voice.Phase
import java.util.Locale

class MainActivity : ComponentActivity() {
    val voice by lazy { com.cizi.assistant.voice.NativeVoice(this) { voiceUi?.invoke() } }
    var voiceUi: (() -> Unit)? = null
    private var microphoneCallback: ((Boolean) -> Unit)? = null
    private val microphonePermission = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted ->
        microphoneCallback?.also { microphoneCallback = null }?.invoke(granted)
    }
    private val notificationPermission = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) android.widget.Toast.makeText(this,R.string.notification_permission_note,
            android.widget.Toast.LENGTH_LONG).show()
    }

    fun requestAlertPermissionIfNeeded() {
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED) {
            notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    fun requestMicrophone(callback: (Boolean) -> Unit) {
        if (microphoneCallback != null) return
        microphoneCallback = callback
        microphonePermission.launch(android.Manifest.permission.RECORD_AUDIO)
    }

    lateinit var model: CiziModel
    lateinit var prefs: Preferences
    val state get() = model.state
    lateinit var top: LinearLayout
    lateinit var page: LinearLayout
    lateinit var dock: LinearLayout
    lateinit var scroll: ScrollView
    private fun prefersLight() = Classic.light(prefs.option("theme"),
        resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK != Configuration.UI_MODE_NIGHT_YES)
    var light=false
        private set
    val bg get() = if(light) Classic.platinum else Classic.black
    val panel get() = if(light) Classic.paper else Classic.obsidian
    val ink get() = if(light) Classic.black else Classic.platinum
    val sub get() = if(light) Classic.muted else Classic.silver
    val accentColor get() = if(light) Classic.indigo else Classic.ice
    val violet get() = if(light) Classic.deep else Classic.lilac
    val amber get() = if(light) Classic.slate else Classic.soft
    val motion get() = Classic.animate(prefs.reduced,ValueAnimator.areAnimatorsEnabled())
    val wide get() = resources.configuration.locales[0].language=="ta" || Classic.compact(resources.configuration.screenWidthDp,resources.configuration.fontScale)
    val titles = listOf(R.string.home,R.string.planner,R.string.insights,R.string.alarms,R.string.settings,
        R.string.chat,R.string.mail,R.string.memory,R.string.travel,R.string.analytics)
    val icons = listOf(R.drawable.ic_home,R.drawable.ic_planner,R.drawable.ic_insights,R.drawable.ic_alarms,
        R.drawable.ic_settings,R.drawable.ic_chat,R.drawable.ic_mail,R.drawable.ic_memory,R.drawable.ic_travel,R.drawable.ic_chart)
    val themeNames get() = arrayOf(R.string.night,R.string.ivory,R.string.system).map { s(it) }.toTypedArray()
    val seeds get() = listOf(R.string.sample_a,R.string.sample_b,R.string.sample_c,R.string.sample_d,R.string.sample_e,R.string.sample_f).map { s(it) }
    override fun attachBaseContext(base: Context) {
        val config = Configuration(base.resources.configuration)
        config.setLocale(if (Preferences(base).option("language")==1) Locale.forLanguageTag("ta-IN") else Locale.ENGLISH)
        super.attachBaseContext(base.createConfigurationContext(config))
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs=Preferences(this)
        enableEdgeToEdge()
        setContentView(R.layout.main)
        model=ViewModelProvider(this)[CiziModel::class.java]
        model.start(seeds)
        model.configure(applicationContext)
        val root=findViewById<View>(R.id.shell)
        top=findViewById(R.id.toolbar)
        page=findViewById(R.id.content)
        dock=findViewById(R.id.dock)
        scroll=findViewById(R.id.scroller)
        scroll.isSaveEnabled=false
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val safe=insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val extra=maxOf(0,(view.width-dp(620))/2)
            view.setPadding(safe.left+extra,safe.top,safe.right+extra,Classic.inset(safe.bottom,insets.getInsets(WindowInsetsCompat.Type.ime()).bottom))
            if(state.screen==Screen.CHAT) scroll.doOnPreDraw {
                if(state.screen==Screen.CHAT) scroll.scrollTo(0,if(state.messages.isEmpty()) 0 else page.height)
            }
            insets
        }
        root.addOnLayoutChangeListener { v,l,_,r,_,ol,_,or,_ -> if(r-l!=or-ol) ViewCompat.requestApplyInsets(v) }
        onBackPressedDispatcher.addCallback(this,object:OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if(prefs.onboarded && state.back()) render() else finish()
            }
        })
        render()
        model.withPlan({
            val snapshot=load()
            runCatching { com.cizi.assistant.alerts.AlertScheduler.restore(applicationContext,
                snapshot.tasks,snapshot.alarms,snapshot.completed) }
            snapshot
        }) { result ->
            if (!isDestroyed && result.isSuccess) {
                val snapshot = result.getOrThrow()
                state.installPlan(snapshot.tasks, snapshot.completed, snapshot.alarms)
                render(true)
            } else if (!isDestroyed) android.widget.Toast.makeText(this,
                "Planner data could not be opened. Changes are unavailable.",
                android.widget.Toast.LENGTH_LONG).show()
        }
        if (savedInstanceState==null && motion) {
            val brand=LinearLayout(this).apply {
                orientation=LinearLayout.VERTICAL
                gravity=Gravity.CENTER
                setBackgroundColor(Classic.black)
                isClickable=true
            }
            put(brand,ImageView(this).apply { setImageResource(R.drawable.mark) },132,132)
            wordmark(label(brand,"",center=true).apply { alpha=0f; animate().alpha(1f).setDuration(Classic.fade).start() })
            label(brand,s(R.string.tagline),16,Classic.platinum,gap=12,center=true)
            addContentView(brand,ViewGroup.LayoutParams(-1,-1))
            brand.animate().scaleX(1.035f).scaleY(1.035f).setDuration(280)
                .withEndAction {
                    (brand.parent as? ViewGroup)?.removeView(brand)
                    root.alpha=.65f
                    root.animate().alpha(1f).setDuration(160).start()
                }.start()
        }
    }
    override fun onRestart() {
        super.onRestart()
        if (::model.isInitialized && state.screen==Screen.CHAT) render()
    }

    override fun onPause() {
        voice.cancel()
        super.onPause()
    }

    override fun onDestroy() {
        voiceUi = null
        microphoneCallback = null
        voice.close()
        super.onDestroy()
    }

    override fun onStop() {
        if (::model.isInitialized) {
            model.cancelRequest()
            if (::model.isInitialized && model.state.waiting && !model.state.localMemoryPending) {
                model.state.errorText=com.cizi.assistant.ai.GeminiProtocol.userMessage(com.cizi.assistant.ai.AiFailure.CANCELLED)
                model.state.finish(null)
            }
        }
        super.onStop()
    }
    fun s(id:Int,vararg args:Any)=getString(id,*args)
    fun dp(n:Int)=(n*resources.displayMetrics.density+.5f).toInt()
    fun tint(c:Int,a:Int)=(c and 0xffffff) or (a shl 24)
    fun shape(color:Int,r:Int=16,edge:Int=0)=GradientDrawable().apply {
        setColor(color); cornerRadius=dp(r).toFloat()
        if(edge!=0) setStroke(dp(1),edge)
    }
    fun style(view:View,fill:Drawable) {
        view.background=RippleDrawable(android.content.res.ColorStateList.valueOf(tint(accentColor,50)),fill,null)
        view.isFocusable=true
        // Use the platform ripple. It runs only on interaction, even for long lists.
    }
    fun put(parent:LinearLayout,v:View,h:Int=-2,w:Int=-1,weight:Float=0f,gap:Int=0) {
        parent.addView(v,LinearLayout.LayoutParams(if(w>0)dp(w) else w,if(h>0)dp(h) else h,weight).apply {
            if(parent.orientation==LinearLayout.HORIZONTAL) marginStart=dp(Classic.grid(gap)) else topMargin=dp(Classic.grid(gap))
        })
    }
    fun row(p:LinearLayout=page,gap:Int=0,stack:Boolean=false)=LinearLayout(this).also {
        it.gravity=Gravity.CENTER_VERTICAL
        if(stack) it.orientation=LinearLayout.VERTICAL
        it.isBaselineAligned=false
        put(p,it,gap=gap)
    }
    fun card(gap:Int=16)= (layoutInflater.inflate(R.layout.card,page,false) as LinearLayout).also {
        it.background=glass()
        it.elevation=dp(2).toFloat()
        put(page,it,gap=gap)
    }
    fun label(p:LinearLayout,value:String,size:Int=Classic.body,color:Int=ink,bold:Boolean=false,
              gap:Int=0,weight:Boolean=false,center:Boolean=false)=TextView(this).also {
        it.text=value
        it.textSize=size.toFloat()
        it.setTextColor(color)
        it.setLineSpacing(dp(2).toFloat(),1f)
        if(bold) it.typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
        if(center) it.gravity=Gravity.CENTER
        val horizontal=p.orientation==LinearLayout.HORIZONTAL
        put(p,it,w=if(!horizontal) -1 else if(weight) 0 else -2,weight=if(horizontal && weight) 1f else 0f,gap=gap)
    }
    fun heading(id:Int) = label(page,s(id),Classic.heading,ink,true,22).apply { isAccessibilityHeading=true }
    fun icon(p:LinearLayout,res:Int,desc:Int,action:()->Unit)=ImageButton(this).apply {
        setImageResource(res); setColorFilter(ink)
        contentDescription=s(desc)
        if(p===this@MainActivity.top && (res==R.drawable.ic_bell || res==R.drawable.ic_person)){
            style(this,shape(Color.TRANSPARENT,24))
            scaleType=ImageView.ScaleType.FIT_CENTER
            setPadding(dp(14),dp(14),dp(14),dp(14))
            setColorFilter(sub)
        } else if(res==R.drawable.ic_pencil || res==R.drawable.ic_trash){
            style(this,InsetDrawable(shape(tint(sub,18),18),dp(Classic.toolInset)))
            scaleType=ImageView.ScaleType.FIT_CENTER
            setPadding(dp(14),dp(14),dp(14),dp(14))
        } else style(this,shape(tint(sub,18),24))
        setOnClickListener { if(isAttachedToWindow) action() }
        put(p,this,Classic.touch,Classic.touch,gap=if(p.childCount>0)4 else 0)
    }
    fun action(p:LinearLayout,id:Int,solid:Boolean=false,gap:Int=8,click:()->Unit):TextView {
        val b=label(p,s(id),14,if(solid)Classic.platinum else ink,true,gap,true,true)
        b.minHeight=dp(48)
        b.setPadding(dp(4),dp(8),dp(4),dp(8))
        style(b,if(solid) primary() else shape(tint(sub,18),16))
        b.setOnClickListener { if(b.isAttachedToWindow) click() }
        return b
    }
    fun field(p:LinearLayout,hintId:Int)= (layoutInflater.inflate(R.layout.input,p,false) as EditText).apply {
        hint=s(hintId); contentDescription=hint; setHintTextColor(sub); setTextColor(ink)
        background=shape(panel,16,tint(sub,80))
        if(p.orientation==LinearLayout.HORIZONTAL) put(p,this,w=0,weight=1f) else put(p,this,gap=8)
    }
    val dialogTheme get()=if(light) R.style.IvoryDialog else R.style.ClassicDialog
    fun dialog()=AlertDialog.Builder(this,dialogTheme)
    fun choose(title:Int,choices:Array<String>,initial:Int,onSelect:(Int)->Unit) {
        dialog().setTitle(title).setSingleChoiceItems(choices,initial) { d,i -> d.dismiss(); onSelect(i) }
            .setNegativeButton(R.string.cancel,null).show()
    }
    private val positions=mutableMapOf<Screen,Int>()
    private var visible:Screen?=null
    fun open(next:Screen){
        if(state.screen==next){
            if(motion) scroll.smoothScrollTo(0,0) else scroll.scrollTo(0,0)
            return
        }
        state.open(next)
        render()
    }
    fun link(dest:Screen) {
        val line=row(gap=Classic.step)
        line.minimumHeight=dp(Classic.settingsRow)
        line.setPadding(dp(16),dp(4),dp(16),dp(4))
        style(line,glass())
        val icon=ImageView(this)
        icon.setImageResource(icons[dest.ordinal]);icon.setColorFilter(sub)
        put(line,icon,Classic.settingsIcon,Classic.settingsIcon)
        label(line,s(titles[dest.ordinal]),16,ink,true,8,true)
        label(line,"›",24,sub)
        line.setOnClickListener { open(dest) }
    }
    fun render(keep:Boolean=false) {
        light=prefersLight()
        val changed=visible!=null && visible!=state.screen
        if(changed) visible?.let { positions[it]=scroll.scrollY }
        val y=if(keep) scroll.scrollY else if(changed) positions[state.screen] ?: 0 else 0
        if (visible != state.screen) voice.cancel(false)
        visible=state.screen
        if(changed && motion) {
            page.animate().cancel()
            page.translationY=dp(8).toFloat()
            page.animate().translationY(0f).setDuration(Classic.fade).start()
        }
        val root=findViewById<View>(R.id.shell)
        root.setBackgroundColor(bg)
        WindowCompat.getInsetsController(window,root).apply {
            isAppearanceLightStatusBars=light
            isAppearanceLightNavigationBars=light
        }
        voiceUi = null
        top.removeAllViews();page.removeAllViews();dock.removeAllViews()
        dock.setBackgroundColor(panel)
        dock.setPadding(dp(4),dp(8),dp(4),dp(8))
        top.visibility=View.VISIBLE
        dock.visibility=View.VISIBLE
        if(!prefs.onboarded) {
            dock.visibility=View.GONE
            onboarding()
        } else {
            val dest=state.screen
            if(dest.ordinal>=5) icon(top,R.drawable.ic_back,R.string.back){onBackPressedDispatcher.onBackPressed()}
            label(top,if(dest==Screen.HOME) s(R.string.app_name) else s(titles[dest.ordinal]),
                if(dest==Screen.HOME)22 else 20,ink,true,if(dest.ordinal>=5)10 else 0,true).apply {
                if(dest==Screen.HOME) wordmark(this)
                isAccessibilityHeading=true
            }
            label(top,s(when {
                dest in setOf(Screen.HOME,Screen.PLANNER,Screen.ALARMS,Screen.MEMORY,Screen.SETTINGS) -> R.string.on_device
                dest!=Screen.CHAT -> R.string.demo
                !state.onlineConversation -> R.string.chat_local_only
                !model.hasKey() -> R.string.chat_no_key
                !model.aiConfig.consented -> R.string.chat_consent_pending
                !model.networkAvailable() -> R.string.chat_offline
                else -> R.string.chat_gemini_ready
            }),12,sub,true).apply {
                setPadding(dp(8),dp(4),dp(8),dp(4))
                background=shape(tint(sub,16))
                maxWidth=dp(if(wide)92 else 116)
            }
            if(dest==Screen.HOME && !wide) {
                icon(top,R.drawable.ic_bell,R.string.notifications){notices()}
                icon(top,R.drawable.ic_person,R.string.profile){open(Screen.SETTINGS)}
            }
            if(dest!=Screen.CHAT) navigation()
            when(dest){
                Screen.HOME -> home()
                Screen.PLANNER -> planner()
                Screen.INSIGHTS -> insights()
                Screen.ALARMS -> alarms()
                Screen.SETTINGS -> settings()
                Screen.CHAT -> conversation()
                else -> detail(dest)
            }
        }
        scroll.doOnPreDraw { if(state.screen==Screen.CHAT && state.messages.isNotEmpty()) scroll.scrollTo(0,page.height) else scroll.scrollTo(0,y) }
    }
    private fun navigation() {
        for(i in 0..4) {
            val active=state.screen.ordinal==i
            val holder=LinearLayout(this).apply {
                orientation=LinearLayout.VERTICAL
                gravity=Gravity.CENTER
                minimumHeight=dp(56)
                isSelected=active
                contentDescription=s(titles[i])
                if(active && motion){
                    translationY=dp(4).toFloat()
                    animate().translationY(0f).setDuration(Classic.fade).start()
                }
            }
            style(holder,shape(Color.TRANSPARENT,16))
            put(holder,View(this).apply {
                background=shape(if(active)violet else Color.TRANSPARENT,4)
            },3,20)
            holder.tooltipText=s(titles[i])
            val glyph=ImageView(this)
            glyph.setImageResource(icons[i]);glyph.setColorFilter(if(active)violet else sub)
            put(holder,glyph,24,24,gap=4)
            if(!wide) label(holder,s(titles[i]),12,if(active)violet else sub,active,3,center=true)
            holder.setOnClickListener { open(Screen.entries[i]) }
            put(dock,holder,w=0,weight=1f)
        }
    }
}
