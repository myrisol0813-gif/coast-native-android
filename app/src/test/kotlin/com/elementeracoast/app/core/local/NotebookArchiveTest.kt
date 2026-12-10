package com.elementeracoast.app.core.local
import com.elementeracoast.app.core.remote.*
import com.elementeracoast.app.core.model.ConversationContextSettings
import kotlinx.serialization.json.*
import java.io.File
import java.nio.file.Files
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import org.junit.Assert.*
import org.junit.Test

class NotebookArchiveTest {
    @Test fun zipRestoreAndHtmlPreserveOriginalPaperAndNoGrant(){
        val dir=Files.createTempDirectory("notebook-archive").toFile()
        try{
            val app="com.elementeracoast.app";val src=MemoryLocalPersistence();val cache=RemoteCacheStore(src)
            cache.putConversations(listOf(RemoteConversation("fixture","Synthetic")))
            val cfg=src.atomic{LocalNotebookStore(it).patch(buildJsonObject{put("expected_revision",1);put("mode","candidate");put("confirm_write",true);put("inject",true)})}
            for(i in 1..101){
                cache.putHistory("fixture",RemoteHistory(conversationId="fixture",contextSettings=ConversationContextSettings(localModelWriteEnabled=true),turns=listOf(RemoteTurn("t"+i,user=RemoteUserBranch(variants=listOf(RemoteVariant("u"+i,"fixture")))))))
                src.atomic{LocalNotebookStore(it).append("fixture","t"+i,"u"+i,"fixture/model","call"+i,buildJsonObject{put("body","<fixture> "+i)},cfg)}
            }
            val store=LocalNotebookStore(src);val before=store.archivePapers()
            src.atomic{LocalNotebookStore(it).resolve(before.last().id,"confirm")}
            src.atomic{LocalNotebookStore(it).resolve(before[1].id,"discard")}
            val exact=store.archivePapers()
            val file=File(dir,"fixture.zip");val m=ArchiveV2Local.export(src,app,file);val stage=ArchiveV2Stage(dir,"verified")
            assertEquals(m,ArchiveV2ZipReader.stage(file,stage))
            assertEquals(101,m.records.count{it.module=="notebook"})
            val target=MemoryLocalPersistence();val dst=LocalNotebookStore(target)
            val portrait=LocalPortraitStore(target).body("self_portrait")
            assertEquals(101,ArchiveV2Local.restore(m,stage,setOf("notebook"),app,target,false).counts.getValue("notebook").ready)
            assertTrue(dst.archivePapers().isEmpty())
            ArchiveV2Local.restore(m,stage,setOf("notebook"),app,target,true)
            assertEquals(exact,dst.archivePapers());assertEquals("off",dst.settings().mode);assertFalse(dst.settings().inject)
            assertEquals(101,ArchiveV2Local.restore(m,stage,setOf("notebook"),app,target,true).counts.getValue("notebook").existing)
            assertEquals(portrait,LocalPortraitStore(target).body("self_portrait"))
            assertEquals(2,dst.archivePapers().first().volume)
            val out=ByteArrayOutputStream()
            com.elementeracoast.app.feature.wolf.OfflineV2HtmlArchive.write(file,out)
            var found=false
            ZipInputStream(out.toByteArray().inputStream()).use{zip->while(true){val e=zip.nextEntry?:break;if(e.name.endsWith(".html")&&zip.readBytes().decodeToString().contains("&lt;fixture&gt;"))found=true}}
            assertTrue(found)
        }finally{dir.deleteRecursively()}
    }
}