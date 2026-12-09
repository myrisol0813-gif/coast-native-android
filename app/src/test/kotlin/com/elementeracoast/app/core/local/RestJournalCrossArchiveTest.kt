package com.elementeracoast.app.core.local

import com.elementeracoast.app.core.remote.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Base64
import java.util.zip.GZIPInputStream

/** Actual Web collector output from the pinned successful candidate job.
 * Gzip is transport only; archive reader receives the verified original ZIP. */
class RestJournalCrossArchiveTest {
    private val app="com.elementeracoast.app"
    private val modules=setOf("chat","rest_journal","self_portrait")
    private fun resource(name:String)=requireNotNull(javaClass.getResourceAsStream("/"+name)).bufferedReader().use{it.readText()}
    private fun load(dir:File,label:String):Pair<ArchiveV2Manifest,ArchiveV2Stage>{
        val newer=label=="web-large-visible"
        val prefix=if(newer)"r49-" else "r48-"
        val provenance=Json.parseToJsonElement(resource(prefix+"web-provenance.json")).jsonObject
        assertEquals(if(newer)"54688b1fbdc14b5b6152f7d72ee82ee6588c4f17" else "284c1b6e86f7e27bc4b795f1fade7596e9bdaf13",provenance.getValue("commit").jsonPrimitive.content)
        assertEquals(if(newer)148024567101L else 148010456543L,provenance.getValue("job").jsonPrimitive.long)
        val m=provenance.getValue("archives").jsonObject.getValue(label).jsonObject
        val raw=GZIPInputStream(Base64.getDecoder().decode(resource(prefix+label+".zip.gz.b64").trim()).inputStream()).use{it.readBytes()}
        assertEquals(m.getValue("bytes").jsonPrimitive.int,raw.size)
        assertEquals(m.getValue("sha256").jsonPrimitive.content,MessageDigest.getInstance("SHA-256").digest(raw).joinToString(""){"%02x".format(it)})
        val zip=File(dir,label+".zip");zip.writeBytes(raw)
        val stage=ArchiveV2Stage(dir,label+"-stage")
        val manifest=ArchiveV2ZipReader.stage(zip,stage)
        assertEquals("backend",manifest.workspace)
        return manifest to stage
    }
    private fun noPartial(s:MemoryLocalPersistence){
        assertTrue(RemoteCacheStore(s,strictReads=true).conversations().isEmpty())
        assertNull(LocalPortraitStore(s).read("self_portrait"))
    }
    private fun compareJournal(expected:JsonObject,restored:JsonObject){
        for(k in listOf("notes","cycles","events","turns","active_cycle_id"))assertEquals(k,expected[k],restored[k])
        val cfg=restored.getValue("settings").jsonObject
        for(k in listOf("rest_enabled","excerpt_enabled","rest_history","excerpt_history"))assertEquals(k,JsonPrimitive(false),cfg[k])
    }
    @Test fun actualWebLargeZipWithEvidenceRestoresAtomically()=verifyLarge("web-large",false)
    @Test fun actualWebLargeZipWithVisibleAndHiddenExcerptEvidence()=verifyLarge("web-large-visible",true)
    private fun verifyLarge(label:String,visibleEvidence:Boolean){
        val dir=Files.createTempDirectory("web-journal-cross").toFile()
        try{
            val (m,stage)=load(dir,label)
            val expected=requireNotNull(ArchiveV2Journal.read(m,stage))
            assertEquals(267,expected.getValue("notes").jsonArray.size)
            val root=m.records.single{it.module=="rest_journal"&&it.id=="rest-home-owner"}
            assertTrue(root.dependencies.size>16)
            val revisions=ArchiveV2Knowledge.read(m,stage,setOf("self_portrait"),app).filter{it.kind=="self_portrait_revisions"}
            assertEquals(if(visibleEvidence)2 else 1,revisions.size)
            fun evidenceId(row:JsonObject)=Json.parseToJsonElement(row.getValue("evidence_note_ids_json").jsonPrimitive.content).jsonArray.single().jsonPrimitive.content
            val hiddenRevision=revisions.single{it.data.getValue("after_body")==JsonPrimitive("fixture portrait")}
            val evidence=evidenceId(hiddenRevision.data)
            val source=expected.getValue("notes").jsonArray.map{it.jsonObject}.single{it.getValue("id").jsonPrimitive.content==evidence}
            assertEquals("fixture entry",source.getValue("body").jsonPrimitive.content)
            val target=MemoryLocalPersistence()
            val preview=ArchiveV2Local.restore(m,stage,modules,app,target,false)
            assertTrue(preview.counts.getValue("rest_journal").ready>=267)
            assertNull(LocalRestJournal(target).archive());noPartial(target)
            val broken=m.copy(records=m.records.map{if(it==root)it.copy(dependencies=it.dependencies.drop(1))else it})
            assertTrue(runCatching{ArchiveV2Local.restore(broken,stage,modules,app,target,true)}.isFailure)
            assertNull(LocalRestJournal(target).archive());noPartial(target)
            val conflict=MemoryLocalPersistence()
            LocalRestJournal(conflict).saveSettings(0,LocalRestJournal.Settings(excerpt_enabled=true))
            val before=LocalRestJournal(conflict).archive()
            assertTrue(runCatching{ArchiveV2Local.restore(m,stage,modules,app,conflict,true)}.isFailure)
            assertEquals(before,LocalRestJournal(conflict).archive());noPartial(conflict)
            ArchiveV2Local.restore(m,stage,modules,app,target,true)
            compareJournal(expected,requireNotNull(LocalRestJournal(target).archive()))
            assertEquals(revisions.map{it.data}.sortedBy{it.getValue("revision").jsonPrimitive.int},LocalPortraitStore(target).read("self_portrait")!!.revisions.sortedBy{it.getValue("revision").jsonPrimitive.int})
            val exact=LocalRestJournal(target).notes(buildJsonObject{put("note_id",evidence)}).getValue("items").jsonArray.single().jsonObject
            assertEquals(source.getValue("body"),exact.getValue("body"))
            // The pinned Web producer deliberately hid user-b after confirming
            // this evidence. Preserve its exact ID/text, but never revive its link.
            fun originalVariant(note:JsonObject):JsonObject{
                val cid=note.getValue("conversation_id").jsonPrimitive.content
                val row=m.records.single{it.module=="chat"&&it.id==cid}
                val descriptor=m.objects.single{it.objectSha256==row.recordObject}
                val envelope=Json.parseToJsonElement(stage.verify(descriptor,1800000L).readBytes().decodeToString(throwOnInvalidSequence=true)).jsonObject
                val data=envelope.getValue("data").jsonObject
                assertEquals(JsonPrimitive(cid),data.getValue("conversation").jsonObject.getValue("id"))
                val history=Json.parseToJsonElement(data.getValue("history_json").jsonPrimitive.content).jsonObject
                val turn=history.getValue("turns").jsonArray.map{it.jsonObject}.single{it.getValue("id")==note.getValue("turn_id")}
                return turn.getValue("user").jsonObject.getValue("variants").jsonArray.map{it.jsonObject}.single{it.getValue("id")==note.getValue("user_variant_id")}
            }
            val archivedHidden=originalVariant(source)
            assertEquals(JsonPrimitive(true),archivedHidden.getValue("hidden"))
            assertEquals(JsonPrimitive("fixture b"),archivedHidden.getValue("content"))
            val cache=RemoteCacheStore(target,strictReads=true)
            val restoredHidden=cache.history(source.getValue("conversation_id").jsonPrimitive.content)!!.turns
                .single{it.id==source.getValue("turn_id").jsonPrimitive.content}.user.variants
                .single{it.id==source.getValue("user_variant_id").jsonPrimitive.content}
            assertTrue(restoredHidden.hidden);assertEquals("fixture b",restoredHidden.content)
            assertFalse(exact.containsKey("source_target"))
            // Positive reference: the real exit note in the same immutable ZIP,
            // from the exact still-visible user-c, not a guessed replacement for user-b.
            val visible=expected.getValue("notes").jsonArray.map{it.jsonObject}.single{it.getValue("body")==JsonPrimitive("fixture exit")&&it.getValue("turn_id")==JsonPrimitive("turn-c")}
            if(visibleEvidence){
                val positive=revisions.single{it.data.getValue("after_body")==JsonPrimitive("fixture portrait with visible evidence")}
                assertEquals(visible.getValue("id").jsonPrimitive.content,evidenceId(positive.data))
                assertNotEquals(evidence,evidenceId(positive.data))
            }
            val archivedVisible=originalVariant(visible)
            assertNotEquals(JsonPrimitive(true),archivedVisible["hidden"])
            assertEquals(JsonPrimitive("fixture c"),archivedVisible.getValue("content"))
            val visibleNote=LocalRestJournal(target).notes(buildJsonObject{put("note_id",visible.getValue("id"))}).getValue("items").jsonArray.single().jsonObject
            assertEquals(visible.getValue("body"),visibleNote.getValue("body"))
            val link=visibleNote.getValue("source_target").jsonObject
            assertEquals(visible.getValue("conversation_id"),link.getValue("conversation_id"))
            assertEquals(visible.getValue("turn_id"),link.getValue("turn_id"))
            assertEquals(visible.getValue("user_variant_id"),link.getValue("message_id"))
            val history=cache.history(link.getValue("conversation_id").jsonPrimitive.content)!!
            val turn=history.turns.single{it.id==link.getValue("turn_id").jsonPrimitive.content}
            assertEquals("fixture c",turn.user.variants.single{it.id==link.getValue("message_id").jsonPrimitive.content&&!it.hidden}.content)
            val pending=expected.getValue("events").jsonArray.map{it.jsonObject}.single{it.getValue("id").jsonPrimitive.content=="outside-pending"}
            val restoredEvent=LocalRestJournal(target).events(pending.getValue("conversation_id").jsonPrimitive.content,null,pending.getValue("model").jsonPrimitive.content).getValue("items").jsonArray.map{it.jsonObject}.single{it.getValue("id").jsonPrimitive.content=="outside-pending"}
            assertEquals(JsonPrimitive(true),restoredEvent["delivery_frozen"]);assertEquals(JsonNull,restoredEvent["delivered_at"])
            assertEquals(0,ArchiveV2Local.restore(m,stage,modules,app,target,true).counts.getValue("rest_journal").ready)
        }finally{dir.deleteRecursively()}
    }
    @Test fun actualWebLegacySingleRecordRestoresWithoutReplay(){
        val dir=Files.createTempDirectory("r48-web-legacy").toFile()
        try{
            val (m,stage)=load(dir,"web-legacy")
            assertEquals(1,m.records.count{it.module=="rest_journal"})
            assertTrue(m.records.single{it.module=="rest_journal"}.dependencies.isEmpty())
            val expected=requireNotNull(ArchiveV2Journal.read(m,stage))
            val target=MemoryLocalPersistence();val selection=setOf("rest_journal")
            ArchiveV2Local.restore(m,stage,selection,app,target,false)
            assertNull(LocalRestJournal(target).archive())
            ArchiveV2Local.restore(m,stage,selection,app,target,true)
            compareJournal(expected,requireNotNull(LocalRestJournal(target).archive()))
            val frozen=Json.parseToJsonElement(target.get(LocalRestJournal.KEY)).jsonObject.getValue("frozenDeliveryIds").jsonArray
            assertTrue(frozen.contains(JsonPrimitive("outside-pending")))
            assertEquals(0,ArchiveV2Local.restore(m,stage,selection,app,target,true).counts.getValue("rest_journal").ready)
        }finally{dir.deleteRecursively()}
    }
}
