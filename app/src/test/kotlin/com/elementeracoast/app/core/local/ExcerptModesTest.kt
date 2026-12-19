package com.elementeracoast.app.core.local

import com.elementeracoast.app.core.remote.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ExcerptModesTest {
    private val module="self_portrait"
    private fun set(p:LocalPortraitStore,mode:String)=p.patch(module,buildJsonObject{put("write_enabled",mode!="read_only")})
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
            for(mode in listOf("read_only","candidate")){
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
            val r=p.read(module)!!.root
            val out=p.submitSelf("SYNTHETIC NATIVE MODE AUTO","rewrite","fixture","synthetic-mode-window","synthetic-native-mode-auto","synthetic-native",4,"candidate",LocalPortraitStore.grant(r))
            assertEquals("pending",out.status)
            p.confirm(module,out.id,RemoteGlobalExcerptConfirmRequest("confirm",null,"user"))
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
    @Test fun oldAutonomousGrantCannotWriteFormalPortrait(){
        val s=MemoryLocalPersistence();val p=LocalPortraitStore(s)
        set(p,"candidate")
        val old=p.read(module)!!
        p.write(module,old.copy(root=JsonObject(old.root+("write_mode" to JsonPrimitive("autonomous")))))
        val legacy=p.read(module)!!.root
        val revision=legacy.getValue("revision").jsonPrimitive.int
        val oldGrant="autonomous:"+legacy.getValue("updated_at").jsonPrimitive.long
        fun submit(mode:String,grant:String)=p.submitSelf("new body","rewrite","fixture",
            "synthetic-window","synthetic-turn","synthetic-model",revision,mode,grant)
        assertEquals("candidate",LocalPortraitStore.mode(legacy))
        assertTrue(runCatching{submit("autonomous",oldGrant)}.isFailure)
        assertTrue(runCatching{p.patch(module,buildJsonObject{put("write_mode","autonomous");put("confirm_autonomous",true)})}.isFailure)
        val candidate=submit("candidate",LocalPortraitStore.grant(legacy))
        assertEquals("pending",candidate.status)
        assertEquals(old.root.getValue("body"),p.read(module)!!.root.getValue("body"))
        set(p,"read_only")
        assertTrue(runCatching{submit("read_only",LocalPortraitStore.grant(p.read(module)!!.root))}.isFailure)
        p.confirm(module,candidate.id,RemoteGlobalExcerptConfirmRequest("confirm",null,"user"))
        assertEquals("new body",p.body(module))
    }
}
