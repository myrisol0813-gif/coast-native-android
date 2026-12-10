package com.elementeracoast.app.core.local
import com.elementeracoast.app.core.remote.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Base64

class NotebookExchangeImportTest {
    @Test fun restoreActualWebZip(){
        val dir=Files.createTempDirectory("web-notebook-exchange").toFile()
        try{
            val encoded=requireNotNull(javaClass.getResourceAsStream("/synthetic-web-notebook.zip.b64")).bufferedReader().use{it.readText()}
            val bytes=Base64.getMimeDecoder().decode(encoded)
            val file=File(dir,"web.zip");file.writeBytes(bytes)
            val stage=ArchiveV2Stage(dir,"verified");val m=ArchiveV2ZipReader.stage(file,stage)
            assertEquals(3,m.records.count{it.module=="notebook"})
            val target=MemoryLocalPersistence();val store=LocalNotebookStore(target);val app="com.elementeracoast.app"
            val rows=(99..101).map{i->
                val status=when(i){99->"pending";100->"discarded";else->"confirmed"}
                RemoteNotebookPaper("paper_"+i.toString(16).padStart(64,'0'),i,(i-1)/100+1,"<exchange> "+i,status,1,i.toLong(),if(status=="pending")null else i+100L,"fixture/model","fixture","Synthetic exchange","main_chat","t"+i,"u"+i)
            }
            val portrait=LocalPortraitStore(target).body("self_portrait")
            assertEquals(3,ArchiveV2Local.restore(m,stage,setOf("notebook"),app,target,false).counts.getValue("notebook").ready)
            assertTrue(store.archivePapers().isEmpty())
            ArchiveV2Local.restore(m,stage,setOf("notebook"),app,target,true)
            assertEquals(rows,store.archivePapers().sortedBy{it.seq})
            assertEquals("off",store.settings().mode);assertFalse(store.settings().inject)
            assertEquals(portrait,LocalPortraitStore(target).body("self_portrait"))
            assertEquals(3,ArchiveV2Local.restore(m,stage,setOf("notebook"),app,target,true).counts.getValue("notebook").existing)
        }finally{dir.deleteRecursively()}
    }
}
