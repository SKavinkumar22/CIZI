package com.cizi.assistant.voice

enum class Phase { IDLE, LISTENING, THINKING, SPEAKING, GREETING, PROCESSING, ERROR, OFFLINE, SLEEP, UNAVAILABLE, CANCELLED }

object Energy {
    fun blend(from:Float,to:Float,age:Long):Float {
        val u=(age/240f).coerceIn(0f,1f)
        return from+(to-from)*u*u*(3f-2f*u)
    }
    fun active(motion:Boolean,attached:Boolean,visible:Boolean,focused:Boolean,phase:Phase,age:Long)=
        motion && attached && visible && focused && !(phase==Phase.SLEEP && age>=1200)
    fun level(input:Float)=if(input.isFinite()) input.coerceIn(0f,1f) else 0f
    fun phaseAt(phase:Phase,age:Long)=if(phase==Phase.GREETING && age>=1200) Phase.IDLE else phase
    fun interval(slow:Boolean)=if(slow) 33L else 16L
    fun strength(phase:Phase,age:Long,amplitude:Float):Float=when(phase){
        Phase.GREETING -> .8f+.2f*(age/1200f).coerceIn(0f,1f)
        Phase.SPEAKING -> .88f+.22f*level(amplitude)
        Phase.LISTENING -> .92f+.16f*level(amplitude)
        Phase.SLEEP -> 1f-(age/1200f).coerceIn(0f,1f)*.94f
        Phase.OFFLINE,Phase.UNAVAILABLE -> .58f
        Phase.CANCELLED -> .7f
        else -> 1f
    }
}