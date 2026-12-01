package com.elementeracoast.app.core.local

import kotlinx.serialization.json.*
import com.elementeracoast.app.core.remote.RemoteHistory
import com.elementeracoast.app.core.remote.RemoteTurn
import com.elementeracoast.app.core.remote.RemoteUserBranch
import com.elementeracoast.app.core.remote.RemoteVariant
import com.elementeracoast.app.core.remote.RemoteProfile
import com.elementeracoast.app.core.remote.RemoteCacheStore
import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class ArchiveV2LocalTest {
    @Test fun localHistoryEnvelopeAboveCloudRowLimitCanPreviewAndRestore() {
        val root=Files.createTempDirectory("coast-large-local-v2").toFile()
        try {
            val source=MemoryLocalPersistence();val target=MemoryLocalPersistence();val cid="large-local-fixture"
            val cache=RemoteCacheStore(source)
            cache.putConversations(listOf(com.elementeracoast.app.core.remote.RemoteConversation(cid,"Large local fixture","main")))
            val history=RemoteHistory(conversationId=cid,turns=(1..40).map { n ->
                RemoteTurn("turn-$n",user=RemoteUserBranch(variants=listOf(RemoteVariant("msg-$n",content="x".repeat(48000)))))
            })
            cache.putHistory(cid,history)
            val app="com.elementeracoast.source";val zip=File(root,"large.zip")
            val manifest=ArchiveV2Local.export(source,app,zip)
            val record=manifest.records.single { it.module=="chat" }
            assertTrue(manifest.objects.single { it.objectSha256==record.recordObject }.size>1800000)
            val stage=ArchiveV2Stage(File(root,"stage"),"large")
            assertEquals(manifest,ArchiveV2ZipReader.stage(zip,stage))
            assertEquals(1,ArchiveV2Local.restore(manifest,stage,setOf("chat"),app,target,false).counts.getValue("chat").ready)
            assertNull(RemoteCacheStore(target).history(cid))
            ArchiveV2Local.restore(manifest,stage,setOf("chat"),app,target,true)
            assertEquals(history.turns,RemoteCacheStore(target).history(cid)!!.turns)
        } finally { root.deleteRecursively() }
    }

    @Test fun localZipRoundtripUsesRealAtomicRestore() {
        val root=Files.createTempDirectory("coast-local-v2").toFile()
        try {
            val source=MemoryLocalPersistence();val target=MemoryLocalPersistence()
            val profile=RemoteProfile(currentChatModel="model-fixture")
            RemoteCacheStore(source).putProfile(profile)
            val file=File(root,"local.zip")
            val app="com.elementeracoast.source"
            val manifest=ArchiveV2Local.export(source,app,file)
            val stage=ArchiveV2Stage(File(root,"stage"),"local")
            assertEquals(manifest,ArchiveV2ZipReader.stage(file,stage))
            val selection=setOf("model_profile")
            assertEquals(1,ArchiveV2Local.restore(manifest,stage,selection,app,target,false).counts.getValue("model_profile").ready)
            assertNull(RemoteCacheStore(target).profile())
            ArchiveV2Local.restore(manifest,stage,selection,app,target,true)
            assertEquals(profile,RemoteCacheStore(target).profile())
            assertTrue(manifest.modules.any { it.module=="attachments"&&it.coverage=="partial"&&it.count==0 })
        }finally{root.deleteRecursively()}
    }

    @Test fun autonomousWakeHistoryRoundTripsWithDisabledDraft(){
        val root=Files.createTempDirectory("coast-wake-v2").toFile()
        try{
            val source=MemoryLocalPersistence();val target=MemoryLocalPersistence();val cid="wake-window"
            val cache=RemoteCacheStore(source)
            cache.putConversations(listOf(com.elementeracoast.app.core.remote.RemoteConversation(cid,"自主唤醒","main")))
            cache.putHistory(cid,RemoteHistory(conversationId=cid))
            val v=Json.parseToJsonElement("""{"version":1,"settings":{"modelId":"fixture/model","config":{"timeZone":"UTC","dailyTime":"09:00","execution":{"invitation":"原始邀请","tokenBudget":8000}}},"runs":[{"claim_id":"historic","conversation_id":"wake-window","slot_key":"daily:2026-11-27","local_day":"2026-11-27","kind":"daily","model_id":"fixture/model","status":"completed","started_at":100,"updated_at":120,"result_json":"{\"total_tokens\":120}"}],"steps":[{"claim_id":"historic","step_index":0,"status":"completed","receipt_json":"{\"usage\":{\"total_tokens\":120}}","started_at":100,"finished_at":110}],"tools":[{"claim_id":"historic","step_index":0,"call_index":0,"tool_name":"dream_write_note","status":"completed","receipt_json":"{\"ok\":true}","started_at":110,"finished_at":120}],"notes":[{"claim_id":"historic","conversation_id":"wake-window","model_id":"fixture/model","body":"原始手记","created_at":120}],"replies":[]}""").jsonObject
            LocalDreamArchive(source).restore(cid,v,true)
            assertTrue(LocalDreamArchive(source).reply(cid,"historic","reply-id","原始回复"))
            val previous=LocalDreamArchive(source).export(cid)!!
            val app="com.elementeracoast.source";val zip=File(root,"wake.zip")
            val m=ArchiveV2Local.export(source,app,zip);val stage=ArchiveV2Stage(File(root,"stage"),"wake")
            assertEquals(m,ArchiveV2ZipReader.stage(zip,stage))
            ArchiveV2Local.restore(m,stage,setOf("chat"),app,target,false)
            assertNull(LocalDreamArchive(target).export(cid))
            ArchiveV2Local.restore(m,stage,setOf("chat"),app,target,true)
            assertEquals(previous,LocalDreamArchive(target).export(cid))
            val draft=Json.parseToJsonElement(target.get("local.dream.settings."+cid)).jsonObject
            assertFalse(draft.getValue("enabled").jsonPrimitive.boolean)
            assertEquals(JsonNull,draft["extraAt"])
            assertNotEquals(Json.parseToJsonElement(source.get("local.dream.settings."+cid)).jsonObject["revision"],draft["revision"])
            assertTrue(LocalDreamArchive(target).notes(cid,0).toString().contains("原始回复"))
            assertTrue(LocalDreamArchive(target).activity(cid,0).toString().contains("total_tokens"))
            val unsafe=JsonObject(v+("runs" to JsonArray(listOf(JsonObject(v.getValue("runs").jsonArray.single().jsonObject+("status" to JsonPrimitive("running")))))))
            assertTrue(runCatching{LocalDreamArchive(MemoryLocalPersistence()).restore(cid,unsafe,true)}.isFailure)
        }finally{root.deleteRecursively()}
    }

    @Test fun detachedRoomSnapshotsKeepOriginalBytesAcrossLocalZip(){
        val root=Files.createTempDirectory("coast-detached-dogtalk").toFile()
        try{
            val source=MemoryLocalPersistence();val target=MemoryLocalPersistence()
            val store=LocalDogtalkStore(source)
            store.save(buildJsonObject{put("room_scope","radio");put("body","current draft");put("read_mode","keep_private")})
            store.save(buildJsonObject{put("room_scope","lighthouse");put("body","other current draft");put("read_mode","keep_private")})
            val parents=store.read()
            val snapshots=parents.map{parent->
                val room=parent.data.getValue("room_scope").jsonPrimitive.content
                LocalDogtalkStore.Row("dogtalk_snapshots",JsonObject(parent.data.filterKeys{it !in setOf("type","status","source","updated_at","archived_at","last_read_at")}+buildJsonObject{
                    put("id","snapshot-"+room);put("dogtalk_id",parent.id);put("source_type",if(room=="radio")"radio_message" else "lighthouse_letter")
                    put("source_id","legacy-"+room);put("body","historical "+room)
                }))
            }
            store.write(parents+snapshots)
            val app="com.elementeracoast.source";val modules=LocalDogtalkStore.modules
            val file=File(root,"source.zip");val manifest=ArchiveV2Local.export(source,app,file)
            val stage=ArchiveV2Stage(File(root,"stage"),"original")
            assertEquals(manifest,ArchiveV2ZipReader.stage(file,stage))
            // These two record types have identical wire forms in cloud and local ZIPs.
            val cloud=manifest.copy(workspace="backend")
            val preview=ArchiveV2Local.restore(cloud,stage,modules,app,target,false)
            assertEquals(2,preview.counts.getValue("dogtalk_snapshots").archivedOnly)
            assertTrue(LocalDogtalkStore(target).read().isEmpty())
            ArchiveV2Local.restore(cloud,stage,modules,app,target,true)
            assertEquals(store.read().associateBy{it.id},LocalDogtalkStore(target).read().associateBy{it.id})
            assertEquals("current draft",LocalDogtalkStore(target).public("radio",null)["body"]!!.jsonPrimitive.content)
            assertEquals("keep_private",LocalDogtalkStore(target).public("radio",null)["read_mode"]!!.jsonPrimitive.content)
            val again=File(root,"again.zip");val m2=ArchiveV2Local.export(target,app,again)
            val s2=ArchiveV2Stage(File(root,"stage2"),"again");assertEquals(m2,ArchiveV2ZipReader.stage(again,s2))
            val finalStore=MemoryLocalPersistence();ArchiveV2Local.restore(m2,s2,modules,app,finalStore,true)
            assertEquals(store.read().associateBy{it.id},LocalDogtalkStore(finalStore).read().associateBy{it.id})
            val invalidHistory=RemoteHistory(conversationId="live",turns=listOf(RemoteTurn("turn-live",user=RemoteUserBranch(variants=listOf(RemoteVariant("v",dogtalkSnapshotId=snapshots.first().id))))))
            val rejected=runCatching{ArchiveV2Dogtalk.apply(parents+snapshots,modules,MemoryLocalPersistence(),mapOf("live" to invalidHistory),emptySet(),false)}
            assertTrue(rejected.isFailure)
        }finally{root.deleteRecursively()}
    }

    @Test fun projectLayoutZipRoundTripKeepsEmptyRoomsInstructionsAndDeletedSources(){
        val root=Files.createTempDirectory("coast-layout-v2").toFile()
        try{
            val source=MemoryLocalPersistence();val target=MemoryLocalPersistence();val cache=RemoteCacheStore(source)
            val a="layout-a";val b="layout-b"
            cache.putConversations(listOf(com.elementeracoast.app.core.remote.RemoteConversation(a,"分区窗口","main"),com.elementeracoast.app.core.remote.RemoteConversation(b,"项目窗口","main")))
            cache.putHistory(a,RemoteHistory(conversationId=a));cache.putHistory(b,RemoteHistory(conversationId=b))
            val p=LocalChatPartitions(source);val q=LocalChatProjects(source)
            val empty=JsonObject(emptyMap())
            fun name(s:String)=buildJsonObject{put("name",s)}
            val pid=p.execute("POST","",name("分区")).getValue("partition").jsonObject.getValue("id").jsonPrimitive.content
            val qid=q.execute("POST","",name("项目")).getValue("project").jsonObject.getValue("id").jsonPrimitive.content
            q.execute("POST","",name("空项目"));p.execute("POST","",name("空分区"))
            p.execute("PUT","/membership",buildJsonObject{put("conversation_id",a);put("partition_id",pid)})
            q.execute("PUT","/membership",buildJsonObject{put("conversation_id",b);put("project_id",qid)})
            q.execute("PUT","/"+qid+"/settings",buildJsonObject{put("instructions","【原始标题】\n项目正文");put("instruction_mode","project_only")})
            source.put(LocalRikkaImport.KEY,JsonArray(listOf(JsonPrimitive("deleted-fixture"))).toString())
            val expected=ArchiveV2ChatLayout.capture(source)
            val app="com.elementeracoast.source";val zip=File(root,"layout.zip")
            val m=ArchiveV2Local.export(source,app,zip);val stage=ArchiveV2Stage(File(root,"stage"),"layout")
            assertEquals(m,ArchiveV2ZipReader.stage(zip,stage))
            assertEquals(1,m.modules.single{it.module=="chat_layout"}.count)
            assertTrue(runCatching{ArchiveV2Local.restore(m,stage,setOf("chat_layout"),app,target,false)}.isFailure)
            val selection=setOf("chat","chat_layout")
            val preview=ArchiveV2Local.restore(m,stage,selection,app,target,false)
            assertEquals(7,preview.counts.getValue("chat_layout").ready)
            assertTrue(RemoteCacheStore(target).conversations().isEmpty())
            ArchiveV2Local.restore(m,stage,selection,app,target,true)
            assertEquals(expected,ArchiveV2ChatLayout.capture(target))
            assertEquals("【原始标题】\n项目正文",LocalChatProjects(target).context(b)?.instructions)
            assertTrue("deleted-fixture" in ArchiveV2ChatLayout.tombstones(target))
            assertEquals(0,ArchiveV2Local.restore(m,stage,setOf("chat_layout"),app,target,false).counts.getValue("chat_layout").ready)
            val legacy=m.copy(modules=m.modules.filter{it.module!="chat_layout"},records=m.records.filter{it.module!="chat_layout"},objects=m.objects.filter{d->m.records.any{it.module!="chat_layout"&&(it.recordObject==d.objectSha256||d.objectSha256 in it.mediaObjects)}})
            ArchiveV2Manifests.validate(legacy)
            LocalChatProjects(target).execute("PATCH","/"+qid,name("修改后"))
            assertTrue(runCatching{ArchiveV2Local.restore(m,stage,setOf("chat_layout"),app,target,true)}.isFailure)
            assertEquals("修改后",LocalChatProjects(target).context(b)?.name)
        }finally{root.deleteRecursively()}
    }
}
