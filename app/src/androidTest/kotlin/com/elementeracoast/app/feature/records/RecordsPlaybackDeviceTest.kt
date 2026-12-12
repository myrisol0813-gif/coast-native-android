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
    if(t.lyrics_kind=="timed"){
     assertEquals("Daisy, Daisy,",RecordsContract.window(t,position)?.current?.text)
     for((at,before,after) in listOf(Triple(5760L,"Daisy, Daisy,","Give me your answer, do!"),Triple(39840L,"But you'll look sweet on the seat","Of a bicycle built for two!"))){
      ins.runOnMainSync{c.seekTo(at-600)};var seenBefore=false;var seenAfter=false
      for(i in 0 until 100){Thread.sleep(20);ins.runOnMainSync{val point=c.currentPosition;val text=RecordsContract.window(t,point)?.current?.text;if(point in (at-600) until at&&text==before)seenBefore=true;if(point>=at&&text==after)seenAfter=true};if(seenAfter)break}
      assertTrue("Daisy actual lyric crossing $at",seenBefore&&seenAfter)
     }
    }else assertNull(RecordsContract.window(t,position))
    ins.runOnMainSync{
     val observed=requireNotNull(LivePlayback.read?.invoke())
     assertEquals(t.title,observed.title)
     assertEquals("playing",observed.state)
     assertTrue(observed.position_ms>0)
     if(t.lyrics_kind=="none")assertNull(observed.lyrics)
     c.pause()
    }
   }
   val review=store.addReview(built.first().id,"fixture review")
   assertTrue(RecordsStore(ctx).tracks().first{it.id==review.track_id}.reviews.any{it.id==review.id&&it.author=="owner"})
   val list=store.savePlaylist(null,"fixture list",built.reversed().map{it.id});val ordered=store.savePlaylist(list.id,"renamed fixture",built.map{it.id});assertEquals(ordered,RecordsStore(ctx).playlists().single{it.id==list.id})
   ins.runOnMainSync{c.setMediaItems(built.map(::recordItem),0,0);c.prepare();c.play()}
   Thread.sleep(300);ins.runOnMainSync{c.seekToNextMediaItem();c.pause()};Thread.sleep(150)
   assertEquals(built.map{it.id},RecordsStore(ctx).restoredQueue().map{it.id});assertEquals(built.last().id,RecordsStore(ctx).lastId())
   ins.runOnMainSync{c.repeatMode=androidx.media3.common.Player.REPEAT_MODE_ALL;c.shuffleModeEnabled=true;c.volume=0.4f}
   for(i in 0 until 40){if(store.preferences().getBoolean("shuffle",false)&&store.preferences().getFloat("volume",1f)==0.4f)break;Thread.sleep(50)}
   assertTrue(store.preferences().getBoolean("shuffle",false))
   assertEquals(androidx.media3.common.Player.REPEAT_MODE_ALL,store.preferences().getInt("repeat",0))
   assertEquals(0.4f,store.preferences().getFloat("volume",1f),0.01f)
   ins.runOnMainSync{c.repeatMode=androidx.media3.common.Player.REPEAT_MODE_OFF;c.shuffleModeEnabled=false;c.volume=1f}
   store.deletePlaylist(list.id);assertTrue(store.tracks().containsAll(built.map{t->store.tracks().first{it.id==t.id}}));assertFalse(store.playlists().any{it.id==list.id})
   println("RECORDS_NATIVE_DAISY_BOTH_DECODED REVIEW_SAVED DAISY_LYRIC_CROSSINGS PLAYLIST_ROUNDTRIP")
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
