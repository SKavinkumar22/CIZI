package com.cizi.assistant

import com.cizi.assistant.ui.Classic
import com.cizi.assistant.ui.Ribbon
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class PresenceTest {
    @Test fun sheetsReuseStorageAndRemainBounded(){
        repeat(4){ layer->
            val ribbon=Ribbon(layer)
            val buffer=ribbon.vertices
            for(i in 0..160){
                ribbon.shape(i*.37f,sin(i*.1f))
                assertSame(buffer,ribbon.vertices)
                assertTrue(buffer.all { it.isFinite() && abs(it)<2.2f })
            }
        }
    }
    @Test fun motionIsContinuousAndLayersAreDistinct(){
        val band=Ribbon(0)
        band.shape(1f,0f)
        val a=band.vertices.copyOf()
        band.shape(1.016f,0f)
        assertTrue(a.indices.maxOf { abs(a[it]-band.vertices[it]) } in .0001f..0.05f)
        val other=Ribbon(1)
        other.shape(1f,0f)
        assertFalse(other.vertices.contentEquals(a))
    }
    @Test fun slowFramesTriggerFallbackButIsolatedSpikesRecover(){
        var debt=Ribbon.frameDebt(0,60)
        repeat(3){debt=Ribbon.frameDebt(debt,16)}
        assertEquals(0,debt)
        repeat(5){debt=Ribbon.frameDebt(debt,30)}
        assertTrue(debt>=10)
    }
    @Test fun talkButtonContrast(){
        fun luminance(c:Int):Double{
            fun channel(n:Int):Double{
                val v=((c ushr n) and 255)/255.0
                return if(v<=.04045)v/12.92 else ((v+.055)/1.055).pow(2.4)
            }
            return .2126*channel(16)+.7152*channel(8)+.0722*channel(0)
        }
        for(bg in listOf(Classic.dusk,Classic.duskLight)){
            assertTrue((luminance(Classic.platinum)+.05)/(luminance(bg)+.05)>7)
        }
        assertTrue(Classic.touch>=48)
    }
}