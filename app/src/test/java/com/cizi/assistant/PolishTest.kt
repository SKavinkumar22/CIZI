package com.cizi.assistant

import com.cizi.assistant.ui.*
import org.junit.Test
import org.junit.Assert.*
import kotlin.math.*

class PolishTest {
    @Test fun auraFitsAcrossAspectRatiosAndVoicePeaks(){
        for((w,h) in listOf(640 to 384, 320 to 148, 580 to 192, 280 to 132)){
            val peak=AuraFit.scale(0f,-1f,1.2f)
            assertTrue(AuraFit.halfWidth(w,h)*peak + w*AuraFit.drift < w*.5f)
            assertTrue(AuraFit.halfHeight(w,h)*peak + h*AuraFit.drift < h*.5f)
        }
    }
    @Test fun everyLayerStaysInsideTheFeatheredEnvelope(){
        repeat(4){ layer ->
            val ribbon=Ribbon(layer)
            repeat(1000){ sample ->
                ribbon.shape(sample*.113f,sin(sample*.09f))
                assertTrue(ribbon.vertices.all { abs(it)<=1f })
            }
        }
    }
    @Test fun targetWidthAtOuterShoulderOnA33(){
        val shoulder=.86f
        assertTrue(AuraFit.fade(shoulder)>.1f)
        for(i in 0..500){
            val fraction=2*AuraFit.halfWidth(640,384)*shoulder*AuraFit.scale(i*.1f,0f,1f)/640
            assertTrue(fraction in .75f.. .85f)
        }
    }
    @Test fun edgeTransparencyAndSymmetry(){
        assertEquals(0f,AuraFit.fade(1f))
        assertEquals(1f,AuraFit.fade(0f))
        for(i in 1..100){
            val x=i/100f
            assertEquals(AuraFit.fade(-x),AuraFit.fade(x))
            assertTrue(AuraFit.fade(x)<=AuraFit.fade((i-1)/100f))
        }
    }
    @Test fun compactControlsRetainTouchArea(){
        assertEquals(34,Classic.touch-2*Classic.toolInset)
        assertTrue(Classic.touch>=48 && Classic.settingsRow>=Classic.touch)
    }
}