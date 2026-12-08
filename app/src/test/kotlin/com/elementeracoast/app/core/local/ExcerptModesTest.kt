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
        cache.putHistory("synthetic-window",RemoteHistory(conversationId="synthetic-window",turns=listOf(RemoteTurn("synthetic-turn",user=RemoteUserBranch(variants=listOf(RemoteVariant("synthetic-user","fixture",hidden=true)))))))
        val hiddenMessage=p.response(module).getValue("revisions").jsonArray.single().jsonObject
        assertEquals("conversation",hiddenMessage.getValue("source_target").jsonObject.getValue("kind").jsonPrimitive.content)
        assertEquals(JsonNull,hiddenMessage["source_message_id"])
        cache.putConversations(listOf(RemoteConversation("synthetic-window","fixture",deletedAt="2026-01-01T00:00:00Z")))
        assertFalse(p.response(module).getValue("revisions").jsonArray.single().jsonObject.containsKey("source_target"))
        cache.putConversations(emptyList())
        val hidden=p.response(module).getValue("revisions").jsonArray.single().jsonObject
        assertFalse(hidden.containsKey("source_target"))
        assertEquals(JsonNull,hidden["source_conversation_id"])
        assertEquals(JsonNull,hidden["source_message_id"])
        assertEquals("synthetic-window",p.read(module)!!.revisions.single().getValue("source_conversation_id").jsonPrimitive.content)
    }
    @Test fun actualWebModesZipRestoresAndNativeReexports(){
        val app="com.elementeracoast.app";val dir=Files.createTempDirectory("synthetic-mode-cross").toFile()
        try{
            val input=File(dir,"web.zip")
            val encoded=requireNotNull(javaClass.getResourceAsStream("/synthetic-web-modes.zip.b64")).bufferedReader().use{it.readText().trim()}
            input.writeBytes(java.util.Base64.getDecoder().decode(encoded))
            val stage=ArchiveV2Stage(dir,"input");val m=ArchiveV2ZipReader.stage(input,stage)
            assertEquals("backend",m.workspace);assertEquals(4,m.records.size)
            assertTrue(m.records.all{it.module==module&&it.mediaObjects.isEmpty()&&it.dependencies.isEmpty()})
            val records=ArchiveV2Knowledge.read(m,stage,setOf(module),app)
            val root=records.single{it.kind==module}.data
            assertFalse(root.containsKey("write_mode"));assertFalse(root.containsKey("write_grant"))
            val history=records.filter{it.kind==module+"_revisions"}.map{it.data}.sortedBy{it.getValue("revision").jsonPrimitive.int}
            assertEquals(listOf("confirm","autonomous","restore"),history.map{it.getValue("confirmation_mode").jsonPrimitive.content})
            assertEquals("SYNTHETIC MODE FIRST",root.getValue("body").jsonPrimitive.content)
            assertTrue(history.all{it.getValue("source_model").jsonPrimitive.content=="synthetic-web"})
            for(mode in listOf("read_only","candidate","autonomous")){
                val local=MemoryLocalPersistence();val p=LocalPortraitStore(local);set(p,mode)
                val prior=LocalPortraitStore.grant(p.read(module)!!.root)
                assertEquals(4,ArchiveV2Local.restore(m,stage,setOf(module),app,local,false).counts.getValue(module).ready)
                ArchiveV2Local.restore(m,stage,setOf(module),app,local,true)
                assertEquals(mode,LocalPortraitStore.mode(p.read(module)!!.root))
                assertNotEquals(prior,LocalPortraitStore.grant(p.read(module)!!.root))
                assertEquals(history,p.read(module)!!.revisions)
                assertEquals(4,ArchiveV2Local.restore(m,stage,setOf(module),app,local,true).counts.getValue(module).existing)
            }
            val store=MemoryLocalPersistence();val p=LocalPortraitStore(store)
            ArchiveV2Local.restore(m,stage,setOf(module),app,store,true)
            assertEquals("candidate",LocalPortraitStore.mode(p.read(module)!!.root))
            assertEquals(history,p.read(module)!!.revisions)
            set(p,"autonomous")
            val r=p.read(module)!!.root
            val out=p.submitSelf("SYNTHETIC NATIVE MODE AUTO","rewrite","fixture","synthetic-mode-window","synthetic-native-mode-auto","synthetic-native",4,"autonomous",LocalPortraitStore.grant(r))
            assertEquals("applied",out.status)
            p.patch(module,buildJsonObject{put("action","restore");put("revision",3);put("expected_revision",5)})
            val after=p.read(module)!!
            assertEquals(history,after.revisions.take(3))
            assertEquals("SYNTHETIC MODE AUTO",p.body(module))
            assertEquals(6,after.root.getValue("revision").jsonPrimitive.int)
            val output=File(dir,"native.zip");val exported=ArchiveV2Local.export(store,app,output)
            assertTrue(exported.records.all{it.module in setOf(module,"chat_layout")&&it.mediaObjects.isEmpty()&&it.dependencies.isEmpty()})
            val os=ArchiveV2Stage(dir,"output");assertEquals(exported,ArchiveV2ZipReader.stage(output,os))
            val target=MemoryLocalPersistence();ArchiveV2Local.restore(exported,os,setOf(module),app,target,true)
            assertEquals("candidate",LocalPortraitStore.mode(LocalPortraitStore(target).read(module)!!.root))
            assertEquals(after.revisions,LocalPortraitStore(target).read(module)!!.revisions)
            System.getenv("COAST_SYNTHETIC_MODES_ZIP_OUT")?.let{File(it).writeBytes(output.readBytes())}
        }finally{dir.deleteRecursively()}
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
