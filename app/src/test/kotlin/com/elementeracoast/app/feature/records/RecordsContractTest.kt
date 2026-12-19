package com.elementeracoast.app.feature.records
import org.junit.Test
import org.junit.Assert.*
class RecordsContractTest {
 @Test fun captureDoesNotFollowNextPositionOrIncludePrivatePaths(){
  val lrc=RecordsContract.stampLine("first\nsecond",1,1234)
  assertEquals("first\n[00:01.234]second",lrc)
  val t=RecordTrack("id","test","content://private/path",lyrics_kind="timed",lyrics=RecordsContract.parseLrc(lrc))
  val first=requireNotNull(RecordsContract.projection(RecordsContract.snapshot(t,"playing",1300,4000,10)))
  val next=requireNotNull(RecordsContract.projection(RecordsContract.snapshot(t.copy(lyrics_kind="plain"),"paused",1700,4000,20)))
  assertTrue(first.asReality().contains("1300 / 4000"))
  assertTrue(first.asReality().contains("second"))
  assertFalse(first.asReality().contains("content://"))
  assertFalse(next.asReality().contains("second"))
  assertNull(RecordsContract.projection(RecordsContract.snapshot(t,"error",0,4000)))
 }
 @Test fun portableRecordWireRejectsConflictsAndPaths(){
  val t=ArchiveTrack("fixture","test","","local","plain",emptyList(),"text",emptyList(),false,null,null,null)
  val p=RecordPlaylist("set","list",listOf(t.id))
  val data=ArchiveLibrary(1,listOf(t),listOf(p),RecordSettings(p.track_ids,t.id,0,1f,"all",false,true,true))
  RecordArchive.validate(data)
  assertTrue(runCatching{RecordArchive.validate(data.copy(tracks=listOf(t,t)))}.isFailure)
  assertTrue(runCatching{RecordArchive.validate(data.copy(tracks=listOf(t.copy(id="../x"))))}.isFailure)
  val bytes=ByteArray(1048580){(it%31).toByte()}
  val d=RecordArchive.describe(bytes.inputStream())
  assertEquals(2,d.chunks.size)
  assertEquals(d,com.elementeracoast.app.core.local.ArchiveV2Chunks.validate(d))
 }
 @Test fun cropAndAuthoredFavorites(){
  val crop=CoverCrop().drag(1024,512,300f,200f,120f)
  assertEquals(0f,crop.x,0f);assertEquals(.5f,crop.y,0f)
  val r=RecordReview("r","t","model","test-model","2026-01-01T00:00:00Z","nice")
  val t=RecordTrack("t","song","",reviews=listOf(r,r.copy(author="owner",body="#收藏")))
  assertTrue(t.modelFavorites().isEmpty())
  val saved=t.copy(reviews=t.reviews+r.copy(body="note\n#收藏"))
  assertEquals(setOf("test-model"),saved.modelFavorites())
  assertTrue(saved.copy(reviews=saved.reviews+r.copy(body="#取消收藏")).modelFavorites().isEmpty())
 }
 @Test fun lyricsAndSnapshot(){
  val lyrics=RecordsContract.parseLrc("[00:02.50][00:05.125]one\n[00:01]zero\n[00:99]bad")
  assertEquals(listOf(1000L,2500L,5125L),lyrics.map{it.at_ms})
  val t=RecordTrack("local-id","Test","content://test",lyrics_kind="timed",lyrics=lyrics)
  assertEquals(lyrics,RecordsContract.parseLrc(RecordsContract.editable(t.copy(lyrics_text="zero\none"))))
  assertEquals("zero",RecordsContract.window(t,2499)?.current?.text)
  assertEquals("one",RecordsContract.window(t,2500)?.current?.text)
  assertNull(RecordsContract.window(t,0)?.current)
  assertNull(RecordsContract.snapshot(t,"paused",2500,-1,10).duration_ms)
  assertNull(RecordsContract.window(t.copy(lyrics_kind="plain"),0))
 }
}