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
    @Test fun retiredStorageDiscardsOnlyPetAndIndependentNotebookRecords(){
        journal.saveSettings(0,LocalRestJournal.Settings(excerpt_enabled=true,excerpt_min=1))
        begin("a","prior");finish("a","prior")
        val g=begin("a","keep")
        assertTrue(write(g,"save","""{"body":"ordinary exact body"}""").ok)
        finish("a","keep")
        val state=Json.parseToJsonElement(store.get(LocalRestJournal.KEY)).jsonObject
        val old=state.getValue("notes").jsonArray.single().jsonObject
        val transition=JsonObject(old+mapOf("id" to JsonPrimitive("old-pet-note"),"seq" to JsonPrimitive(2),"ordinary" to JsonPrimitive(0),"kind" to JsonPrimitive("enter"),"cycle_id" to JsonPrimitive("old-cycle")))
        val oldCycle=buildJsonObject{
            put("id","old-cycle");put("started_at",10);put("entry_note_id","old-pet-note")
            put("reason","fixture");put("initial_emotion","fixture");put("initial_energy","fixture")
        }
        val event=buildJsonObject{
            put("seq",1);put("id","old-event");put("conversation_id","a");put("cycle_id",JsonNull)
            put("model",model);put("actor","human");put("kind","gift");put("value","amber");put("body","")
            put("room","outside");put("created_at",10)
        }
        store.put(LocalRestJournal.KEY,JsonObject(state+mapOf("activeId" to JsonPrimitive("old-cycle"),"notes" to JsonArray(listOf(old,transition)),"cycles" to JsonArray(listOf(oldCycle)),"events" to JsonArray(listOf(event)))).toString())
        val retiredKeys=listOf("local.notebook.last.v1","local.notebook.settings.v1","local.notebook.volume.v1.1","local.notebook.volume.v1.2","rest-home-owner","rest-furniture:living")
        for(key in retiredKeys)store.put(key,"retired")
        store.put("local.notebook.last.v1","101")
        store.put("local.notebook.volume.other.1","unrelated")
        val h=cache.history("a")
        val p=LocalPortraitStore(store)
        val portrait=p.propose("self_portrait","portrait exact body","rewrite","keep","a","keep",model)
        assertTrue(journal.hasPetRecords())
        store.atomicDelete{RetiredCoastFeatures.apply(it)}
        val archived=journal.archive()!!
        assertEquals("ordinary exact body",archived.getValue("notes").jsonArray.single().jsonObject.getValue("body").jsonPrimitive.content)
        assertEquals(old.getValue("id"),archived.getValue("notes").jsonArray.single().jsonObject.getValue("id"))
        assertTrue(archived.getValue("cycles").jsonArray.isEmpty())
        assertTrue(archived.getValue("events").jsonArray.isEmpty())
        assertFalse(journal.hasPetRecords())
        for(key in retiredKeys)assertEquals("",store.get(key))
        assertEquals("unrelated",store.get("local.notebook.volume.other.1"))
        assertEquals(h,cache.history("a"))
        assertEquals(portrait,p.read("self_portrait")!!.candidates.single().getValue("id").jsonPrimitive.content)
        val before=store.get(LocalRestJournal.KEY)
        store.atomicDelete{RetiredCoastFeatures.apply(it)}
        assertEquals(before,store.get(LocalRestJournal.KEY))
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
