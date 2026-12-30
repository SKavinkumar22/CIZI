package com.cizi.assistant

import com.cizi.assistant.ui.Rose
import kotlin.math.pow
import org.junit.Assert.*
import org.junit.Test

class QualityTest {
    private fun luminance(color:Int):Double {
        fun linear(shift:Int):Double {
            val c=((color ushr shift) and 255)/255.0
            return if(c<=.04045) c/12.92 else ((c+.055)/1.055).pow(2.4)
        }
        return .2126*linear(16)+.7152*linear(8)+.0722*linear(0)
    }
    private fun checkPair(a:Int,b:Int){
        val x=luminance(a)+.05
        val y=luminance(b)+.05
        assertTrue("Contrast below 4.5",maxOf(x,y)/minOf(x,y)>=4.5)
    }
    @Test fun midnightContrast(){
        for(bg in listOf(Rose.plum,Rose.velvet))
            for(fg in listOf(Rose.ivory,Rose.mauve,Rose.pink,Rose.peach,Rose.lavender)) checkPair(bg,fg)
    }
    @Test fun ivoryContrast(){
        for(bg in listOf(Rose.ivory,Rose.blush))
            for(fg in listOf(Rose.plum,Rose.muted,Rose.berry,Rose.grape,Rose.bronze)) checkPair(bg,fg)
    }
    @Test fun gradientLabels(){
        Rose.gradient.forEach { checkPair(it,Rose.plum) }
    }
    @Test fun layoutAndMotionBoundaries(){
        assertTrue(Rose.touch>=48)
        assertTrue(Rose.fade in 150L..300L)
        for(value in 0..64) assertEquals(0,Rose.grid(value)%4)
        assertTrue(Rose.compact(360,1.15f))
        assertFalse(Rose.compact(360,1f))
    }
}