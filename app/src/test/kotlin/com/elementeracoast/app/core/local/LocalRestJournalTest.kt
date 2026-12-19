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
    @Test fun normalWorkbenchDoesNotExposeRetiredRoomOrNotebookTools(){
        journal.saveSettings(0,LocalRestJournal.Settings(rest_enabled=true,excerpt_enabled=true,excerpt_min=1))
        begin("a","first");finish("a","first")
        val live=begin("a","second")
        val names=live.tools.toString()
        assertTrue(names.contains("rest_home_write_note"))
        for(retired in listOf("notebook_write","rest_home_behavior","rest_home_anchor","rest_home_emoji"))assertFalse(names.contains(retired))
        assertFalse(write(live,"old","""{"body":"not allowed","kind":"enter"}""").ok)
        assertTrue(write(live,"write","""{"body":"ordinary stays"}""").ok)
        assertEquals("ordinary",notes().single().jsonObject.getValue("kind").jsonPrimitive.content)
        assertNull(active())
    }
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
    @Test fun largeJournalZipGroupRestoresWholeAndRejectsMissingShard():Unit=kotlinx.coroutines.runBlocking{
        journal.saveSettings(0,LocalRestJournal.Settings(excerpt_enabled=true,excerpt_min=1))
        begin("a","large-prior");finish("a","large-prior")
        val grant=begin("a","large-seed")
        assertTrue(write(grant,"large-seed","""{"body":"seed"}""").ok)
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
