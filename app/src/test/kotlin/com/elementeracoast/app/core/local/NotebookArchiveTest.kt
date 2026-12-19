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
            val app="com.elementeracoast.app";val src=MemoryLocalPersistence()
            val rows=(1..101).map { i ->
                val status=when(i){1->"confirmed";100->"discarded";else->"pending"}
                RemoteNotebookPaper("paper_"+i.toString(16).padStart(64,'0'),i,(i-1)/100+1,"<fixture> "+i,status,1,
                    10L,if(status=="pending") null else 11L,"fixture/model","fixture","Synthetic","main_chat","t"+i,"u"+i)
            }
            src.atomic{LocalNotebookStore(it).restorePapers(rows,true)}
            val exact=LocalNotebookStore(src).archivePapers()
            val file=File(dir,"fixture.zip");val m=ArchiveV2Local.export(src,app,file);val stage=ArchiveV2Stage(dir,"verified")
            assertEquals(m,ArchiveV2ZipReader.stage(file,stage))
            assertEquals(101,m.records.count{it.module=="notebook"})
            val target=MemoryLocalPersistence();val dst=LocalNotebookStore(target)
            val portrait=LocalPortraitStore(target).body("self_portrait")
            assertEquals(101,ArchiveV2Local.restore(m,stage,setOf("notebook"),app,target,false).counts.getValue("notebook").ready)
            assertTrue(dst.archivePapers().isEmpty())
            ArchiveV2Local.restore(m,stage,setOf("notebook"),app,target,true)
            assertEquals(exact,dst.archivePapers());assertTrue(target.get("local.notebook.settings.v1").isEmpty())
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