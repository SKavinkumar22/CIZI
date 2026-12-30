package com.cizi.assistant.ui

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.View
import com.cizi.assistant.voice.*
import kotlin.math.*

/** All geometry is in local units. No audio capture or synthetic speech levels. */
class Aurora(context:Context,private val still:Boolean,private val bright:Boolean):View(context) {
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val ribbons=Array(4){ Ribbon(it) }
    private val silk=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val lowMemory=context.getSystemService(android.app.ActivityManager::class.java).let {
        it == null || it.isLowRamDevice || it.memoryClass<=192
    }
    private val bounds=Rect()
    private val start=SystemClock.uptimeMillis()
    private var changed=start
    private var last=0L
    private var debt=0
    private var slow=lowMemory
    private var amplitude=0f
    private var target=0f
    private var previous=1f
    private var illumination=1f
    private var shown=false
    var phase=Phase.IDLE
        set(value){previous=illumination;field=value;changed=SystemClock.uptimeMillis();invalidate()}
    fun setAmplitude(level:Float){target=Energy.level(level);invalidate()}
    // Immutable gradients are shared between the home, onboarding and chat views.
    private companion object {
        fun sheet(edge:Int,mid:Int,light:Int):Bitmap {
            val w=128
            val h=128
            val pixels=IntArray(w*h)
            for(y in 0 until h){
                val distance=2f*y/(h-1)-1f
                val d=abs(distance)
                val shoulder=exp(-d*d*if(distance<0) 1.4f else 2.6f)
                val ridge=exp(-d*d*48f)
                val rgb=androidx.core.graphics.ColorUtils.blendARGB(
                    androidx.core.graphics.ColorUtils.blendARGB(edge,mid,shoulder),light,ridge)
                val opacity=(.68f*shoulder+.31f*ridge)*(1f-d*d)
                for(x in 0 until w){
                    val fade=AuraFit.fade(2f*x/(w-1)-1f)
                    pixels[y*w+x]=(rgb and 0xffffff) or ((255*opacity*fade).toInt() shl 24)
                }
            }
            return Bitmap.createBitmap(pixels,w,h,Bitmap.Config.ARGB_8888)
        }
        val textures=arrayOf(
            sheet(0x391389,0x7531F1,0xBE91FF),
            sheet(0x1420B2,0x345BFF,0x70CFFF),
            sheet(0x342580,0x7250F0,0xB2BCFF),
            sheet(0x7F1A92,0xB04498,0xD999FF))
        val warning=sheet(0x924330,0xE39042,0xFFE6AB)
    }
    private val mist=RadialGradient(0f,0f,1f,intArrayOf(0xB0282BC0.toInt(),0x6935219A,0x00110C48),floatArrayOf(0f,.47f,1f),Shader.TileMode.CLAMP)
    private val core=RadialGradient(0f,0f,.61f,intArrayOf(0xFFF0F6FF.toInt(),0xDF92C3FF.toInt(),0x805142F3.toInt(),0x002839AD),floatArrayOf(0f,.15f,.47f,1f),Shader.TileMode.CLAMP)
    private val next=Runnable { if(shown && hasWindowFocus() && getLocalVisibleRect(bounds)) invalidate() }
    private val viewport=android.view.ViewTreeObserver.OnScrollChangedListener {
        if(shown && hasWindowFocus() && getLocalVisibleRect(bounds) && !still) invalidate()
    }
    override fun onAttachedToWindow(){
        super.onAttachedToWindow()
        viewTreeObserver.addOnScrollChangedListener(viewport)
    }

    override fun onVisibilityAggregated(isVisible:Boolean){
        super.onVisibilityAggregated(isVisible)
        shown=isVisible
        restart()
    }
    private fun restart(){
        removeCallbacks(next)
        last=0L
        if(shown && hasWindowFocus()) invalidate()
    }
    override fun onWindowFocusChanged(focus:Boolean){super.onWindowFocusChanged(focus);restart()}
    override fun onDetachedFromWindow(){ removeCallbacks(next);viewTreeObserver.removeOnScrollChangedListener(viewport);super.onDetachedFromWindow() }
    override fun onDraw(c:Canvas){
        val now=SystemClock.uptimeMillis()
        val age=now-changed
        val mode=Energy.phaseAt(phase,age)
        amplitude+=(target-amplitude)*.25f
        val t=if(still)0f else (now-start)*.0008f*if(bright)1.5f else 1f
        val strength=Energy.strength(mode,age,amplitude)
        val destination=when(mode){
            Phase.ERROR->.78f+.18f*sin(t*3)
            Phase.GREETING->1f+.3f*sin(age*.002618f)
            else->strength
        }
        illumination=if(still)destination else Energy.blend(previous,destination,age)
        val energy=illumination
        if(width<=0 || height<=0)return
        val focus=when(mode){
            Phase.THINKING -> sin(t*2f)
            Phase.PROCESSING -> sin(t*3f)
            else -> 0f
        }
        val reactive=mode==Phase.SPEAKING || mode==Phase.LISTENING || mode==Phase.GREETING
        val scale=AuraFit.scale(t,focus,if(reactive)strength else 1f)
        c.translate(width*(.5f+AuraFit.drift*sin(t*.68f)),height*(.5f+AuraFit.drift*cos(t*.87f)))
        c.scale(AuraFit.halfWidth(width,height)*scale,AuraFit.halfHeight(width,height)*scale)
        paint.shader=mist
        paint.alpha=(214*energy).toInt().coerceAtMost(255)
        c.drawCircle(0f,0f,1f,paint)
        for(i in ribbons.indices){
            val band=ribbons[i]
            band.shape(t,focus)
            silk.alpha=((when(i){0->228;1->215;2->155;else->78})*energy).toInt().coerceAtMost(255)
            c.drawBitmapMesh(if(mode==Phase.ERROR || mode==Phase.CANCELLED)warning else textures[i],Ribbon.STEPS,Ribbon.ROWS,band.vertices,0,null,0,silk)
            if(i==1) {
                c.save()
                c.translate(.08f*sin(t*.96f),.07f*cos(t*.81f))
                c.rotate(-22f+15f*sin(t))
                c.scale(.86f,.99f+.10f*cos(t))
                paint.shader=core
                paint.alpha=((208+25*sin(t*1.36f))*energy).toInt().coerceIn(0,255)
                c.drawCircle(0f,0f,.61f,paint)
                c.restore()
            }
        }
        if(!Energy.active(!still,isAttachedToWindow,shown,hasWindowFocus(),mode,age))return
        if(last>0){
            val delta=now-last
            debt=Ribbon.frameDebt(debt,delta)
            if(debt>=10) slow=true
        }
        last=now
        removeCallbacks(next)
        if(!getLocalVisibleRect(bounds)) return
        else if(slow) postOnAnimationDelayed(next,Energy.interval(true)-16)
        else postOnAnimation(next)
    }
}