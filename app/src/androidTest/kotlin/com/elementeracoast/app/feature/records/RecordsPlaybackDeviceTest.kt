package com.elementeracoast.app.feature.records
import android.content.ComponentName
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RecordsPlaybackDeviceTest {
 @Test fun actualAudioContinuesAfterControllerRelease(){
  val ins=InstrumentationRegistry.getInstrumentation();val ctx=ins.targetContext
  val file=File(ctx.cacheDir,"records-test-tone.wav")
  val count=16000*8;val b=ByteBuffer.allocate(44+count*2).order(ByteOrder.LITTLE_ENDIAN)
  b.put("RIFF".toByteArray()).putInt(36+count*2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(16000).putInt(32000).putShort(2).putShort(16).put("data".toByteArray()).putInt(count*2)
  repeat(count){b.putShort((sin(it*440*2*Math.PI/16000)*3000).toInt().toShort())};file.writeBytes(b.array())
  val launch=requireNotNull(ctx.packageManager.getLaunchIntentForPackage(ctx.packageName));ctx.startActivity(launch.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
  fun connect():MediaController {
   lateinit var f:com.google.common.util.concurrent.ListenableFuture<MediaController>
   ins.runOnMainSync{f=MediaController.Builder(ctx,SessionToken(ctx,ComponentName(ctx,RecordsService::class.java))).buildAsync()}
   return f.get(15,TimeUnit.SECONDS)
  }
  val c=connect();var second:MediaController?=null
  try {
   val store=RecordsStore(ctx);val built=store.tracks().filter{it.id.startsWith("daisy-bell-")}
   assertEquals(2,built.size)
   for(t in built){
    ins.runOnMainSync{c.setMediaItem(recordItem(t));c.prepare();c.play()}
    var position=0L;var duration=0L
    for(i in 0 until 40){Thread.sleep(150);ins.runOnMainSync{if(c.isPlaying){position=c.currentPosition;duration=c.duration}};if(position>200)break}
    assertTrue("Daisy actual decoded position",position>200)
    assertTrue("Daisy actual duration",kotlin.math.abs(duration-requireNotNull(t.duration_ms))<100)
    if(t.lyrics_kind=="timed")assertEquals("Daisy, Daisy,",RecordsContract.window(t,position)?.current?.text)else assertNull(RecordsContract.window(t,position))
    ins.runOnMainSync{c.pause()}
   }
   val review=store.addReview(built.first().id,"fixture review")
   assertTrue(RecordsStore(ctx).tracks().first{it.id==review.track_id}.reviews.any{it.id==review.id&&it.author=="owner"})
   println("RECORDS_NATIVE_DAISY_BOTH_DECODED REVIEW_SAVED")
   ins.runOnMainSync{c.setMediaItem(MediaItem.Builder().setMediaId("test-tone").setUri(Uri.fromFile(file)).build());c.prepare();c.play()}
   var pos=0L
   for(i in 0 until 30){Thread.sleep(200);ins.runOnMainSync{if(c.isPlaying)pos=c.currentPosition};if(pos>300)break}
   assertTrue("actual decoded position",pos>300)
   ins.runOnMainSync{c.release()}
   Thread.sleep(500);second=connect()
   ins.runOnMainSync{assertTrue(second!!.isPlaying);assertTrue(second!!.currentPosition>pos);second!!.pause();second!!.clearMediaItems()}
   println("RECORDS_NATIVE_AUDIO_OK")
  } finally {ins.runOnMainSync{second?.release()};file.delete()}
 }
}
