package com.elementeracoast.app.feature.daily.resthome

import android.os.SystemClock
import com.elementeracoast.app.BuildConfig
import java.util.concurrent.atomic.AtomicLong

/** Only the isolated, debug validation app retains bounded, content-free traces.
 * No documents, identities, exception text, SVG, paths, or screenshots. */
internal object RestHomeObservation{
    internal val enabled=BuildConfig.DEBUG&&BuildConfig.APPLICATION_ID.endsWith(".resthomevalidation")
    private val pages=AtomicLong()
    private val lock=Any()
    private val events=ArrayDeque<Event>()
    data class Event(val ms:Long,val nano:Long,val page:Long,val room:String,val stage:String,val detail:String){
        fun line()="ms="+ms+" page="+page+" room="+room+" stage="+stage+(if(detail.isEmpty())"" else " "+detail)
    }
    fun page():Long=if(enabled)pages.incrementAndGet()else 0
    fun record(page:Long,room:String,stage:String,detail:String=""){
        if(!enabled)return
        require(room in setOf("none","living","study","bedroom"))
        // Details are constructed only from fixed labels, phase values and numeric counters.
        synchronized(lock){
            if(events.size>=512)events.removeFirst()
            events.addLast(Event(SystemClock.elapsedRealtime(),System.nanoTime(),page,room,stage,detail))
        }
    }
    fun snapshot():List<Event> = synchronized(lock){events.toList()}
    fun metrics(room:String):String = synchronized(lock){events.lastOrNull{it.room==room&&it.stage=="FRAME_READY"}?.detail.orEmpty()}
    fun category(e:Throwable):String{
        if(e is RestHomeBadgeUnavailable)return "BADGE_UNAVAILABLE"
        val code=e.message
        val known=setOf("NATIVE_TIMING_CONTRACT","ANDROID_PNG_DECODE","ENGINE_UNKNOWN","RASTER_REQUEST_LIMIT",
            "XML_UTF8","XML_ROOT_STRUCTURE","XML_ROOT_NAMESPACE","SVG_ROOT_NAMESPACE","XML_DTD",
            "XML_DUPLICATED_NAMESPACE","XML_DUPLICATED_ATTRIBUTE","XML_UNKNOWN_NAMESPACE","XML_INVALID_NAMESPACE",
            "XML_DECLARATION","XML_INVALID_ATTRIBUTE","XML_INVALID_CHAR","XML_PARSE_OTHER",
            "FONT_INIT_PANIC","USVG_PARSE_PANIC","USVG_PARSE","PIXMAP_ALLOC_PANIC","PIXMAP_ALLOC",
            "RESVG_RENDER_PANIC","PNG_ENCODE_PANIC","PNG_ENCODE","JNI_UNEXPECTED_PANIC","JNI_INPUT","JNI_OUTPUT",
            "PREPARE_IllegalArgumentException","PREPARE_IllegalStateException","PREPARE_SAXParseException",
            "PREPARE_NullPointerException","PREPARE_NumberFormatException")
        if(code in known)return requireNotNull(code)
        return when(e){
            is UnsatisfiedLinkError->"JNI_LINK"
            is LinkageError->"LINKAGE"
            is kotlinx.coroutines.CancellationException->"CANCELLED"
            is IllegalArgumentException->"INVALID_ARGUMENT"
            is IllegalStateException->"INVALID_STATE"
            is NullPointerException->"NULL_VALUE"
            is java.io.IOException->"IO"
            else->"OTHER_EXCEPTION"
        }
    }
}
