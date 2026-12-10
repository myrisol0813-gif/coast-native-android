package com.elementeracoast.app.core.local

import com.elementeracoast.app.core.model.ConversationContextSettings
import com.elementeracoast.app.core.remote.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class NotebookAcceptanceTest {
    @Test fun independentModesAndFrozenPreparedMessages() {
        val s=MemoryLocalPersistence();val cache=RemoteCacheStore(s);val cid="fixture"
        cache.putConversations(listOf(RemoteConversation(cid,"Synthetic")))
        cache.putHistory(cid,RemoteHistory(conversationId=cid,contextSettings=ConversationContextSettings(localModelWriteEnabled=true),
            turns=listOf(RemoteTurn("t",user=RemoteUserBranch(variants=listOf(RemoteVariant("u","input")))))))
        val store=LocalNotebookStore(s)
        val rows=(1..3).map{ i->RemoteNotebookPaper("paper_"+i.toString(16).padStart(64,'0'),i,1,"synthetic paper "+i,if(i==3)"pending" else "confirmed",1,i.toLong(),if(i==3)null else 100L+i,"fixture/model",cid,"Synthetic","main_chat","t","u") }
        s.atomic{LocalNotebookStore(it).restorePapers(rows,true)}
        fun settings(inject:Boolean,n:Int,random:Boolean){s.atomic{LocalNotebookStore(it).patch(buildJsonObject{put("expected_revision",store.settings().revision);put("inject",inject);put("fixed_n",n);put("random_enabled",random)})}}
        val knowledge=LocalKnowledgeStore(s)
        fun prepare(snapshot:RemoteDeskNotebook?=null)=knowledge.context(listOf(RemoteChatMessage("user","input")),12000,"main_chat",cid,turnId="t",modelId="fixture/model",notebookSnapshot=snapshot)
        settings(true,1,false)
        val first=prepare();val frozen=first.receipt.notebook!!
        assertEquals(listOf(rows[1].id),frozen.items.map{it.id})
        assertTrue(first.messages.any{it.content.contains(LocalNotebookStore.prompt(frozen))})
        settings(true,0,true)
        val random=store.select(1200){0.0};assertEquals(listOf(rows[0].id,rows[1].id),random.items.map{it.id})
        assertEquals(random,prepare(random).receipt.notebook)
        assertTrue(prepare(random).messages.any{it.content.contains(LocalNotebookStore.prompt(random))})
        settings(true,1,true);assertEquals(random.items,store.select(1200){0.0}.items)
        settings(true,0,false);assertTrue(prepare().receipt.notebook!!.items.isEmpty())
        settings(false,1,true);assertTrue(prepare().receipt.notebook!!.items.isEmpty())
        s.atomic{LocalNotebookStore(it).resolve(rows[2].id,"confirm")}
        assertEquals(frozen,prepare(frozen).receipt.notebook)
        assertTrue(prepare(frozen).messages.any{it.content.contains(LocalNotebookStore.prompt(frozen))})
        assertFalse(prepare(frozen).messages.any{it.content.contains(rows[2].body)})
    }
    @Test fun syntheticExchangeExport(){
        val file=System.getenv("COAST_NOTEBOOK_EXCHANGE")?.let(::File)?:return
        val s=MemoryLocalPersistence()
        val rows=(99..101).map{ i->
            val status=when(i){99->"pending";100->"discarded";else->"confirmed"}
            RemoteNotebookPaper("paper_"+i.toString(16).padStart(64,'0'),i,(i-1)/100+1,"<exchange> "+i,status,1,i.toLong(),if(status=="pending")null else i+100L,"fixture/model","fixture","Synthetic exchange","main_chat","t"+i,"u"+i)
        }
        s.atomic{LocalNotebookStore(it).restorePapers(rows,true)}
        val m=ArchiveV2Local.export(s,"com.elementeracoast.app",file)
        assertEquals(3,m.records.count{it.module=="notebook"})
        assertTrue(file.length() in 1..24000)
    }
}