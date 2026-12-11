package com.elementeracoast.app.feature.records
import org.junit.Test
import org.junit.Assert.*
class RecordsContractTest {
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