package com.elementeracoast.app.core.local

import com.elementeracoast.app.core.remote.*
import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.*
import org.junit.Test

class LocalConfirmedDeleteTest {
    @Test fun deleteThroughHistoryRouteKeepsSavedAndSharedFiles(){
        val store=MemoryLocalPersistence()
        val cache=RemoteCacheStore(store,strictReads=true)
        val cid="test"
        cache.putConversations(listOf(RemoteConversation(cid,"fixture","main")))
        val originals=LocalAttachmentStore(store)
        fun file(name:String)=originals.upload(cid,name,"text/plain",name.encodeToByteArray())
        val saved=file("saved.txt")
        val shared=file("shared.txt")
        val exclusive=file("exclusive.txt")
        val draft=file("draft.txt")
        val a=RemoteVariant("one",attachments=listOf(saved,shared,exclusive))
        val b=RemoteVariant("two",attachments=listOf(shared))
        val time="2026-12-12T00:00:00Z"
        fun history(variants:List<RemoteVariant>)=RemoteHistory(conversationId=cid,updatedAt=time,
            turns=listOf(RemoteTurn("turn",user=RemoteUserBranch(variants=variants))))
        val old=history(listOf(a,b))
        originals.linkHistory(cid,old);cache.putHistory(cid,old)
        store.put("local.echo.test.one","metadata")
        LocalSideRecords(store).saveTreasure(buildJsonObject{put("kind","file");put("conversation_id",cid);put("source_id",saved.id)})
        val http=OkHttpClient.Builder().addInterceptor(LocalCoastTransport(store)).build()
        fun remove(revision:String):Int {
            val next=Json.encodeToString(RemoteHistory.serializer(),history(listOf(b)))
            val request=Request.Builder().url("https://"+LocalCoastTransport.HOST+"/api/chat/history?conversation_id=test")
                .put(next.toRequestBody("application/json".toMediaType()))
                .header("X-Coast-Delete-Revision",revision).build()
            return http.newCall(request).execute().use{it.code}
        }
        assertEquals(409,remove("stale"))
        assertEquals(4,originals.entries().size)
        assertEquals(200,remove(time))
        assertEquals("two",cache.history(cid)!!.turns.single().user.variants.single().id)
        assertEquals(setOf(saved.id,shared.id,draft.id),originals.entries().map{it.metadata.getValue("id").jsonPrimitive.content}.toSet())
        originals.entries().forEach{assertTrue(originals.bytes(it).isNotEmpty())}
        assertNull(store.getBinary("local.attachment.original.v2."+exclusive.id))
        assertTrue(store.get("local.echo.test.one").isEmpty())
    }
}
