package com.elementeracoast.app.feature.records
import kotlinx.serialization.json.*
import kotlinx.serialization.encodeToString
import android.content.ComponentName
import com.elementeracoast.app.core.local.*
import com.elementeracoast.app.feature.wolf.OfflineV2HtmlArchive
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
 @Test fun webMetadataEnvelopeMatches(){
  val data=ArchiveLibrary(1,
   listOf(ArchiveTrack("id-1","Test","","local","none",emptyList(),"",emptyList(),false,null,null,null)),
   listOf(RecordPlaylist("p","List",listOf("id-1"))),
   RecordSettings(listOf("id-1"),"id-1",0L,0.5f,"off",false,true,false))
  RecordArchive.validate(data)
  val bytes=Json{encodeDefaults=true}.encodeToString(RecordEnvelope("device_records",data)).encodeToByteArray()
  assertEquals("74e6129bfb2ddde8cb423575013ba05bf1a95354a358f1ddbdc58b20a2ef6e69",RecordArchive.describe(bytes.inputStream()).objectSha256)
 }
 @Test fun deviceArchivePortableRoundTrip(){
  val app=InstrumentationRegistry.getInstrumentation().targetContext
  val dir=java.nio.file.Files.createTempDirectory(app.cacheDir.toPath(),"records-roundtrip").toFile()
  fun workspace(label:String)=object:android.content.ContextWrapper(app){
   override fun getApplicationContext():android.content.Context=this
   override fun getFilesDir()=File(dir,label).apply{mkdirs()}
   override fun getSharedPreferences(name:String,mode:Int)=app.getSharedPreferences(dir.name+label,mode)
  }
  try{
   val src=workspace("input");val dest=workspace("output");val metadata=workspace("metadata")
   val library=RecordsStore(src)
   val first=library.tracks().first()
   val tone=File(src.filesDir,"test.wav")
   app.assets.open("records/daisy-electronic.wav").use{input->tone.outputStream().use{input.copyTo(it)}}
   val custom=RecordTrack("test-id","device test",Uri.fromFile(tone).toString())
   library.saveTracks(library.tracks()+custom.copy(favorite=true))
   val photo=File(src.filesDir,"sample.png")
   app.resources.openRawResource(com.elementeracoast.app.R.drawable.orbit_disc).use{input->photo.outputStream().use{input.copyTo(it)}}
   val picker=RecordFiles(src,library)
   val photoUri=Uri.fromFile(photo)
   val preview=picker.preview(photoUri,1024)
   val frame=CoverCrop(zoom=2f).drag(preview.width,preview.height,320f,80f,-42f)
   assertNull(RecordsStore(src).tracks().single{it.id==custom.id}.cover)
   picker.setCover(custom.id,photoUri,frame)
   picker.preview(photoUri,512)
   val reopened=RecordsStore(src).tracks().single{it.id==custom.id}
   assertEquals(frame,reopened.crop)
   assertArrayEquals(photo.readBytes(),File(src.filesDir,"records/"+reopened.cover).readBytes())
   library.saveLyrics(custom.id,"[00:00.123]fixture")
   val review=library.addReview(custom.id,"test review")
   val playlist=library.savePlaylist(null,"queue",listOf(custom.id,first.id))
   val m=ArchiveV2Manifest("elementera-coast-archive",2,"local",app.packageName,java.time.Instant.now().toString(),
    ArchiveV2Manifests.modules.map{ArchiveV2Coverage(it,"unavailable",0)},emptyList(),emptyList())
   val base=File(dir,"base.zip");ArchiveV2ZipWriter(base.outputStream()).use{it.finish(m)}
   library.savePlayback(custom.id,123L,listOf(custom.id,first.id))
   val metadataZip=File(dir,"metadata.zip")
   val metadataManifest=RecordArchive(src).append(base,m,metadataZip,false)
   val metadataStage=ArchiveV2Stage(dir,"metadata-verified")
   assertEquals(metadataManifest,ArchiveV2ZipReader.stage(metadataZip,metadataStage))
   RecordArchive(metadata).restore(metadataManifest,metadataStage,true)
   val metadataStore=RecordsStore(metadata)
   assertTrue(metadataStore.tracks().single{it.id==custom.id}.uri.isBlank())
   assertEquals(listOf(custom.id,first.id),metadataStore.savedQueue())
   assertEquals(listOf(first.id),metadataStore.restoredQueue().map{it.id})
   assertEquals(custom.id,metadataStore.lastId());assertEquals(123L,metadataStore.lastPosition())
   val exportedAgain=File(dir,"metadata-again.zip")
   val again=RecordArchive(metadata).append(base,m,exportedAgain,false)
   val againStage=ArchiveV2Stage(dir,"metadata-again-verified")
   assertEquals(again,ArchiveV2ZipReader.stage(exportedAgain,againStage))
   val row=again.records.single{it.id==RecordArchive.ID}
   val objectFile=againStage.verify(again.objects.single{it.objectSha256==row.recordObject},16001000)
   val envelope=Json.decodeFromString(RecordEnvelope.serializer(),objectFile.readText())
   assertEquals(listOf(custom.id,first.id),envelope.data.settings.queue)
   assertEquals(custom.id,envelope.data.settings.current);assertEquals(123L,envelope.data.settings.position_ms)
   val zip=File(dir,"full.zip")
   val source=RecordArchive(src).append(base,m,zip,true)
   val stage=ArchiveV2Stage(dir,"verified");assertEquals(source,ArchiveV2ZipReader.stage(zip,stage))
   RecordArchive(metadata).restore(source,stage,true)
   assertEquals(listOf(custom.id,first.id),metadataStore.restoredQueue().map{it.id})
   assertEquals(custom.id,metadataStore.lastId())
   val restore=RecordArchive(dest)
   restore.restore(source,stage,false);assertEquals(2,RecordsStore(dest).tracks().size)
   restore.restore(source,stage,true);restore.restore(source,stage,true)
   val restored=RecordsStore(dest)
   assertEquals(playlist,restored.playlists().single())
   val copy=restored.tracks().single{it.id==custom.id}
   assertEquals(frame,copy.crop);assertTrue(copy.favorite)
   assertNotNull(RecordFiles(dest,restored).bitmap(requireNotNull(copy.cover),512))
   assertEquals(review,copy.reviews.single());assertEquals(123L,copy.lyrics.single().at_ms)
   assertArrayEquals(tone.readBytes(),File(requireNotNull(Uri.parse(copy.uri).path)).readBytes())
   val html=File(dir,"read.zip");html.outputStream().use{OfflineV2HtmlArchive.write(zip,it)}
   java.util.zip.ZipFile(html).use{z->
    val text=z.getInputStream(z.getEntry("records/1.html")).bufferedReader().use{it.readText()}
    assertTrue(text.contains("test review")&&text.contains("<audio")&&text.contains("transform-origin")&&text.contains("我的收藏"))
   }
   val files=RecordFiles(dest,restored)
   val text=File(dir,"test.txt")
   text.writeBytes("A\r\nB".toByteArray(Charsets.UTF_16))
   assertEquals("A\nB",files.readText(Uri.fromFile(text)))
   assertTrue(runCatching{files.deleteTrack(first.id)}.isFailure)
   val shared=copy.copy(id="shared",reviews=emptyList())
   val original=File(requireNotNull(Uri.parse(copy.uri).path))
   restored.saveTracks(restored.tracks()+shared)
   restored.savePlayback(copy.id,50L,listOf(copy.id,first.id))
   assertTrue(files.deleteTrack(copy.id))
   assertTrue(original.exists())
   assertEquals(listOf(first.id),restored.playlists().single().track_ids)
   assertEquals(first.id,restored.lastId());assertEquals(0L,restored.lastPosition())
   assertTrue(files.deleteTrack(shared.id))
   assertFalse(original.exists())
   assertTrue(RecordFiles(src,library).deleteTrack(custom.id))
   assertTrue(tone.exists())
   // Use the actual import and replacement pipeline on ordinary fixture audio.
   val sourceFiles=RecordFiles(src,library)
   val imported=sourceFiles.importAudio(Uri.fromFile(tone),false)
   val owned=File(requireNotNull(Uri.parse(imported.uri).path))
   assertTrue(owned.isFile);assertArrayEquals(tone.readBytes(),owned.readBytes())
   library.update(imported.id){it.copy(title="repaired fixture",artist="fixture artist")}
   library.saveLyrics(imported.id,"[00:00.123]repaired line")
   val retainedReview=library.addReview(imported.id,"retained after repair")
   val retainedList=library.savePlaylist(null,"repair queue",listOf(imported.id,first.id))
   assertTrue(owned.delete())
   val repaired=sourceFiles.importAudio(Uri.fromFile(tone),false,imported.id)
   assertEquals(imported.id,repaired.id);assertNotEquals(imported.uri,repaired.uri)
   assertEquals("repaired fixture",repaired.title);assertEquals("fixture artist",repaired.artist)
   assertEquals(123L,repaired.lyrics.single().at_ms);assertEquals(retainedReview,repaired.reviews.single())
   assertEquals(retainedList,library.playlists().single{it.id==retainedList.id})
   val repairedFile=File(requireNotNull(Uri.parse(repaired.uri).path))
   assertArrayEquals(tone.readBytes(),repairedFile.readBytes())
   assertTrue(sourceFiles.deleteTrack(repaired.id));assertFalse(repairedFile.exists());assertTrue(tone.exists())
   assertEquals(listOf(first.id),library.playlists().single{it.id==retainedList.id}.track_ids)
  }finally{app.deleteSharedPreferences(dir.name+"input");app.deleteSharedPreferences(dir.name+"output");app.deleteSharedPreferences(dir.name+"metadata");dir.deleteRecursively()}
 }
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
     assertTrue(LivePlayback.playing.value)
     assertEquals(t.title,observed.title)
     assertEquals("playing",observed.state)
     assertTrue(observed.position_ms>0)
     if(t.lyrics_kind=="none")assertNull(observed.lyrics)
     c.pause()
    }
   }
   val commands=RecordCommands(ctx)
   fun command(action:String)=commands.execute("control",buildJsonObject{
    put("action",action)
    if(action=="play")put("track_id",built.first().id)
    if(action=="seek")put("position_ms",500)
   },"fixture-model"){true}.getValue("playback").jsonObject
   assertEquals("playing",command("play").getValue("state").jsonPrimitive.content)
   assertEquals(built.last().id,command("next").getValue("track_id").jsonPrimitive.content)
   assertEquals("paused",command("pause").getValue("state").jsonPrimitive.content)
   assertFalse(LivePlayback.playing.value)
   assertEquals(500L,command("seek").getValue("position_ms").jsonPrimitive.long)
   val query=buildJsonObject{put("action","search");put("query","Daisy")}
   assertTrue(runCatching{commands.execute("read",query,"fixture-model"){false}}.isFailure)
   val hits=commands.execute("read",query,"fixture-model"){true}
   assertEquals(2,hits.getValue("items").jsonArray.size)
   assertFalse(hits.toString().contains("uri"))
   val saved=commands.execute("review",buildJsonObject{put("track_id",built.first().id);put("body","fixture")}, "fixture-model"){true}
   assertEquals("fixture-model",saved.getValue("saved").jsonObject.getValue("model_version").jsonPrimitive.content)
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
