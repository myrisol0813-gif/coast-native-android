package com.elementeracoast.app.feature.records
import org.junit.Test
import org.junit.Assert.*
class RecordsContractTest {
 @Test fun nextUpUsesTheCurrentSlotAfterRemoval(){
    val q=listOf("before","now","after")
    assertEquals(1,recordNextIndex(q,"now","before"))
    assertEquals(2,recordNextIndex(q,"now","after"))
    assertEquals(2,recordNextIndex(q,"now","outside"))
    assertNull(recordNextIndex(q,"now","now"))
    assertNull(recordNextIndex(q,null,"after"))
    assertEquals("61:02",recordTime(3662000L))
    val list=listOf(RecordTrack("a","first","asset:1",artist="artist"),RecordTrack("b","second","asset:2",reviews=listOf(RecordReview("r","b","owner",null,"0","summer"))))
    assertEquals("a",recordSearch(list," Artist ").single().id)
    assertEquals("b",recordSearch(list,"summer").single().id)
    assertEquals(list,recordSearch(list," "))
 }
 @Test fun notebookFilterKeepsSequenceAndOriginalStatus(){
    fun paper(i:Int,status:String)=com.elementeracoast.app.core.remote.RemoteNotebookPaper(
        "p"+i,i,1,"sample "+i,status,1,0L,null,"model","c","window","chat","t","v")
    val all=listOf(paper(3,"pending"),paper(2,"confirmed"),paper(1,"pending"))
    fun filter(q:String,status:String)=com.elementeracoast.app.feature.memory.notebookMatches(all,q,status).map{it.seq}
    assertEquals(listOf(3,1),filter("Window","pending"))
    assertEquals(listOf(2),filter("#2","all"))
    assertEquals(listOf(3,2,1),filter("model","all"))
    assertTrue(filter("sample 2","pending").isEmpty())
 }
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
 @Test fun lyricsAndSnapshot(){
  val lyrics=RecordsContract.parseLrc("[00:02.50][00:05.125]one\n[00:01]zero\n[00:99]bad")
  assertEquals(listOf(1000L,2500L,5125L),lyrics.map{it.at_ms})
  val t=RecordTrack("local-id","Test","content://test",lyrics_kind="timed",lyrics=lyrics)
  assertEquals("zero",RecordsContract.window(t,2499)?.current?.text)
  assertEquals("one",RecordsContract.window(t,2500)?.current?.text)
  assertNull(RecordsContract.window(t,0)?.current)
  assertNull(RecordsContract.snapshot(t,"paused",2500,-1,10).duration_ms)
  assertNull(RecordsContract.window(t.copy(lyrics_kind="plain"),0))
 }
}