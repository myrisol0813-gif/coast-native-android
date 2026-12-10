package com.elementeracoast.app.core.local

import com.elementeracoast.app.core.model.ConversationContextSettings
import com.elementeracoast.app.core.remote.*
import kotlinx.serialization.json.*
import kotlinx.coroutines.flow.collect
import org.junit.Assert.*
import org.junit.Test

class LocalRestJournalTest{
    private val store=MemoryLocalPersistence()
    private val cache=RemoteCacheStore(store,strictReads=true)
    private val journal=LocalRestJournal(store)
    private val model="local:fixture/model"
    private val fixtureTime="2026-12-08T12:00:00.000Z"
    private val histories=mutableMapOf<String,RemoteHistory>()
    init{
        cache.putConversations(listOf(RemoteConversation("a","Fixture A",createdAt=fixtureTime,updatedAt=fixtureTime),RemoteConversation("b","Fixture B",roomType="radio",createdAt=fixtureTime,updatedAt=fixtureTime),RemoteConversation("l","Fixture Lighthouse",roomType="lighthouse",createdAt=fixtureTime,updatedAt=fixtureTime)))
        // All listed windows own a real (possibly empty) history before export.
        for(cid in listOf("a","b","l")){
            val h=RemoteHistory(conversationId=cid,updatedAt=fixtureTime,contextSettings=ConversationContextSettings(localModelToolsEnabled=true,localModelWriteEnabled=true))
            histories[cid]=h;cache.putHistory(cid,h)
        }
    }
    private fun begin(cid:String,tid:String,intent:RemoteRestHomeIntent?=null):LocalToolSession{
        val h=histories[cid]?:RemoteHistory(conversationId=cid,updatedAt=fixtureTime,contextSettings=ConversationContextSettings(localModelToolsEnabled=true,localModelWriteEnabled=true))
        val t=RemoteTurn(tid,user=RemoteUserBranch(variants=listOf(RemoteVariant("u-"+tid,"fixture "+tid,createdAt=fixtureTime,restHomeIntent=intent))))
        histories[cid]=h.copy(turns=h.turns+t).also{cache.putHistory(cid,it)}
        return requireNotNull(LocalToolSession.open(store,cid,tid,RemoteCrossWindowRequest("off"),RemoteDeskSlip(contextBudget=RemoteDeskContextBudget(comfortCeiling=16000)),model))
    }
    private fun finish(cid:String,tid:String){
        val h=requireNotNull(histories[cid])
        val done=h.copy(turns=h.turns.map{t->if(t.id==tid)t.copy(assistant=RemoteAssistantBranches(variantsByUserVariant=mapOf("0" to listOf(RemoteVariant("a-"+tid,"reply",createdAt=fixtureTime,modelId=model,finishReason="stop",generationSource="chat")))))else t})
        histories[cid]=done;cache.putHistory(cid,done);store.readConsistent{LocalRestJournal(it).observe(cid,done)}
    }
    private fun notes()=journal.notes(buildJsonObject{}).getValue("items").jsonArray
    private fun active()=journal.settings()["active_cycle"] as? JsonObject
    private fun write(s:LocalToolSession,id:String,input:String)=s.execute(id,"rest_home_write_note",input)
    private fun settings()=LocalRestJournal.json.decodeFromJsonElement(LocalRestJournal.Settings.serializer(),journal.settings().getValue("settings"))
    private fun revision()=journal.settings().getValue("revision").jsonPrimitive.int
    @Test fun outsideEventNoCycleAndNoRestorationLease(){
        val event=buildJsonObject{put("id","outside-one");put("conversation_id","a");put("cycle_id",JsonNull);put("model",model);put("kind","gift");put("value","amber");put("body","fixture gift");put("room","outside")}
        assertEquals(JsonNull,journal.addEvent(event).getValue("event").jsonObject["cycle_id"])
        assertTrue(runCatching{journal.addEvent(JsonObject(event+("conversation_id" to JsonPrimitive("l"))))}.isFailure)
        begin("a","outside")
        val source=requireNotNull(journal.prepare("a","outside",model,true,true))
        assertFalse(source.rest);assertFalse(source.ordinary);assertFalse(source.read);assertTrue(source.outside)
        assertEquals(null,journal.prepareEvents(requireNotNull(journal.prepare("a","outside",model,true,true)).copy(model="different")))
        val snapshot=requireNotNull(journal.prepareEvents(source));assertEquals(listOf("outside-one"),snapshot.ids)
        val archive=requireNotNull(journal.archive());val dest=MemoryLocalPersistence()
        LocalRestJournal(dest).restoreArchive(archive,true)
        val restored=LocalRestJournal(dest)
        assertEquals(JsonNull,restored.archive()!!.getValue("events").jsonArray.single().jsonObject["delivered_at"])
        assertFalse(dest.get(LocalRestJournal.KEY).contains("\"outsideEligibleIds\":[\"outside-one\"]"))
        finish("a","outside");assertEquals(1,journal.confirmEvents(snapshot));assertEquals(0,journal.confirmEvents(snapshot))
        assertEquals("outside",journal.events("a",null,model).getValue("items").jsonArray.single().jsonObject.getValue("delivered_turn_id").jsonPrimitive.content)
    }
    @Test fun actualToolAtomicCycleDualUseAndReopen(){
        journal.saveSettings(0,LocalRestJournal.Settings(rest_enabled=true,excerpt_enabled=true,excerpt_min=1))
        val a=begin("a","one")
        assertFalse(write(a,"early","""{"kind":"ordinary","body":"too early"}""").ok)
        finish("a","one")
        val b=begin("a","two")
        val concurrent=begin("b","stale")
        val result=write(b,"entry","""{"kind":"enter","body":"entry","reason":"rest","emotion":"calm","energy":"low","ordinary":true}""")
        assertTrue(result.output,result.ok);assertEquals(1,notes().size)
        val id=active()!!.getValue("id").jsonPrimitive.content
        assertFalse(write(concurrent,"collision","""{"kind":"enter","body":"race","reason":"x","emotion":"x","energy":"x"}""").ok)
        finish("a","two")
        val c=begin("b","exit")
        val noteId=notes().single().jsonObject.getValue("id").jsonPrimitive.content
        val grant=requireNotNull(journal.prepare("b","exit",model,true,true))
        assertEquals(listOf(noteId),journal.validateEvidence(listOf(noteId),grant))
        assertTrue(runCatching{journal.validateEvidence(listOf("missing-evidence"),grant)}.isFailure)
        assertTrue(runCatching{journal.validateEvidence(listOf(noteId),null)}.isFailure)
        val portrait=LocalPortraitStore(store)
        val resultEvidence=portrait.submitSelf("fixture portrait","rewrite","fixture","b","exit",model,1,"candidate",LocalPortraitStore.grant(null),evidenceNoteIds=journal.validateEvidence(listOf(noteId),grant))
        assertEquals("pending",resultEvidence.status)
        portrait.confirm("self_portrait",resultEvidence.id,RemoteGlobalExcerptConfirmRequest("confirm",null,"user"))
        assertEquals(listOf(noteId),portrait.response("self_portrait").getValue("revisions").jsonArray.single().jsonObject.getValue("evidence_note_ids").jsonArray.map{it.jsonPrimitive.content})
        assertEquals(noteId,journal.notes(buildJsonObject{put("note_id",noteId)}).getValue("items").jsonArray.single().jsonObject.getValue("id").jsonPrimitive.content)
        assertFalse(write(c,"missing","""{"kind":"leave","body":"missing fields"}""").ok)
        assertEquals(id,active()!!.getValue("id").jsonPrimitive.content)
        val leave=write(c,"leave","""{"kind":"leave","body":"exit","reason":"ready","emotion":"calm","energy":"rested"}""")
        assertTrue(leave.output,leave.ok);assertNull(active());assertEquals(2,notes().size)
        val fresh=LocalRestJournal(store)
        val cycle=fresh.cycles().getValue("items").jsonArray.single().jsonObject
        assertEquals(id,cycle.getValue("id").jsonPrimitive.content)
        assertEquals(1,fresh.notes(buildJsonObject{put("kind","ordinary")}).getValue("items").jsonArray.size)
        assertEquals("u-two",notes().last().jsonObject.getValue("source_target").jsonObject.getValue("message_id").jsonPrimitive.content)
    }
    @Test fun permissionRevocationIndependentCountersAndNonOwnerSurfaces(){
        journal.saveSettings(0,LocalRestJournal.Settings(rest_enabled=true,excerpt_enabled=true,excerpt_min=1))
        val a=begin("a","one")
        journal.saveSettings(revision(),settings().copy(rest_enabled=false,rest_history=false))
        assertFalse(write(a,"stale","""{"kind":"enter","body":"stale","reason":"x","emotion":"x","energy":"x"}""").ok)
        finish("a","one")
        val b=begin("a","two")
        val saved=write(b,"ordinary","""{"kind":"ordinary","body":"ordinary after rest disabled"}""");assertTrue(saved.output,saved.ok)
        assertFalse(write(b,"enter","""{"kind":"enter","body":"no","reason":"x","emotion":"x","energy":"x"}""").ok)
        assertTrue(begin("l","letter").tools.toString().contains("rest_home_").not())
        val h=requireNotNull(histories["a"])
        val changed=h.copy(contextSettings=h.contextSettings.copy(localModelWriteEnabled=false))
        cache.putHistory("a",changed)
        assertFalse(write(b,"revoked","""{"kind":"ordinary","body":"no"}""").ok)
        assertEquals(1,notes().size)
    }
    @Test fun actualOwnerVisitAndRecallUseCanonicalSourceAndDoNotBypassOnOldTurn(){
        journal.saveSettings(0,LocalRestJournal.Settings(rest_enabled=true,leave_min=100))
        val a=begin("a","entry")
        val enter=write(a,"enter","""{"kind":"enter","body":"entry","reason":"rest","emotion":"calm","energy":"low"}""")
        assertTrue(enter.output,enter.ok)
        val id=active()!!.getValue("id").jsonPrimitive.content
        finish("a","entry")
        val visit=begin("b","visit",RemoteRestHomeIntent(id,"visit"))
        assertTrue(visit.withWorkbench(listOf(RemoteChatMessage("user","fixture visit"))).first().content.contains("相处"))
        assertFalse(write(visit,"not-recall","""{"kind":"leave","body":"no","reason":"x","emotion":"x","energy":"x"}""").ok)
        finish("b","visit")
        val recall=begin("a","recall",RemoteRestHomeIntent(id,"recall"))
        val guidance=recall.withWorkbench(listOf(RemoteChatMessage("user","fixture recall"))).first().content
        assertTrue(guidance.contains("主动召回"));assertTrue(guidance.contains("fixture visit"))
        val leave=write(recall,"leave","""{"kind":"leave","body":"exit","reason":"ready","emotion":"calm","energy":"low"}""")
        assertTrue(leave.output,leave.ok);assertNull(active())
        finish("a","recall")
        val rows=journal.notes(buildJsonObject{put("cycle_id",id)}).getValue("cycle_logs").jsonArray
        assertEquals(2,rows.size)
        assertEquals("a-visit",rows.first().jsonObject.getValue("messages").jsonArray.last().jsonObject.getValue("message_id").jsonPrimitive.content)
        val audit=LocalToolAudit(store).read()
        assertTrue(audit.any{it["tool_key"]?.jsonPrimitive?.content=="rest_home.write_note"&&it["status"]?.jsonPrimitive?.content=="success"})
        assertFalse(write(recall,"late","""{"kind":"leave","body":"duplicate","reason":"x","emotion":"x","energy":"x"}""").ok)
    }
    @Test fun furnitureArchivePreservesInstancesAndRejectsDifferentTarget(){
        val loaded=com.elementeracoast.app.core.model.RestHomeMasterCatalog.load{path->requireNotNull(javaClass.getResourceAsStream("/rest-home/masters/"+path)).bufferedReader().use{it.readText()}}
        val catalog=loaded.catalog;val contract=com.elementeracoast.app.core.model.RestFurniture
        val item=com.elementeracoast.app.core.model.RestHomeContract.Instance("fixture-extra","extra-rocker",catalog.version,100.0,120.0,.5,true,true,mapOf("primary" to "#446688"),"library")
        val doc=contract.validate(catalog,com.elementeracoast.app.core.model.RestFurniture.Layout("living",1,loaded.layouts.getValue("living")+item))
        val key=contract.key("living")
        store.put(key,contract.encode(catalog,doc))
        assertFalse(Json.parseToJsonElement(contract.encode(catalog,doc)).jsonObject.containsKey("name"))
        val named=contract.validate(catalog,com.elementeracoast.app.core.model.RestFurniture.Layout("study",1,loaded.layouts.getValue("study"),"  Synthetic <study>  "))
        assertEquals("Synthetic <study>",named.name)
        assertEquals("客厅",contract.displayName("living",doc))
        assertNull(contract.normalizeName("living","客厅"))
        assertTrue(runCatching{contract.normalizeName("living","bad\u0001name")}.isFailure)
        assertTrue(runCatching{contract.normalizeName("living","x".repeat(41))}.isFailure)
        val namedKey=contract.key("study")
        store.put(namedKey,contract.encode(catalog,named))
        val dir=java.nio.file.Files.createTempDirectory("furniture-zip").toFile()
        try{
            val file=java.io.File(dir,"archive.zip");val app="com.elementeracoast.app"
            val manifest=ArchiveV2Local.export(store,app,file,restCatalog=catalog)
            assertTrue(manifest.records.any{it.module==contract.MODULE&&it.id=="living"})
            val stage=ArchiveV2Stage(dir,"furniture-stage")
            assertEquals(manifest,ArchiveV2ZipReader.stage(file,stage))
            val target=MemoryLocalPersistence();val selection=setOf(contract.MODULE)
            assertEquals(2,ArchiveV2Local.restore(manifest,stage,selection,app,target,false,restCatalog=catalog).counts.getValue(contract.MODULE).ready)
            assertTrue(target.get(key).isEmpty())
            ArchiveV2Local.restore(manifest,stage,selection,app,target,true,restCatalog=catalog)
            assertEquals(doc,contract.decode(catalog,target.get(key)))
            assertEquals(named,contract.decode(catalog,target.get(namedKey)))
            assertEquals(2,ArchiveV2Local.restore(manifest,stage,selection,app,target,true,restCatalog=catalog).counts.getValue(contract.MODULE).existing)
            val output=java.io.ByteArrayOutputStream()
            com.elementeracoast.app.feature.wolf.OfflineV2HtmlArchive.write(file,output)
            val rendered=mutableMapOf<String,String>()
            java.util.zip.ZipInputStream(output.toByteArray().inputStream()).use{zip->
                while(true){val entry=zip.nextEntry?:break;if(entry.name.endsWith(".html"))rendered[entry.name]=zip.readBytes().decodeToString();zip.closeEntry()}
            }
            assertTrue(rendered.values.any{it.contains("Synthetic &lt;study&gt;")})
            assertTrue(rendered.values.any{it.contains("客厅")})
            System.getenv("COAST_R68_ROOM_ZIP_OUT")?.let{file.copyTo(java.io.File(it),overwrite=false)}
            val different=doc.copy(revision=2,instances=doc.instances.dropLast(1))
            target.put(key,contract.encode(catalog,different))
            assertTrue(runCatching{ArchiveV2Local.restore(manifest,stage,selection,app,target,true,restCatalog=catalog)}.isFailure)
            assertEquals(different,contract.decode(catalog,target.get(key)))
            assertEquals(named,contract.decode(catalog,target.get(namedKey)))
            assertTrue(runCatching{contract.validate(catalog,doc.copy(instances=doc.instances+item))}.isFailure)
            assertEquals("#446688",contract.color("#91aa9a",catalog.furniture.getValue("extra-rocker"),item.colors))
        }finally{dir.deleteRecursively()}
    }
    @Test fun heldFlowerUsesExistingRecipientLedger(){
        journal.saveSettings(0,LocalRestJournal.Settings(rest_enabled=true))
        val entry=begin("a","entry")
        assertTrue(write(entry,"entry","""{"kind":"enter","body":"entry","reason":"rest","emotion":"calm","energy":"low"}""").ok)
        val cycle=active()!!.getValue("id").jsonPrimitive.content
        finish("a","entry")
        val event=buildJsonObject{put("id","flower-one");put("conversation_id","a");put("cycle_id",cycle);put("model",model);put("kind","gift");put("value","flower");put("body","");put("room","living")}
        assertTrue(runCatching{journal.addEvent(JsonObject(event+("cycle_id" to JsonPrimitive("stale"))))}.isFailure)
        assertTrue(journal.events("a",cycle,model).getValue("items").jsonArray.isEmpty())
        val first=journal.addEvent(event);val duplicate=journal.addEvent(event)
        assertTrue(first.getValue("created").jsonPrimitive.boolean);assertFalse(duplicate.getValue("created").jsonPrimitive.boolean)
        assertEquals(first.getValue("event"),duplicate.getValue("event"))
        assertTrue(runCatching{journal.addEvent(JsonObject(event+("model" to JsonPrimitive("other"))))}.isFailure)
        fun recorded()=journal.events("a",cycle,model).getValue("items").jsonArray.single().jsonObject
        assertEquals(JsonNull,recorded()["delivered_at"])
        val unrelated=begin("b","unrelated")
        assertFalse(unrelated.withWorkbench(listOf(RemoteChatMessage("user","fixture unrelated"))).first().content.contains("flower-one"))
        val session=begin("a","visit",RemoteRestHomeIntent(cycle,"visit"))
        session.confirmInteractionDelivery()
        assertEquals(JsonNull,recorded()["delivered_at"])
        val prompt=session.withWorkbench(listOf(RemoteChatMessage("user","fixture visit"))).first().content
        assertTrue(prompt.contains("flower-one")&&prompt.contains("花"))
        assertEquals(JsonNull,recorded()["delivered_at"])
        session.confirmInteractionDelivery()
        val settled=recorded()
        assertEquals("visit",settled.getValue("delivered_turn_id").jsonPrimitive.content)
        session.confirmInteractionDelivery()
        assertEquals(settled,recorded())
        assertFalse(journal.addEvent(event).getValue("created").jsonPrimitive.boolean)
    }
    @Test fun ownerEventsUseSameCycleAndOnlyConfirmedDelivery(){
        journal.saveSettings(0,LocalRestJournal.Settings(rest_enabled=true))
        val entry=begin("a","entry")
        val started=write(entry,"entry","""{"kind":"enter","body":"entry","reason":"rest","emotion":"calm","energy":"low"}""")
        assertTrue(started.output,started.ok)
        val cycle=active()!!.getValue("id").jsonPrimitive.content
        finish("a","entry")
        fun event(id:String,kind:String,value:String,body:String="")=buildJsonObject{
            put("id",id);put("conversation_id","a");put("cycle_id",cycle);put("model",model);put("kind",kind);put("value",value);put("body",body);put("room","living")
        }
        val pat=event("pat-1","touch","pat")
        val firstPat=journal.addEvent(pat);val retryPat=journal.addEvent(pat)
        assertTrue(firstPat.getValue("created").jsonPrimitive.boolean)
        assertFalse(retryPat.getValue("created").jsonPrimitive.boolean)
        assertEquals(firstPat.getValue("event"),retryPat.getValue("event"))
        assertTrue(runCatching{journal.addEvent(event("pat-1","touch","rub"))}.isFailure)
        journal.addEvent(event("pat-2","touch","pat"))
        journal.addEvent(event("gift","gift","wafer","fixture filling"))
        journal.addEvent(event("human-emoji","emoji","👩🏽‍💻❤️"))
        for(value in listOf("no emoji","🥺🥺🥺🥺","🇨","🥺\n"))assertFalse(LocalRestJournal.validEmoji(value))
        fun events()=journal.events("a",cycle,model).getValue("items").jsonArray.map{it.jsonObject}
        assertEquals(4,events().size)
        assertTrue(events().all{it["delivered_at"]==JsonNull})
        val unrelated=begin("b","unrelated")
        assertFalse(unrelated.withWorkbench(listOf(RemoteChatMessage("user","fixture unrelated"))).first().content.contains("fixture filling"))
        val session=begin("a","actual-visit",RemoteRestHomeIntent(cycle,"visit"))
        session.confirmInteractionDelivery() // no budgeted prompt, never settles
        assertTrue(events().all{it["delivered_at"]==JsonNull})
        val prompt=session.withWorkbench(listOf(RemoteChatMessage("user","fixture actual-visit"))).first().content
        assertTrue(prompt,prompt.contains("fixture filling")&&prompt.contains("\"count\":2"))
        assertTrue(events().all{it["delivered_at"]==JsonNull})
        val reaction=session.execute("model-emoji","rest_home_emoji","""{"emoji":"❤️","room":"living"}""")
        assertTrue(reaction.output,reaction.ok)
        assertEquals("model",events().first().getValue("actor").jsonPrimitive.content)
        session.confirmInteractionDelivery()
        session.confirmInteractionDelivery()
        assertEquals(5,events().size)
        assertTrue(events().filter{it["actor"]?.jsonPrimitive?.content=="human"}.all{it["delivered_turn_id"]?.jsonPrimitive?.content=="actual-visit"})
        assertTrue(LocalToolAudit(store).read().any{it["tool_key"]?.jsonPrimitive?.content=="rest_home.emoji"})
        // Same real tool-created data through the actual ZIP writer, staged reader,
        // local restore preview and confirmed canonical store.
        val dir=java.nio.file.Files.createTempDirectory("rest-journal-zip").toFile()
        try{
            val file=java.io.File(dir,"archive.zip")
            val app="com.elementeracoast.app"
            val portable=requireNotNull(journal.archive())
            assertFalse(portable.containsKey("grants"))
            val m=ArchiveV2Local.export(store,app,file)
            assertTrue(m.records.any{it.module=="rest_journal"&&it.id=="rest-home-owner"})
            val stage=ArchiveV2Stage(dir,"rest-stage")
            assertEquals(m,ArchiveV2ZipReader.stage(file,stage))
            val target=MemoryLocalPersistence()
            val selection=setOf("rest_journal")
            val preview=ArchiveV2Local.restore(m,stage,selection,app,target,false)
            assertTrue(preview.counts.getValue("rest_journal").ready>0)
            assertNull(LocalRestJournal(target).archive())
            ArchiveV2Local.restore(m,stage,selection,app,target,true)
            val restored=requireNotNull(LocalRestJournal(target).archive())
            for(k in listOf("notes","cycles","events","turns","active_cycle_id"))assertEquals(k,portable[k],restored[k])
            assertFalse(restored.getValue("settings").jsonObject.getValue("rest_enabled").jsonPrimitive.boolean)
            assertEquals(0,ArchiveV2Local.restore(m,stage,selection,app,target,true).counts.getValue("rest_journal").ready)
            val changed=JsonObject(portable+("notes" to JsonArray(portable.getValue("notes").jsonArray.mapIndexed{i,v->if(i==0)JsonObject(v.jsonObject+("body" to JsonPrimitive("different")))else v})))
            assertTrue(runCatching{LocalRestJournal(target).restoreArchive(changed,true)}.isFailure)
            assertEquals(restored,LocalRestJournal(target).archive())
        }finally{dir.deleteRecursively()}

    }
    @Test fun largeJournalZipGroupRestoresWholeAndRejectsMissingShard():Unit=kotlinx.coroutines.runBlocking{
        journal.saveSettings(0,LocalRestJournal.Settings(excerpt_enabled=true,excerpt_min=1))
        begin("a","large-prior");finish("a","large-prior")
        val grant=begin("a","large-seed")
        assertTrue(write(grant,"large-seed","""{"kind":"ordinary","body":"seed"}""").ok)
        finish("a","large-seed")
        val portable=requireNotNull(journal.archive());val seed=portable.getValue("notes").jsonArray.first().jsonObject
        // Synthetic historical seed rows, plus the real tool-created original.
        val originalNotes=portable.getValue("notes").jsonArray
        val offset=originalNotes.last().jsonObject.getValue("seq").jsonPrimitive.long
        val notes=JsonArray(originalNotes+(0 until 260).map{i->JsonObject(seed+mapOf("seq" to JsonPrimitive(offset+i+1),"id" to JsonPrimitive("large-note-"+i),"turn_id" to JsonPrimitive("large-turn-"+i),"call_id" to JsonPrimitive("large-call-"+i),"body" to JsonPrimitive("x".repeat(7900)),"cutoff" to JsonPrimitive(0)))})
        val large=JsonObject(portable+("notes" to notes))
        assertTrue(large.toString().encodeToByteArray().size>1800000)
        val source=MemoryLocalPersistence()
        val sourceCache=RemoteCacheStore(source,strictReads=true)
        sourceCache.putConversations(cache.conversations().filter{it.id=="a"})
        sourceCache.putHistory("a",requireNotNull(cache.history("a")))
        val sourceJournal=LocalRestJournal(source)
        sourceJournal.restoreArchive(large,true)
        sourceJournal.saveSettings(1,LocalRestJournal.Settings(rest_enabled=true,excerpt_enabled=true,rest_history=true,excerpt_history=true,excerpt_min=1))
        val evidence=seed.getValue("id").jsonPrimitive.content
        val permission=requireNotNull(sourceJournal.prepare("a","large-seed",model,true,true))
        val sourcePortrait=LocalPortraitStore(source)
        val candidate=sourcePortrait.submitSelf("synthetic native journal evidence","rewrite","fixture","a","large-seed",model,1,"candidate",LocalPortraitStore.grant(null),evidenceNoteIds=sourceJournal.validateEvidence(listOf(evidence),permission))
        assertEquals("pending",candidate.status)
        sourcePortrait.confirm("self_portrait",candidate.id,RemoteGlobalExcerptConfirmRequest("confirm",null,"user"))
        sourceJournal.addEvent(buildJsonObject{put("id","native-cross-pending");put("conversation_id","a");put("cycle_id",JsonNull);put("model",model);put("kind","gift");put("value","wafer");put("body","synthetic native pending");put("room","outside")})
        // Save actual portable animal shapes through the wardrobe repository,
        // independent of model identity, journal grants and source history.
        val loaded=com.elementeracoast.app.core.model.RestHomeMasterCatalog.load{path->requireNotNull(javaClass.getResourceAsStream("/rest-home/masters/"+path)).bufferedReader().use{it.readText()}}
        val catalog=loaded.catalog
        val home=com.elementeracoast.app.core.model.RestHomeContract
        val modelShape=com.elementeracoast.app.core.model.RestHomeContract.Appearance("r51-model-shape","Synthetic penguin","penguin",catalog.version,"blue","rockhopper",neck="scarf")
        val humanShape=com.elementeracoast.app.core.model.RestHomeContract.Appearance("r51-human-shape","Synthetic cat","cat",catalog.version,catalog.bodies.getValue("cat").palettes.first())
        val sourceWardrobe=com.elementeracoast.app.feature.daily.resthome.RestHomeHouseholds(catalog,source,null)
        val savedShape=sourceWardrobe.saveLocal(0,home.initial(catalog,modelShape,humanShape).copy(humanEnabled=true))
        assertEquals(savedShape,sourceWardrobe.read())
        val dir=java.nio.file.Files.createTempDirectory("journal-shards").toFile()
        try{
            val file=java.io.File(dir,"archive.zip");val app="com.elementeracoast.app"
            val m=ArchiveV2Local.export(source,app,file,restCatalog=catalog);val root=m.records.single{it.id==ArchiveV2Journal.ID&&it.module=="rest_journal"}
            assertTrue(root.dependencies.size>1);assertTrue(m.objects.all{it.size<=1800000})
            val stage=ArchiveV2Stage(dir,"large-stage");assertEquals(m,ArchiveV2ZipReader.stage(file,stage))
            val selection=setOf("rest_journal");val dest=MemoryLocalPersistence()
            val selected=ArchiveV2Manifests.forRestore(m,"rest_journal",root.id)
            assertEquals(root.dependencies.size+1,selected.records.size)
            assertTrue(runCatching{ArchiveV2Manifests.forRestore(m,"rest_journal",root.dependencies.first().substringAfter('/'))}.isFailure)
            val broken=m.copy(records=m.records.map{if(it==root)it.copy(dependencies=it.dependencies.drop(1))else it})
            assertTrue(runCatching{ArchiveV2Local.restore(broken,stage,selection,app,dest,true)}.isFailure)
            assertNull(LocalRestJournal(dest).archive())
            ArchiveV2Local.restore(m,stage,selection,app,dest,false);assertNull(LocalRestJournal(dest).archive())
            ArchiveV2Local.restore(m,stage,selection,app,dest,true)
            assertEquals(notes,LocalRestJournal(dest).archive()!!.getValue("notes"))
            assertEquals(0,ArchiveV2Local.restore(m,stage,selection,app,dest,true).counts.getValue("rest_journal").ready)
            val full=MemoryLocalPersistence()
            val all=setOf("chat","rest_journal","self_portrait","appearance")
            ArchiveV2Local.restore(m,stage,all,app,full,false,restCatalog=catalog)
            val restoredWardrobe=com.elementeracoast.app.feature.daily.resthome.RestHomeHouseholds(catalog,full,null)
            assertNull(restoredWardrobe.read());assertNull(LocalRestJournal(full).archive())
            ArchiveV2Local.restore(m,stage,all,app,full,true,restCatalog=catalog)
            assertEquals(savedShape,restoredWardrobe.read())
            val changed=restoredWardrobe.saveLocal(savedShape.revision,savedShape.copy(humanEnabled=false))
            assertTrue(runCatching{ArchiveV2Local.restore(m,stage,setOf("appearance"),app,full,true,restCatalog=catalog)}.isFailure)
            assertEquals(changed,restoredWardrobe.read())
            val frozen=LocalRestJournal(full).events("a",null,model).getValue("items").jsonArray.single().jsonObject
            assertEquals(JsonPrimitive(true),frozen["delivery_frozen"])
            assertEquals(JsonNull,frozen["delivered_at"])
            val revision=LocalPortraitStore(full).read("self_portrait")!!.revisions.single()
            assertEquals(listOf(evidence),Json.parseToJsonElement(revision.getValue("evidence_note_ids_json").jsonPrimitive.content).jsonArray.map{it.jsonPrimitive.content})
            val exact=LocalRestJournal(full).notes(buildJsonObject{put("note_id",evidence)}).getValue("items").jsonArray.single().jsonObject
            assertEquals("seed",exact.getValue("body").jsonPrimitive.content)
            assertEquals("u-large-seed",exact.getValue("source_target").jsonObject.getValue("message_id").jsonPrimitive.content)
            System.getenv("COAST_R48_NATIVE_ZIP_OUT")?.let{file.copyTo(java.io.File(it),overwrite=false)}
        }finally{dir.deleteRecursively()}
    }
    @Test fun furnitureSourceExactIdUsesRealLocalTransportAndReturnsToOriginalRoom()=kotlinx.coroutines.runBlocking{
        val loaded=com.elementeracoast.app.core.model.RestHomeMasterCatalog.load{path->requireNotNull(javaClass.getResourceAsStream("/rest-home/masters/"+path)).bufferedReader().use{it.readText()}}
        val records=LocalSideRecords(store)
        fun makeBook(title:String)=records.importBook(buildJsonObject{put("title",title);put("format","txt");putJsonArray("chapters"){add(buildJsonObject{put("title","One");put("body","fixture content")})}}).getValue("id").jsonPrimitive.content
        val book=makeBook("First book");val otherBook=makeBook("Second book")
        begin("a","source-a");finish("a","source-a");begin("b","source-b");finish("b","source-b")
        fun save(cid:String,tid:String)=records.saveTreasure(buildJsonObject{put("kind","text");put("conversation_id",cid);put("source_id","u-"+tid);put("notes","fixture saved")}).getValue("id").jsonPrimitive.content
        val treasure=save("a","source-a");val otherTreasure=save("b","source-b")
        val transport=LocalCoastTransport(store)
        val http=okhttp3.OkHttpClient.Builder().dns(object:okhttp3.Dns{override fun lookup(hostname:String):List<java.net.InetAddress> = throw AssertionError("unexpected network")}).addInterceptor(transport).build()
        val side=com.elementeracoast.app.feature.daily.SideRoomsRepository(com.elementeracoast.app.core.network.CoastApiConfig("https://"+LocalCoastTransport.HOST,transport),http)
        side.confirmFurnitureSource("library",book);side.confirmFurnitureSource("vault",treasure)
        assertEquals(book,side.book(book).getValue("book").jsonObject.getValue("id").jsonPrimitive.content)
        assertEquals(listOf(treasure),side.vaultTreasures(treasureId=treasure).getValue("items").jsonArray.map{it.jsonObject.getValue("id").jsonPrimitive.content})
        assertNotEquals(otherBook,book);assertNotEquals(otherTreasure,treasure)
        val catalog=loaded.catalog;val contract=com.elementeracoast.app.core.model.RestFurniture
        val first=loaded.layouts.getValue("study").first()
        val layout=com.elementeracoast.app.core.model.RestFurniture.Layout("study",1,listOf(first.copy(id="book-spot",association="library",targetId=book),first.copy(id="treasure-spot",association="vault",targetId=treasure)))
        // Preserve all default layers, adding two distinct instances of the existing asset.
        val doc=layout.copy(instances=loaded.layouts.getValue("study")+layout.instances)
        val repo=com.elementeracoast.app.feature.daily.resthome.RestFurnitureRepository(catalog,store,null)
        assertTrue(runCatching{repo.save(0,doc.copy(instances=doc.instances.map{if(it.id=="book-spot")it.copy(targetId="missing-book")else it}))}.isFailure)
        val saved=repo.save(0,doc);assertEquals(saved,repo.read("study").layout)
        records.deleteBook(book);records.changeTreasure(treasure,null)
        assertTrue(runCatching{side.confirmFurnitureSource("library",book)}.isFailure)
        assertTrue(runCatching{side.confirmFurnitureSource("vault",treasure)}.isFailure)
        assertEquals(saved.copy(revision=2),repo.save(1,saved))
        assertEquals(otherBook,side.book(otherBook).getValue("book").jsonObject.getValue("id").jsonPrimitive.content)
        assertEquals(listOf(otherTreasure),side.vaultTreasures(treasureId=otherTreasure).getValue("items").jsonArray.map{it.jsonObject.getValue("id").jsonPrimitive.content})
        val route=com.elementeracoast.app.feature.daily.FurnitureSourceRoute.open("excerpt",null,"study",true)!!
        assertEquals(com.elementeracoast.app.feature.daily.DailyPage.Excerpt,route.page)
        assertEquals(com.elementeracoast.app.feature.daily.DailyPage.Pet to "study",route.back())
        assertNull(com.elementeracoast.app.feature.daily.FurnitureSourceRoute.open("excerpt",null,"study",false))
        assertEquals(otherTreasure,com.elementeracoast.app.feature.daily.FurnitureSourceRoute.open("vault",otherTreasure,"bedroom",true)!!.targetId)
    }
    @Test fun modelBehaviorUsesCompletedBranchAndFrozenZip(){
        val master=com.elementeracoast.app.core.model.RestHomeMasterCatalog.load{path->requireNotNull(javaClass.getResourceAsStream("/rest-home/masters/"+path)).bufferedReader().use{it.readText()}}
        val contract=com.elementeracoast.app.core.model.RestHomeContract
        val catalog=master.catalog
        val shape=com.elementeracoast.app.core.model.RestHomeContract.Appearance("model-shape","Synthetic wolf","wolf",catalog.version,catalog.bodies.getValue("wolf").palettes.first())
        val human=com.elementeracoast.app.core.model.RestHomeContract.Appearance("human-shape","Synthetic cat","cat",catalog.version,catalog.bodies.getValue("cat").palettes.first())
        val household=contract.initial(catalog,shape,human).copy(humanEnabled=true)
        val key=com.elementeracoast.app.feature.daily.resthome.RestHomeHouseholds.KEY
        store.put(key,contract.encode(catalog,household))
        val j=LocalRestJournal(store,master)
        j.saveSettings(0,LocalRestJournal.Settings(rest_enabled=true))
        assertTrue(write(begin("a","behavior-enter"),"entry","""{"kind":"enter","body":"fixture behavior","reason":"rest","emotion":"calm","energy":"low"}""").ok)
        finish("a","behavior-enter")
        val cycle=active()!!.getValue("id").jsonPrimitive.content
        fun session(tid:String)=requireNotNull(LocalToolSession.open(store,"a",tid,RemoteCrossWindowRequest("off"),RemoteDeskSlip(contextBudget=RemoteDeskContextBudget(comfortCeiling=16000)),model,restMaster=master))
        fun call(s:LocalToolSession,id:String,args:JsonObject)=s.execute(id,"rest_home_behavior",args.toString())
        fun read(s:LocalToolSession,id:String):JsonObject{
            val r=call(s,id,buildJsonObject{put("action","read");put("room","living")});assertTrue(r.output,r.ok)
            return Json.parseToJsonElement(r.output).jsonObject
        }
        fun state()=j.settings("a",model,"living")["model_behavior"] as? JsonObject
        fun base(v:JsonObject)=buildJsonObject{put("action","use");put("room","living");put("appearance_revision",v.getValue("appearance_revision"));put("base_event_id",v.getValue("base_event_id"));put("anchor_event_id",v.getValue("anchor_event_id"));put("layout_revision",v.getValue("layout_revision"))}
        begin("a","behavior-first",RemoteRestHomeIntent(cycle,"visit"))
        val s=session("behavior-first")
        val choices=read(s,"read")
        assertEquals(JsonPrimitive(""),choices["anchor_event_id"]);assertEquals(JsonPrimitive(0),choices["layout_revision"])
        assertTrue(choices.getValue("props").jsonArray.contains(JsonPrimitive("book")))
        val input=JsonObject(base(choices)+mapOf("pose" to JsonPrimitive("sit"),"prop" to JsonPrimitive("book"),"short" to JsonPrimitive("cheer")))
        val first=call(s,"use",input);assertTrue(first.output,first.ok)
        assertTrue(Json.parseToJsonElement(first.output).jsonObject.getValue("created").jsonPrimitive.boolean)
        assertNull(state())
        val retry=call(session("behavior-first"),"use",input);assertTrue(retry.output,retry.ok)
        assertFalse(Json.parseToJsonElement(retry.output).jsonObject.getValue("created").jsonPrimitive.boolean)
        assertFalse(call(session("behavior-first"),"use",JsonObject(input+("short" to JsonPrimitive("sad")))).ok)
        val updated=read(session("behavior-first"),"read-new")
        assertFalse(call(session("behavior-first"),"second",JsonObject(base(updated)+("pose" to JsonPrimitive("idle")))).ok)
        finish("a","behavior-first")
        assertEquals(JsonPrimitive("sit"),state()!!["pose"]);assertEquals(JsonPrimitive("book"),state()!!["prop"])
        assertEquals(JsonNull,j.settings("a","other","living")["model_behavior"])
        assertEquals(JsonNull,j.settings("b",model,"living")["model_behavior"])
        assertEquals(JsonNull,j.settings("a",model,"study")["model_behavior"])
        begin("a","behavior-failed")
        val f=session("behavior-failed");val fchoices=read(f,"read");val fbase=base(fchoices)
        assertTrue(fchoices.getValue("short_cooldown_ms").jsonPrimitive.long>0L)
        assertFalse(call(f,"cooldown",JsonObject(fbase+("short" to JsonPrimitive("sad")))).ok)
        assertFalse(call(f,"invalid",JsonObject(fbase+mapOf("pose" to JsonPrimitive("sleep"),"prop" to JsonPrimitive("book")))).ok)
        val failed=call(session("behavior-failed"),"use",JsonObject(fbase+mapOf("pose" to JsonPrimitive("idle"),"prop" to JsonPrimitive("none"))))
        assertTrue(failed.output,failed.ok)
        val hist=histories.getValue("a")
        val error=hist.copy(turns=hist.turns.map{if(it.id=="behavior-failed")it.copy(assistant=RemoteAssistantBranches(variantsByUserVariant=mapOf("0" to listOf(RemoteVariant("error","failed",modelId=model,finishReason="error")))))else it})
        cache.putHistory("a",error);j.observe("a",error)
        assertEquals(JsonPrimitive("sit"),state()!!["pose"])
        val dir=java.nio.file.Files.createTempDirectory("behavior-zip").toFile()
        try{
            val zip=java.io.File(dir,"behavior.zip")
            val manifest=ArchiveV2Local.export(store,"com.elementeracoast.app",zip,restCatalog=catalog)
            val stage=ArchiveV2Stage(dir,"behavior-stage")
            assertEquals(manifest,ArchiveV2ZipReader.stage(zip,stage))
            val target=MemoryLocalPersistence();val restored=LocalRestJournal(target,master)
            ArchiveV2Local.restore(manifest,stage,setOf("chat","rest_journal","appearance"),"com.elementeracoast.app",target,true,restCatalog=catalog)
            assertEquals(j.archive()!!.getValue("events"),restored.archive()!!.getValue("events"))
            assertEquals(household,contract.decode(catalog,target.get(key)))
            val html=java.io.ByteArrayOutputStream()
            com.elementeracoast.app.feature.wolf.OfflineV2HtmlArchive.write(zip,html)
            val pages=mutableListOf<String>();java.util.zip.ZipInputStream(java.io.ByteArrayInputStream(html.toByteArray())).use{z->while(true){val e=z.nextEntry?:break;if(e.name.endsWith(".html"))pages.add(z.readBytes().decodeToString())}}
            val actionPage=pages.single{it.contains("模型动作记录，不重放")}
            assertTrue(actionPage.contains("anchor_event_id")&&actionPage.contains("layout_revision")&&actionPage.contains("cheer"))
            assertFalse(actionPage.contains("<script"))
            restored.saveSettings(1,LocalRestJournal.Settings(rest_enabled=true))
            assertEquals(JsonNull,restored.settings("a",model,"living")["model_behavior"])
            assertTrue(restored.events("a",cycle,model).getValue("items").jsonArray.all{it.jsonObject["action_frozen"]==JsonPrimitive(true)})
            val bad=j.archive()!!.let{a->JsonObject(a+("events" to JsonArray(a.getValue("events").jsonArray.mapIndexed{i,e->if(i==0)JsonObject(e.jsonObject+("body" to JsonPrimitive("""{"pose":"invented"}""")))else e})))}
            assertTrue(runCatching{LocalRestJournal(MemoryLocalPersistence(),master).restoreArchive(bad,true)}.isFailure)
            System.getenv("COAST_R78_NATIVE_BEHAVIOR_ZIP_OUT")?.let{zip.copyTo(java.io.File(it),overwrite=false)}
        }finally{dir.deleteRecursively()}
        val hidden=error.copy(turns=error.turns.map{if(it.id=="behavior-first")it.copy(user=it.user.copy(variants=it.user.variants.map{u->u.copy(hidden=true)}))else it})
        cache.putHistory("a",hidden)
        assertNull(state())
        assertTrue(LocalToolAudit(store).read().any{it["tool_key"]==JsonPrimitive("rest_home.behavior")&&it["status"]==JsonPrimitive("success")})
    }
    @Test fun behaviorProviderWireUsesCanonicalCompletedTurn()=kotlinx.coroutines.runBlocking{
        val master=com.elementeracoast.app.core.model.RestHomeMasterCatalog.load{path->requireNotNull(javaClass.getResourceAsStream("/rest-home/masters/"+path)).bufferedReader().use{it.readText()}}
        val c=master.catalog;val contract=com.elementeracoast.app.core.model.RestHomeContract
        val wolf=com.elementeracoast.app.core.model.RestHomeContract.Appearance("wire-wolf","Synthetic wolf","wolf",c.version,c.bodies.getValue("wolf").palettes.first())
        val cat=com.elementeracoast.app.core.model.RestHomeContract.Appearance("wire-cat","Synthetic cat","cat",c.version,c.bodies.getValue("cat").palettes.first())
        store.put(com.elementeracoast.app.feature.daily.resthome.RestHomeHouseholds.KEY,contract.encode(c,contract.initial(c,wolf,cat)))
        val j=LocalRestJournal(store,master);j.saveSettings(0,LocalRestJournal.Settings(rest_enabled=true))
        assertTrue(write(begin("a","wire-enter"),"enter","""{"kind":"enter","body":"wire entry","reason":"fixture","emotion":"calm","energy":"low"}""").ok)
        finish("a","wire-enter")
        begin("a","wire")
        val session=requireNotNull(LocalToolSession.open(store,"a","wire",RemoteCrossWindowRequest("off"),RemoteDeskSlip(contextBudget=RemoteDeskContextBudget(comfortCeiling=16000)),model,restMaster=master))
        var requests=0
        fun tool(id:String,args:JsonObject):String{
            val chunk=buildJsonObject{put("choices",buildJsonArray{add(buildJsonObject{put("delta",buildJsonObject{put("tool_calls",buildJsonArray{add(buildJsonObject{put("index",0);put("id",id);put("function",buildJsonObject{put("name","rest_home_behavior");put("arguments",args.toString())})})})});put("finish_reason","tool_calls")})})}
            return "data: "+chunk+"\n\ndata: [DONE]\n\n"
        }
        val http=okhttp3.OkHttpClient.Builder().addInterceptor{chain->
            val request=chain.request();assertEquals("provider.example",request.url.host)
            val buffer=okio.Buffer();request.body!!.writeTo(buffer)
            val payload=Json.parseToJsonElement(buffer.readUtf8()).jsonObject
            val reply=when(++requests){
                1->{assertTrue(payload.getValue("tools").toString().contains("rest_home_behavior"));tool("read",buildJsonObject{put("action","read");put("room","living")})}
                2->{val receipt=Json.parseToJsonElement(payload.getValue("messages").jsonArray.last().jsonObject.getValue("content").jsonPrimitive.content).jsonObject
                    assertEquals(JsonPrimitive(true),receipt["ok"])
                    tool("use",buildJsonObject{put("action","use");put("room","living");for(k in listOf("appearance_revision","base_event_id","anchor_event_id","layout_revision"))put(k,receipt.getValue(k));put("pose","sit");put("prop","book");put("short","cheer")})}
                3->{val receipt=Json.parseToJsonElement(payload.getValue("messages").jsonArray.last().jsonObject.getValue("content").jsonPrimitive.content).jsonObject
                    assertEquals(JsonPrimitive(true),receipt["created"])
                    assertEquals(JsonNull,j.settings("a",model,"living")["model_behavior"])
                    "data: {\"choices\":[{\"delta\":{\"content\":\"Synthetic reply\"},\"finish_reason\":\"stop\"}]}\n\ndata: [DONE]\n\n"}
                else->error("unexpected request")
            }
            okhttp3.Response.Builder().request(request).protocol(okhttp3.Protocol.HTTP_1_1).code(200).message("fixture").body(okhttp3.ResponseBody.create(null,reply)).build()
        }.build()
        val client=LocalProviderClient(http)
        val provider=LocalProviderConfig("fixture","Synthetic","https://provider.example/v1","fixture-only",listOf("model"))
        val events=mutableListOf<LocalProviderEvent>()
        client.streamWithTools(provider,"model",listOf(RemoteChatMessage("user","wire")),128,emptyList(),session).collect{events.add(it)}
        assertEquals(3,requests);assertEquals("stop",(events.last() as LocalProviderEvent.Done).reason)
        assertEquals(2,events.filterIsInstance<LocalProviderEvent.Tool>().size)
        assertTrue(events.filterIsInstance<LocalProviderEvent.Tool>().all{it.result.ok})
        assertEquals(JsonNull,j.settings("a",model,"living")["model_behavior"])
        finish("a","wire")
        val state=j.settings("a",model,"living").getValue("model_behavior").jsonObject
        assertEquals(JsonPrimitive("sit"),state["pose"]);assertEquals(JsonPrimitive("book"),state["prop"]);assertEquals(JsonPrimitive("cheer"),state["short"])
        begin("a","wire-layout")
        val second=requireNotNull(LocalToolSession.open(store,"a","wire-layout",RemoteCrossWindowRequest("off"),RemoteDeskSlip(contextBudget=RemoteDeskContextBudget(comfortCeiling=16000)),model,restMaster=master))
        val read=second.execute("read","rest_home_behavior","""{"action":"read","room":"living"}""")
        assertTrue(read.output,read.ok);val r=Json.parseToJsonElement(read.output).jsonObject
        val layout=com.elementeracoast.app.core.model.RestFurniture.Layout("living",1,master.layouts.getValue("living"))
        val repository=com.elementeracoast.app.feature.daily.resthome.RestFurnitureRepository(c,store,null)
        repository.save(0,layout)
        assertEquals(JsonNull,j.settings("a",model,"living")["model_behavior"])
        val stale=buildJsonObject{put("action","use");put("room","living");for(k in listOf("appearance_revision","base_event_id","anchor_event_id","layout_revision"))put(k,r.getValue(k));put("pose","idle")}
        assertFalse(second.execute("stale","rest_home_behavior",stale.toString()).ok)
        assertEquals(1,j.archive()!!.getValue("events").jsonArray.count{it.jsonObject["kind"]==JsonPrimitive("behavior")})
    }
    @Test fun modelAnchorUsesAuthorizedRealInstanceAndFrozenArchive()=kotlinx.coroutines.runBlocking{
        val master=com.elementeracoast.app.core.model.RestHomeMasterCatalog.load{path->requireNotNull(javaClass.getResourceAsStream("/rest-home/masters/"+path)).bufferedReader().use{it.readText()}}
        val catalog=master.catalog
        val furniture=com.elementeracoast.app.core.model.RestFurniture
        val contract=com.elementeracoast.app.core.model.RestHomeContract
        val j=LocalRestJournal(store,master)
        fun session(cid:String,tid:String)=requireNotNull(LocalToolSession.open(store,cid,tid,RemoteCrossWindowRequest("off"),RemoteDeskSlip(contextBudget=RemoteDeskContextBudget(comfortCeiling=16000)),model,restMaster=master))
        fun tool(s:LocalToolSession,id:String,input:JsonObject)=s.execute(id,"rest_home_anchor",input.toString())
        fun state()=j.settings()["model_anchor"] as? JsonObject
        j.saveSettings(0,LocalRestJournal.Settings(rest_enabled=true))
        val before=begin("a","anchor-enter")
        assertFalse(tool(before,"denied",buildJsonObject{put("action","list");put("room","bedroom")}).ok)
        assertTrue(write(before,"enter","""{"kind":"enter","body":"fixture anchor","reason":"rest","emotion":"calm","energy":"low"}""").ok)
        finish("a","anchor-enter")
        begin("l","forbidden")
        assertFalse(tool(session("l","forbidden"),"list",buildJsonObject{put("action","list");put("room","bedroom")}).ok)
        begin("a","anchor-action")
        val read=tool(session("a","anchor-action"),"list",buildJsonObject{put("action","list");put("room","bedroom")})
        assertTrue(read.output,read.ok)
        val listed=Json.parseToJsonElement(read.output).jsonObject
        assertEquals(JsonPrimitive(0),listed["layout_revision"])
        val selected=listed.getValue("items").jsonArray.map{it.jsonObject}.single{it["instance_id"]==JsonPrimitive("bedroom:bedroom-bed")&&it["anchor_id"]==JsonPrimitive("sleep-right")}
        val input=buildJsonObject{put("action","use");put("room","bedroom");put("layout_revision",0);put("instance_id",selected.getValue("instance_id"));put("anchor_id",selected.getValue("anchor_id"))}
        val result=tool(session("a","anchor-action"),"use",input)
        assertTrue(result.output,result.ok)
        val output=Json.parseToJsonElement(result.output).jsonObject
        val event=output.getValue("event").jsonObject
        assertEquals(JsonPrimitive("u-anchor-action"),event["source_user_id"])
        assertEquals(JsonPrimitive("anchor-action"),event["source_turn_id"])
        assertEquals(JsonPrimitive("sleep-right"),state()!!["anchorId"])
        assertEquals("",store.get(furniture.key("bedroom")))
        assertTrue(tool(session("a","anchor-action"),"use",input).ok)
        assertEquals(1,j.archive()!!.getValue("events").jsonArray.size)
        val animals=catalog.bodies.entries.take(2).mapIndexed{index,(id,body)->com.elementeracoast.app.core.model.RestHomeContract.Appearance("fixture-"+index,"Fixture "+index,id,catalog.version,body.palettes.first(),body.variants.firstOrNull())}
        val household=contract.initial(catalog,animals[0],animals[1]).copy(humanEnabled=true)
        val scene=contract.scene(catalog,"bedroom",master.layouts.getValue("bedroom"),household,"bedroom:bedroom-bed" to "sleep-left","bedroom:bedroom-bed" to "sleep-right")
        val actors=scene.layers.filter{it.actor!=null}
        assertEquals("sleep-right",actors.single{it.actor!!.role=="model"}.actor!!.anchorId)
        assertEquals("sleep-left",actors.single{it.actor!!.role=="human"}.actor!!.anchorId)
        val dir=java.nio.file.Files.createTempDirectory("model-anchor-archive").toFile()
        try{
            val zip=java.io.File(dir,"anchor.zip")
            val manifest=ArchiveV2Local.export(store,"com.elementeracoast.app",zip)
            val stage=ArchiveV2Stage(dir,"anchor-stage")
            assertEquals(manifest,ArchiveV2ZipReader.stage(zip,stage))
            val target=MemoryLocalPersistence();val targetJournal=LocalRestJournal(target,master)
            val modules=setOf("chat","rest_journal")
            ArchiveV2Local.restore(manifest,stage,modules,"com.elementeracoast.app",target,false)
            assertNull(targetJournal.archive())
            ArchiveV2Local.restore(manifest,stage,modules,"com.elementeracoast.app",target,true)
            assertEquals(JsonNull,targetJournal.settings()["model_anchor"])
            val targetSettings=LocalRestJournal.Settings(rest_enabled=true)
            targetJournal.saveSettings(1,targetSettings)
            assertEquals(JsonNull,targetJournal.settings()["model_anchor"])
            val cycle=active()!!.getValue("id").jsonPrimitive.content
            val restored=targetJournal.events("a",cycle,model).getValue("items").jsonArray.single().jsonObject
            assertEquals(event["id"],restored["id"]);assertEquals(JsonPrimitive(true),restored["action_frozen"])
        }finally{dir.deleteRecursively()}
        val repo=com.elementeracoast.app.feature.daily.resthome.RestFurnitureRepository(catalog,store,null)
        val saved=repo.save(0,com.elementeracoast.app.core.model.RestFurniture.Layout("bedroom",1,master.layouts.getValue("bedroom")))
        assertNull(state())
        assertFalse(tool(session("a","anchor-action"),"stale",input).ok)
        val current=JsonObject(input+("layout_revision" to JsonPrimitive(saved.revision)))
        assertTrue(tool(session("a","anchor-action"),"new",current).ok)
        repo.save(saved.revision,saved.copy(instances=saved.instances.map{if(it.id==selected["instance_id"]!!.jsonPrimitive.content)it.copy(visible=false)else it}))
        assertNull(state())
        assertFalse(tool(session("a","anchor-action"),"hidden",JsonObject(current+("layout_revision" to JsonPrimitive(saved.revision+1)))).ok)
        val pending=session("a","anchor-action")
        j.saveSettings(revision(),settings().copy(rest_enabled=false))
        assertFalse(tool(pending,"revoked",buildJsonObject{put("action","list");put("room","bedroom")}).ok)
        assertNull(state())
        assertTrue(LocalToolAudit(store).read().any{it["tool_key"]==JsonPrimitive("rest_home.anchor")&&it["status"]==JsonPrimitive("success")})
    }
    @Test fun foregroundInputDurationUsesExactOwnerTurnModelAndIndependentConsent(){
        begin("a","duration")
        val wire=RemoteForegroundInput(18,"a","duration","u-duration",model)
        val knowledge=LocalKnowledgeStore(store)
        val messages=listOf(RemoteChatMessage("user","fixture duration"))
        fun assemble(value:RemoteForegroundInput?,modelId:String=model)=knowledge.context(messages,16000,"main_chat","a",turnId="duration",reality=RemoteRealityContext(foregroundInput=value),modelId=modelId)
        val actual=assemble(wire)
        assertTrue(actual.messages.any{it.content.contains("约 18 秒")})
        assertEquals("foreground_input",actual.receipt.realityContext.deliveredItems.single().key)
        assertTrue(assemble(wire,"wrong").receipt.realityContext.deliveredItems.none{it.key=="foreground_input"})
        assertTrue(assemble(wire.copy(userVariantId="wrong")).receipt.realityContext.deliveredItems.none{it.key=="foreground_input"})
        assertTrue(assemble(null).receipt.realityContext.deliveredItems.none{it.key=="foreground_input"})
    }
}
