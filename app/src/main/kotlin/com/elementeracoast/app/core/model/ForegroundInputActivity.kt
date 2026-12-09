package com.elementeracoast.app.core.model

/** Process-memory estimate only. No text, event list, background timer or storage. */
internal class ForegroundInputActivity{
    private var last:Long?=null
    private var total=0L
    private var epoch=0L
    fun observe(at:Long){
        last?.let{if(at>=it&&at-it<=2000)total=(total+at-it).coerceAtMost(600000)}
        last=at
    }
    fun reset(){last=null;total=0;epoch++}
    fun take():Int?{val seconds=((total+500)/1000).toInt();reset();return seconds.takeIf{it>0}}
    fun takeGrant(): (()->Int?)?{val seconds=take()?:return null;val captured=epoch;var used=false;return {if(used||epoch!=captured)null else{used=true;seconds}}}
}
