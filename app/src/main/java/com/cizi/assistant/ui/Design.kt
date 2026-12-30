package com.cizi.assistant.ui

import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.widget.TextView
import android.content.Context
import android.view.View
import android.animation.ValueAnimator
import com.cizi.assistant.R
import com.cizi.assistant.domain.*

// Keep the original Kotlin API available to the existing regression suite.
typealias Rose = Classic
object Classic {
    const val dusk=0xFF2B194E.toInt()
    const val duskLight=0xFF482781.toInt()
    const val black=0xFF050505.toInt()
    const val obsidian=0xFF101012.toInt()
    const val graphite=0xFF1C1C21.toInt()
    const val charcoal=0xFF29292F.toInt()
    const val royal=0xFF7945D9.toInt()
    const val electric=0xFF4965D9.toInt()
    const val magenta=0xFFB04498.toInt()
    const val platinum=0xFFF2F2F4.toInt()
    const val silver=0xFF9A9AA5.toInt()
    const val ice=0xFFAAB9FF.toInt()
    const val soft=0xFFD4D6E1.toInt()
    const val lilac=0xFFC2B3FF.toInt()
    const val paper=0xFFFFFFFF.toInt()
    const val indigo=0xFF344BAF.toInt()
    const val deep=0xFF56328D.toInt()
    const val slate=0xFF404052.toInt()
    const val muted=0xFF575767.toInt()
    const val plum=black; const val velvet=obsidian; const val ivory=platinum
    const val blush=paper; const val mauve=silver; const val pink=ice
    const val peach=soft; const val lavender=lilac; const val berry=indigo
    const val grape=deep; const val bronze=slate
    const val step=8
    const val inset=16
    const val radius=20
    const val touch=48
    const val settingsRow=56
    const val settingsIcon=24
    const val toolInset=7
    const val heading=20
    const val body=15
    const val border=46
    const val lift=2f
    const val fade=230L
    const val frame=50L
    fun grid(value:Int)=((value+2)/4)*4
    val gradient get()=intArrayOf(ice,soft,lilac)
    fun light(theme:Int,systemLight:Boolean)=theme==1 || theme==2 && systemLight
    fun compact(width:Int,scale:Float)=width<352 || scale>1.12f
    fun animate(reduced:Boolean,enabled:Boolean)=enabled && !reduced
    fun inset(system:Int,ime:Int)=maxOf(system,ime)
}

fun MainActivity.wordmark(label:TextView) {
    label.apply {
        text=s(R.string.app_name)
        typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
        textSize=19f
        letterSpacing=.14f
        setTextColor(if(parent===this@wordmark.top) ink else Classic.platinum)
        if(parent===this@wordmark.top) {
            setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.mark,0,0,0)
            compoundDrawablePadding=dp(8)
        }
    }
}
fun MainActivity.notices() {
    dialog().setTitle(R.string.notifications).setMessage(R.string.notice_body)
        .setPositiveButton(R.string.ok,null).show()
}
fun MainActivity.glass(accent:Int=accentColor)=GradientDrawable(GradientDrawable.Orientation.TL_BR,
    intArrayOf(androidx.core.graphics.ColorUtils.blendARGB(panel,accent,if(light).025f else .03f),panel)).apply {
    cornerRadius=dp(Classic.radius).toFloat()
    setStroke(dp(1),tint(sub,36))
}

fun View.confirmTouch(){
    performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
}

class Dial(context:Context,private val percent:Int,private val light:Boolean):View(context) {
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring=SweepGradient(0f,0f,if(light)intArrayOf(Classic.indigo,Classic.slate,Classic.deep) else intArrayOf(Classic.electric,Classic.royal,Classic.ice),null)
    private val caption="$percent%"
    private var sweep=percent*3.6f
    init { contentDescription=caption }
    override fun onAttachedToWindow(){
        super.onAttachedToWindow()
        if(percent>0 && (context as? MainActivity)?.motion==true) {
            ValueAnimator.ofFloat(0f,percent*3.6f).apply {
                duration=280
                addUpdateListener { sweep=it.animatedValue as Float; invalidate() }
                start()
            }
        }
    }
    override fun onDraw(c:Canvas){
        val mid=width.coerceAtMost(height)/2f
        c.translate(width/2f,height/2f)
        p.style=Paint.Style.STROKE
        p.strokeWidth=mid*.12f
        p.strokeCap=Paint.Cap.ROUND
        p.color=0x409A9AA5
        val r=mid*.88f
        c.drawCircle(0f,0f,r,p)
        p.shader=ring
        c.drawArc(-r,-r,r,r,-90f,sweep,false,p)
        p.shader=null
        p.style=Paint.Style.FILL
        p.textAlign=Paint.Align.CENTER
        p.textSize=mid*.49f
        p.color=if(light) Classic.black else Classic.platinum
        c.drawText(caption,0f,-(p.ascent()+p.descent())/2,p)
    }
}

fun MainActivity.priorityColor(rank:Rank)=when(rank){
    Rank.HIGH -> if(light) 0xFF94324A.toInt() else 0xFFFFA4B3.toInt()
    Rank.NORMAL -> if(light) 0xFF764907.toInt() else 0xFFFFCE83.toInt()
    Rank.LOW -> accentColor
}

fun MainActivity.primary()=GradientDrawable(GradientDrawable.Orientation.TL_BR,
    intArrayOf(Classic.duskLight,Classic.dusk)).apply {
    cornerRadius=dp(Classic.touch/2).toFloat()
    setStroke(dp(1),tint(Classic.lilac,96))
}