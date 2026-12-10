package com.elementeracoast.app.core.local

import com.elementeracoast.app.core.model.ConversationContextSettings
import com.elementeracoast.app.core.remote.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class LocalNotebookTest {
    @Test fun independentPaperToolAndContext(){
        val s=MemoryLocalPersistence();val cache=RemoteCacheStore(s)
        cache.putConversations(listOf(RemoteConversation("synthetic","Synthetic")))
        cache.putHistory("synthetic",RemoteHistory(conversationId="synthetic",contextSettings=ConversationContextSettings(localModelWriteEnabled=true),
            turns=listOf(RemoteTurn("t",user=RemoteUserBranch(variants=listOf(RemoteVariant("u","fixture")))))))
        val k=LocalKnowledgeStore(s);val store=LocalNotebookStore(s)
        fun patch(mode:String,inject:Boolean,n:Int=3,random:Boolean=false)=s.atomic{LocalNotebookStore(it).patch(buildJsonObject{
            put("expected_revision",store.settings().revision);put("mode",mode);put("confirm_write",true);put("inject",inject);put("fixed_n",n);put("random_enabled",random)
        })}
        fun context(snapshot:RemoteDeskNotebook?=null)=k.context(listOf(RemoteChatMessage("user","fixture")),12000,"main_chat","synthetic",turnId="t",modelId="fixture/model",notebookSnapshot=snapshot)
        val portrait=LocalPortraitStore(s).body("self_portrait")
        patch("candidate",true)
        val initial=context()
        val session=k.toolSession("synthetic","t",RemoteCrossWindowRequest("off"),initial.receipt,"fixture/model")!!
        assertTrue(session.tools.toString().contains("notebook_write"))
        val result=session.execute("fixture-call","notebook_write","{\"body\":\"synthetic notebook paper\"}")
        assertTrue(result.output,result.ok)
        assertTrue(context().receipt.notebook!!.items.isEmpty())
        val id=session.receipt.notebook!!.writes.single().id
        s.atomic{LocalNotebookStore(it).resolve(id,"confirm")}
        val next=context()
        assertEquals(id,next.receipt.notebook!!.items.single().id)
        assertTrue(next.messages.first().content.contains("synthetic notebook paper"))
        patch("off",false)
        assertTrue(context().receipt.notebook!!.items.isEmpty())
        assertEquals(id,context(next.receipt.notebook).receipt.notebook!!.items.single().id)
        assertFalse(session.execute("revoked","notebook_write","{\"body\":\"revoked\"}").ok)
        assertEquals(portrait,LocalPortraitStore(s).body("self_portrait"))
        assertEquals(1,store.page(null)["items"]!!.jsonArray.size)
    }
    @Test fun volumeBoundariesAndStableCandidateOrder(){
        val s=MemoryLocalPersistence();val cache=RemoteCacheStore(s)
        cache.putConversations(listOf(RemoteConversation("synthetic","Synthetic")))
        val store=LocalNotebookStore(s)
        val grant=s.atomic{LocalNotebookStore(it).patch(buildJsonObject{put("expected_revision",1);put("mode","candidate");put("confirm_write",true)})}
        var first=""
        for(i in 1..101){
            cache.putHistory("synthetic",RemoteHistory(conversationId="synthetic",contextSettings=ConversationContextSettings(localModelWriteEnabled=true),turns=listOf(RemoteTurn("t"+i,user=RemoteUserBranch(variants=listOf(RemoteVariant("u"+i,"fixture")))))))
            val value=buildJsonObject{put("body","paper "+i)}
            val result=s.atomic{LocalNotebookStore(it).append("synthetic","t"+i,"u"+i,"fixture/model","call"+i,value,grant)}
            if(i==1)first=result["id"]!!.jsonPrimitive.content
            if(i==101){
                assertEquals(2,result["paper"]!!.jsonObject["volume"]!!.jsonPrimitive.int)
                assertFalse(s.atomic{LocalNotebookStore(it).append("synthetic","t"+i,"u"+i,"fixture/model","call"+i,value,grant)}["created"]!!.jsonPrimitive.boolean)
            }
        }
        val before=store.page(null)
        s.atomic{LocalNotebookStore(it).resolve(first,"confirm")}
        assertEquals(before,store.page(null))
        assertEquals(first,store.page(2)["items"]!!.jsonArray.single().jsonObject["id"]!!.jsonPrimitive.content)
        assertEquals("confirmed",store.page(2)["items"]!!.jsonArray.single().jsonObject["status"]!!.jsonPrimitive.content)
    }
}