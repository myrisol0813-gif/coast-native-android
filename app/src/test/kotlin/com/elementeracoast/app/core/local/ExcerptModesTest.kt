package com.elementeracoast.app.core.local

import com.elementeracoast.app.core.remote.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

class ExcerptModesTest {
    private val module="self_portrait"
    private fun set(p:LocalPortraitStore,mode:String)=p.patch(module,buildJsonObject{put("write_mode",mode);put("confirm_autonomous",mode=="autonomous")})
    @Test fun sourceLinksOnlyUseVisibleLocalEvidence(){
        val s=MemoryLocalPersistence();val p=LocalPortraitStore(s);val cache=RemoteCacheStore(s)
        cache.putConversations(listOf(RemoteConversation("synthetic-window","fixture")))
        cache.putHistory("synthetic-window",RemoteHistory(conversationId="synthetic-window",turns=listOf(RemoteTurn("synthetic-turn",user=RemoteUserBranch(variants=listOf(RemoteVariant("synthetic-user","fixture")))))))
        val c=p.propose(module,"synthetic source body","rewrite","fixture","synthetic-window","synthetic-turn","synthetic-model")
        p.confirm(module,c,RemoteGlobalExcerptConfirmRequest("confirm",null,"user"))
        val shown=p.response(module).getValue("revisions").jsonArray.single().jsonObject
        assertEquals("synthetic-user",shown.getValue("source_target").jsonObject.getValue("message_id").jsonPrimitive.content)
        cache.putConversations(emptyList())
        val hidden=p.response(module).getValue("revisions").jsonArray.single().jsonObject
        assertFalse(hidden.containsKey("source_target"))
        assertEquals(JsonNull,hidden["source_conversation_id"])
        assertEquals(JsonNull,hidden["source_message_id"])
        assertEquals("synthetic-window",p.read(module)!!.revisions.single().getValue("source_conversation_id").jsonPrimitive.content)
    }
    @Test fun ownerModeAndRestoreRemainAtomicAndArchiveNeverGrantsAutonomous(){
        val store=MemoryLocalPersistence();val p=LocalPortraitStore(store)
        fun root()=p.read(module)?.root
        fun revision()=root()?.get("revision")?.jsonPrimitive?.int?:1
        fun submit(body:String,rev:Int=revision(),mode:String=LocalPortraitStore.mode(root()),grant:String?=LocalPortraitStore.grant(root()))=
            p.submitSelf(body,"rewrite","fixture","synthetic-window","synthetic-turn","synthetic-model",rev,mode,grant)
        assertEquals("candidate",LocalPortraitStore.mode(root()))
        p.patch(module,buildJsonObject{put("write_enabled",false)})
        assertEquals("read_only",LocalPortraitStore.mode(root()))
        assertTrue(runCatching{submit("forbidden")}.isFailure)
        p.patch(module,buildJsonObject{put("write_enabled",true)})
        assertEquals("candidate",LocalPortraitStore.mode(root()))
        val c=submit("synthetic initial");assertEquals("pending",c.status);assertEquals(1,revision())
        p.confirm(module,c.id,RemoteGlobalExcerptConfirmRequest("confirm",null,"user"))
        assertTrue(runCatching{p.patch(module,buildJsonObject{put("write_mode","autonomous")})}.isFailure)
        set(p,"autonomous")
        val oldGrant=LocalPortraitStore.grant(root())
        assertTrue(runCatching{p.propose(module,"legacy","rewrite","fixture","synthetic-window","synthetic-turn","synthetic-model",expectedRevision=2)}.isFailure)
        assertTrue(runCatching{submit("missing grant",grant=null)}.isFailure)
        set(p,"read_only");set(p,"autonomous")
        assertTrue(runCatching{submit("stale grant",2,"autonomous",oldGrant)}.isFailure)
        val base=revision();val grant=LocalPortraitStore.grant(root())
        val pool=Executors.newFixedThreadPool(2);val start=CountDownLatch(1)
        try{
            val results=listOf("synthetic A","synthetic B").map{body->pool.submit<Boolean>{start.await();runCatching{submit(body,base,"autonomous",grant)}.isSuccess}}
            start.countDown();assertEquals(1,results.count{it.get()})
        }finally{pool.shutdownNow()}
        assertEquals(3,revision());assertTrue(p.read(module)!!.candidates.isEmpty())
        assertTrue(runCatching{submit("duplicate",base,"autonomous",grant)}.isFailure)
        val previous=p.read(module)!!
        p.patch(module,buildJsonObject{put("action","restore");put("revision",2);put("expected_revision",3)})
        assertEquals(4,revision());assertEquals("synthetic initial",p.body(module))
        val history=p.read(module)!!.revisions
        assertEquals(previous.revisions,history.dropLast(1))
        assertEquals(listOf("confirm","autonomous","restore"),history.map{it.getValue("confirmation_mode").jsonPrimitive.content})
        assertEquals("model",history[1].getValue("operator").jsonPrimitive.content)
        assertEquals("synthetic-model",history[1].getValue("source_model").jsonPrimitive.content)
        assertTrue(runCatching{p.patch(module,buildJsonObject{put("action","restore");put("revision",2);put("expected_revision",3)})}.isFailure)
        val dir=Files.createTempDirectory("synthetic-excerpt-modes").toFile()
        try{
            val zip=File(dir,"mode.zip");val app="com.elementeracoast.app"
            val manifest=ArchiveV2Local.export(store,app,zip)
            val stage=ArchiveV2Stage(dir,"stage");assertEquals(manifest,ArchiveV2ZipReader.stage(zip,stage))
            val portable=ArchiveV2Knowledge.read(manifest,stage,setOf(module),app)
            assertFalse(portable.single{it.kind==module}.data.containsKey("write_mode"))
            val target=MemoryLocalPersistence()
            ArchiveV2Local.restore(manifest,stage,setOf(module),app,target,true)
            val imported=LocalPortraitStore(target).read(module)!!
            assertEquals("candidate",LocalPortraitStore.mode(imported.root))
            assertEquals(p.body(module),imported.root.getValue("body").jsonPrimitive.content)
            assertEquals(history,imported.revisions)
            assertEquals(4,ArchiveV2Local.restore(manifest,stage,setOf(module),app,target,true).counts.getValue(module).existing)
        }finally{dir.deleteRecursively()}
        p.patch(module,buildJsonObject{put("write_enabled",true)})
        assertEquals("candidate",LocalPortraitStore.mode(root()))
    }
}
