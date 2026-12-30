package com.cizi.assistant.ui

import kotlin.math.*

/** Continuous sheets of light. Each column spans the full feathered width. */
internal class Ribbon(private val layer:Int) {
    companion object {
        const val STEPS=48
        const val ROWS=4
        fun frameDebt(score:Int,delta:Long)=
            (score+if(delta>23) 2 else -1).coerceIn(0,12)
    }
    val vertices=FloatArray((STEPS+1)*(ROWS+1)*2)
    // Horizontal drift vanishes at the tips. The cross-section always fits
    // inside the remaining vertical space, including at maximum focus.
    fun shape(time:Float,focus:Float){
        val phase=time*(.47f+layer*.071f)+layer*2.42f
        val lean=.19f*cos(phase*.64f)+.08f*focus
        val bend=.52f+.065f*sin(phase*.81f)
        for(i in 0..STEPS){
            val u=2f*i/STEPS-1f
            val falloff=1f-u*u
            val wave=u*(3.5f+layer*.42f)+phase
            val center=(lean*u+bend*sin(wave)+.105f*cos(5f*u-phase*.56f))*(.53f+.47f*falloff)
            val breadth=(1f-abs(center))*(.88f+.10f*cos(wave*.82f+layer))
            val shift=.09f*sin(wave+.7f)
            val curl=.135f*cos(wave*.73f)
            for(j in 0..ROWS){
                val k=2*(j*(STEPS+1)+i)
                val across=2f*j/ROWS-1f
                vertices[k]=u+falloff*(shift+across*curl)
                vertices[k+1]=center+across*breadth
            }
        }
    }
}

internal object AuraFit {
    const val drift=.014f
    fun scale(time:Float,focus:Float,strength:Float)=
        ((1f+.023f*sin(time*1.13f)+.012f*cos(time*.71f)-.04f*focus)*strength).coerceIn(.75f,1.04f)
    fun halfWidth(w:Int,h:Int)=min(w*.462f,h*.87f)
    fun halfHeight(w:Int,h:Int)=min(h*.465f,w*.39f)
    fun fade(u:Float):Float {
        val v=(1f-abs(u)).coerceIn(0f,1f)
        val t=(v*1.65f).coerceAtMost(1f)
        return t*t*(3f-2f*t)
    }
}