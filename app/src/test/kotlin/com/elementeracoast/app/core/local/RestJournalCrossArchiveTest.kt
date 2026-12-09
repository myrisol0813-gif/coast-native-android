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
    @Test fun actualWebBehaviorZipFreezesOriginalAuthority(){
        val meta=Json.parseToJsonElement(resource("r78/web-behavior-provenance.json")).jsonObject
        assertEquals("84db1a00d12259e514c97115373441aa49919838",meta.getValue("commit").jsonPrimitive.content)
        assertEquals(148585208935L,meta.getValue("job").jsonPrimitive.long)
        val bytes=GZIPInputStream(Base64.getDecoder().decode(resource("r78/web-behavior.zip.gz.b64").trim()).inputStream()).use{it.readBytes()}
        assertEquals(8031,bytes.size)
        assertEquals(meta.getValue("sha256").jsonPrimitive.content,MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(""){"%02x".format(it)})
        val dir=Files.createTempDirectory("r78-web-behavior").toFile()
        try{
            val zip=File(dir,"original.zip");zip.writeBytes(bytes)
            val stage=ArchiveV2Stage(dir,"stage");val manifest=ArchiveV2ZipReader.stage(zip,stage)
            assertEquals("backend",manifest.workspace)
            val expected=requireNotNull(ArchiveV2Journal.read(manifest,stage))
            val reading=java.io.ByteArrayOutputStream();com.elementeracoast.app.feature.wolf.OfflineV2HtmlArchive.write(zip,reading)
            val pages=mutableListOf<String>();java.util.zip.ZipInputStream(java.io.ByteArrayInputStream(reading.toByteArray())).use{z->while(true){val entry=z.nextEntry?:break;if(entry.name.endsWith(".html"))pages.add(z.readBytes().decodeToString())}}
            assertTrue(pages.any{it.contains("模型动作记录，不重放")&&it.contains("cheer")&&it.contains("book")&&!it.contains("<script")})
            val e=expected.getValue("events").jsonArray.single().jsonObject
            assertEquals(JsonPrimitive("behavior"),e["kind"])
            val body=LocalRestJournal.behaviorBody(e.getValue("body").jsonPrimitive.content)
            assertEquals(JsonPrimitive("sit"),body["pose"]);assertEquals(JsonPrimitive("book"),body["prop"]);assertEquals(JsonPrimitive("cheer"),body["short"])
            val target=MemoryLocalPersistence();val modules=setOf("rest_journal")
            ArchiveV2Local.restore(manifest,stage,modules,app,target,false)
            assertNull(LocalRestJournal(target).archive())
            ArchiveV2Local.restore(manifest,stage,modules,app,target,true)
            compareJournal(expected,requireNotNull(LocalRestJournal(target).archive()))
            assertEquals(0,ArchiveV2Local.restore(manifest,stage,modules,app,target,true).counts.getValue("rest_journal").ready)
            // This ZIP intentionally carries only the journal. Install a
            // synthetic matching owner source and appearance to test that
            // even the exact identity cannot reactivate imported actions.
            val cid=e.getValue("conversation_id").jsonPrimitive.content;val model=e.getValue("model").jsonPrimitive.content
            val cycle=e.getValue("cycle_id").jsonPrimitive.content
            val tid=e.getValue("source_turn_id").jsonPrimitive.content;val uid=e.getValue("source_user_id").jsonPrimitive.content
            val count=expected.getValue("turns").jsonArray.map{it.jsonObject}.single{it["turn_id"]==JsonPrimitive(tid)}
            val replyId=Json.parseToJsonElement(count.getValue("reply_ids_json").jsonPrimitive.content).jsonArray.single().jsonPrimitive.content
            val cache=RemoteCacheStore(target,strictReads=true)
            cache.putConversations(listOf(RemoteConversation(cid,"Synthetic matching owner source")))
            cache.putHistory(cid,RemoteHistory(conversationId=cid,turns=listOf(RemoteTurn(tid,user=RemoteUserBranch(variants=listOf(RemoteVariant(uid,"Synthetic matching user"))),assistant=RemoteAssistantBranches(variantsByUserVariant=mapOf("0" to listOf(RemoteVariant(replyId,"Synthetic matching reply",modelId=model,finishReason="stop",generationSource="chat"))))))))
            val master=com.elementeracoast.app.core.model.RestHomeMasterCatalog.load{path->resource("rest-home/masters/"+path)}
            val c=master.catalog;val contract=com.elementeracoast.app.core.model.RestHomeContract
            val wolf=com.elementeracoast.app.core.model.RestHomeContract.Appearance(body.getValue("appearance_id").jsonPrimitive.content,"Synthetic wolf","wolf",c.version,c.bodies.getValue("wolf").palettes.first())
            val cat=com.elementeracoast.app.core.model.RestHomeContract.Appearance("r78-human","Synthetic cat","cat",c.version,c.bodies.getValue("cat").palettes.first())
            val household=contract.initial(c,wolf,cat).copy(revision=body.getValue("appearance_revision").jsonPrimitive.int)
            target.put(com.elementeracoast.app.feature.daily.resthome.RestHomeHouseholds.KEY,contract.encode(c,household))
            val journal=LocalRestJournal(target,master)
            journal.saveSettings(1,LocalRestJournal.Settings(rest_enabled=true))
            assertEquals(JsonNull,journal.settings(cid,model,"living")["model_behavior"])
            val frozen=journal.events(cid,cycle,model).getValue("items").jsonArray.single().jsonObject
            assertEquals(JsonPrimitive(true),frozen["action_frozen"])
            assertEquals(e["id"],frozen["id"]);assertEquals(e["body"],frozen["body"])
        }finally{dir.deleteRecursively()}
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
    @Test fun actualWebBrowserSavedDualAnimalZipRestoresWithoutReplay()=actualBrowserDualArchive(true)
    @Test fun actualWebBrowserSavedUnbrandedDualAnimalZipRestoresWithoutReplay()=actualBrowserDualArchive(false)
    private fun actualBrowserDualArchive(branded:Boolean){
        val provenance=Json.parseToJsonElement(resource(if(branded)"r57/web-dual-provenance.json" else "r57/web-unbranded-provenance.json")).jsonObject
        assertEquals(if(branded)"b6121e1d260061147c09bb77ad4865a729f9fa0c" else "d634e8da9f877866865468e3dad59e787e1c7cf9",provenance.getValue("commit").jsonPrimitive.content)
        assertEquals(if(branded)148128806292L else 148159247612L,provenance.getValue("job").jsonPrimitive.long)
        assertEquals(if(branded)11196 else 11197,provenance.getValue("bytes").jsonPrimitive.int)
        assertEquals(if(branded)"ff7dc2cab04d35712f42c71a0c5fe9e18d150d5e6ae4404cef16c75a3a017f1b" else "9d05bb507a287fea129adf1191ff0c46dd1c27f581e0e25c633918f47c4be267",provenance.getValue("sha256").jsonPrimitive.content)
        assertEquals(5,provenance.getValue("chunks").jsonPrimitive.int)
        val raw=GZIPInputStream(Base64.getDecoder().decode(resource(if(branded)"r57/web-dual.zip.gz.b64" else "r57/web-unbranded.zip.gz.b64").trim()).inputStream()).use{it.readBytes()}
        assertEquals(if(branded)11196 else 11197,raw.size)
        assertEquals(if(branded)"ff7dc2cab04d35712f42c71a0c5fe9e18d150d5e6ae4404cef16c75a3a017f1b" else "9d05bb507a287fea129adf1191ff0c46dd1c27f581e0e25c633918f47c4be267",MessageDigest.getInstance("SHA-256").digest(raw).joinToString(""){"%02x".format(it)})
        val dir=Files.createTempDirectory("web-dual-actual").toFile()
        try{
            val zip=File(dir,"original.zip");zip.writeBytes(raw)
            val stage=ArchiveV2Stage(dir,"stage")
            val m=ArchiveV2ZipReader.stage(zip,stage)
            assertEquals("backend",m.workspace);assertEquals(app,m.applicationId)
            val row=m.records.single{it.module=="appearance"&&it.id=="rest-home-owner"}
            assertEquals(if(branded)"f525dae7dc70899830ec1e393955de46619641f6a3b2fe8b221368463db0c506" else "6246e538ca4f45795eff6732a808c251d989fa09456df636850365d80d6a2901",row.recordObject)
            val descriptor=m.objects.single{it.objectSha256==row.recordObject}
            val envelope=Json.parseToJsonElement(stage.verify(descriptor,1800000L).readBytes().decodeToString(throwOnInvalidSequence=true)).jsonObject
            assertEquals(JsonPrimitive("appearance"),envelope["kind"])
            val master=com.elementeracoast.app.core.model.RestHomeMasterCatalog.load{path->resource("rest-home/masters/"+path)}
            val home=com.elementeracoast.app.core.model.RestHomeContract
            val catalog=master.catalog
            val expected=home.decode(catalog,envelope.getValue("data").jsonObject.getValue("household").toString())
            assertEquals(2,expected.appearances.size)
            assertTrue(expected.humanEnabled)
            assertNotEquals(expected.bindings.getValue("model"),expected.bindings.getValue("human"))
            val model=expected.appearances.single{it.id==expected.bindings.getValue("model")}
            val human=expected.appearances.single{it.id==expected.bindings.getValue("human")}
            assertEquals("penguin",model.bodyId);assertEquals("blue",model.palette);assertEquals("rockhopper",model.variant)
            assertEquals("scarf",model.neck);assertEquals("#b53645",model.neckColor);assertEquals(if(branded)"gpt" else "none",model.badge);if(branded)assertEquals(140.0,model.badgeSize,0.0);assertEquals("none",human.badge)
            assertEquals("cat",human.bodyId);assertEquals("human-default",human.id)
            val journal=requireNotNull(ArchiveV2Journal.read(m,stage))
            val event=journal.getValue("events").jsonArray.map{it.jsonObject}.single{it["kind"]==JsonPrimitive("anchor")}
            val cid=event.getValue("conversation_id").jsonPrimitive.content
            val cycle=event.getValue("cycle_id").jsonPrimitive.content
            val tid=event.getValue("source_turn_id").jsonPrimitive.content
            val uid=event.getValue("source_user_id").jsonPrimitive.content
            assertEquals("fixture-anchor",tid);assertEquals("fixture-anchor-user",uid)
            assertEquals("sleep-right",Json.parseToJsonElement(event.getValue("body").jsonPrimitive.content).jsonObject.getValue("anchor_id").jsonPrimitive.content)
            val selection=setOf("chat","appearance","rest_journal")
            val target=MemoryLocalPersistence()
            val preview=ArchiveV2Local.restore(m,stage,selection,app,target,false,restCatalog=catalog)
            assertEquals(1,preview.counts.getValue("appearance").ready)
            assertTrue(target.get("rest-home-owner").isEmpty());assertNull(LocalRestJournal(target).archive());noPartial(target)
            // A different existing household rejects the entire transaction,
            // including the otherwise valid conversation and journal.
            val conflict=MemoryLocalPersistence()
            conflict.put("rest-home-owner",home.encode(catalog,expected.copy(humanEnabled=false)))
            val before=conflict.get("rest-home-owner")
            assertTrue(runCatching{ArchiveV2Local.restore(m,stage,selection,app,conflict,true,restCatalog=catalog)}.isFailure)
            assertEquals(before,conflict.get("rest-home-owner"));assertNull(LocalRestJournal(conflict).archive());noPartial(conflict)
            ArchiveV2Local.restore(m,stage,selection,app,target,true,restCatalog=catalog)
            assertEquals(expected,home.decode(catalog,target.get("rest-home-owner")))
            compareJournal(journal,requireNotNull(LocalRestJournal(target).archive()))
            val history=requireNotNull(RemoteCacheStore(target,strictReads=true).history(cid))
            assertEquals("fixture anchor",history.turns.single{it.id==tid}.user.variants.single{it.id==uid&&!it.hidden}.content)
            val entry=journal.getValue("notes").jsonArray.map{it.jsonObject}.single{it["kind"]==JsonPrimitive("enter")}
            val note=LocalRestJournal(target).notes(buildJsonObject{put("note_id",entry.getValue("id"))}).getValue("items").jsonArray.single().jsonObject
            assertEquals(entry["body"],note["body"]);assertEquals(entry["user_variant_id"],note.getValue("source_target").jsonObject["message_id"])
            assertEquals("fixture entry",history.turns.single{it.id==entry.getValue("turn_id").jsonPrimitive.content}.user.variants.single{it.id==entry.getValue("user_variant_id").jsonPrimitive.content}.content)
            val restored=LocalRestJournal(target,master)
            assertEquals(JsonNull,restored.settings()["model_anchor"])
            val frozen=restored.events(cid,cycle,event.getValue("model").jsonPrimitive.content).getValue("items").jsonArray.map{it.jsonObject}.single{it["id"]==event["id"]}
            assertEquals(JsonPrimitive(true),frozen["action_frozen"]);assertEquals(event["body"],frozen["body"])
            val replay=ArchiveV2Local.restore(m,stage,selection,app,target,true,restCatalog=catalog)
            assertEquals(0,replay.counts.getValue("appearance").ready)
            assertEquals(0,replay.counts.getValue("rest_journal").ready)
            restored.saveSettings(restored.settings().getValue("revision").jsonPrimitive.int,LocalRestJournal.Settings(rest_enabled=true))
            assertEquals(JsonNull,restored.settings()["model_anchor"])
            assertEquals(JsonPrimitive(true),restored.events(cid,cycle,event.getValue("model").jsonPrimitive.content).getValue("items").jsonArray.map{it.jsonObject}.single{it["id"]==event["id"]}["action_frozen"])
            assertEquals(expected,home.decode(catalog,target.get("rest-home-owner")))
        }finally{dir.deleteRecursively()}
    }
}
