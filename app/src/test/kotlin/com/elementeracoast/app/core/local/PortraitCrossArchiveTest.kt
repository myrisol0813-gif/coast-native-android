package com.elementeracoast.app.core.local

import com.elementeracoast.app.core.remote.RemoteGlobalExcerptConfirmRequest
import kotlinx.serialization.json.*
import java.io.File
import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.util.Base64
import org.junit.Assert.*
import org.junit.Test

/** Actual Web collector output from isolated synthetic D1 fixture, then actual Native V2 restore/export. */
class PortraitCrossArchiveTest {
    private val app="com.elementeracoast.app"
    private val module="self_portrait"
    @Test fun webArchiveRestoresThenNativeExportsForWeb() {
        val dir=Files.createTempDirectory("synthetic-portrait-cross").toFile()
        try {
            val input=File(dir,"web.zip")
            val encoded=requireNotNull(javaClass.getResourceAsStream("/synthetic-web-portrait.zip.b64")).bufferedReader().use{it.readText().trim()}
            input.writeBytes(Base64.getDecoder().decode(encoded))
            val stage=ArchiveV2Stage(dir,"web-stage")
            val manifest=ArchiveV2ZipReader.stage(input,stage)
            assertEquals("backend",manifest.workspace)
            assertEquals(4,manifest.records.size)
            assertTrue(manifest.records.all{it.module==module&&it.mediaObjects.isEmpty()&&it.dependencies.isEmpty()})
            val rows=ArchiveV2Knowledge.read(manifest,stage,setOf(module),app)
            val expected=LocalPortraitStore.normalize(module,LocalPortraitStore.Document(rows.single{it.kind==module}.data,
                rows.filter{it.kind==module+"_candidates"}.map{it.data}.sortedBy{it.getValue("id").jsonPrimitive.content},
                rows.filter{it.kind==module+"_revisions"}.map{it.data}.sortedBy{it.getValue("revision").jsonPrimitive.int}))
            val store=MemoryLocalPersistence()
            assertEquals(4,ArchiveV2Local.restore(manifest,stage,setOf(module),app,store,false).counts.getValue(module).ready)
            assertNull(LocalPortraitStore(store).read(module))
            ArchiveV2Local.restore(manifest,stage,setOf(module),app,store,true)
            val p=LocalPortraitStore(store)
            assertEquals(expected,p.read(module))
            assertEquals(4,ArchiveV2Local.restore(manifest,stage,setOf(module),app,store,true).counts.getValue(module).existing)
            val legacy=expected.candidates.single{it["base_revision"]==JsonNull}
            val next=expected.candidates.single{it.getValue("proposed_body").jsonPrimitive.content=="SYNTHETIC NEXT"}
            val request=RemoteGlobalExcerptConfirmRequest("confirm",null,"user")
            assertTrue(runCatching{p.confirm(module,legacy.getValue("id").jsonPrimitive.content,request)}.isFailure)
            p.confirm(module,next.getValue("id").jsonPrimitive.content,request)
            assertEquals("SYNTHETIC NEXT",p.body(module))
            assertEquals(3,p.read(module)!!.root.getValue("revision").jsonPrimitive.int)
            assertEquals("synthetic-web",p.read(module)!!.revisions.last().getValue("source_model").jsonPrimitive.content)
            assertTrue(runCatching{ArchiveV2Local.restore(manifest,stage,setOf(module),app,store,true)}.isFailure)
            // Actual legacy-shaped ZIP: omit only new fields in synthetic objects, preserve identities.
            val legacyFile=File(dir,"legacy.zip")
            val legacyObjects=mutableListOf<ArchiveV2Object>()
            val legacyRecords=mutableListOf<ArchiveV2Record>()
            ArchiveV2ZipWriter(legacyFile.outputStream()).use{writer->
                for(row in rows){
                    val data=when(row.kind){module+"_candidates"->JsonObject(row.data-"base_revision");module+"_revisions"->JsonObject(row.data-"source_model");else->row.data}
                    val raw=buildJsonObject{put("kind",row.kind);put("data",data)}.toString().encodeToByteArray()
                    val hashes=listOf(ArchiveV2Chunks.digest(raw))
                    val descriptor=ArchiveV2Object(raw.size.toLong(),hashes,ArchiveV2Chunks.fingerprint(raw.size.toLong(),hashes))
                    writer.objectEntry(descriptor,ByteArrayInputStream(raw))
                    legacyObjects.add(descriptor)
                    legacyRecords.add(manifest.records.single{it.id==row.id}.copy(recordObject=descriptor.objectSha256))
                }
                writer.finish(manifest.copy(records=legacyRecords,objects=legacyObjects))
            }
            val legacyStage=ArchiveV2Stage(dir,"legacy-stage")
            val oldManifest=ArchiveV2ZipReader.stage(legacyFile,legacyStage)
            val oldStore=MemoryLocalPersistence()
            ArchiveV2Local.restore(oldManifest,legacyStage,setOf(module),app,oldStore,true)
            val old=LocalPortraitStore(oldStore).read(module)!!
            assertEquals(expected.root,old.root)
            assertTrue(old.candidates.all{it["base_revision"]==JsonNull})
            assertTrue(old.revisions.all{it["source_model"]==JsonPrimitive("")})
            // Continue on Native and export the real local ZIP, not a recreated Web archive.
            p.propose(module,"SYNTHETIC NATIVE NEXT","rewrite","fixture","synthetic-window","synthetic-native-turn","synthetic-native",expectedRevision=3)
            val output=File(dir,"native.zip")
            val localManifest=ArchiveV2Local.export(store,app,output)
            assertEquals("local",localManifest.workspace)
            assertTrue(localManifest.records.all{it.module in setOf(module,"chat_layout")&&it.mediaObjects.isEmpty()})
            val nativeStage=ArchiveV2Stage(dir,"native-stage")
            assertEquals(localManifest,ArchiveV2ZipReader.stage(output,nativeStage))
            val roundtrip=MemoryLocalPersistence()
            ArchiveV2Local.restore(localManifest,nativeStage,setOf(module),app,roundtrip,true)
            assertEquals(p.read(module)!!.copy(candidates=p.read(module)!!.candidates.sortedBy{it.getValue("id").jsonPrimitive.content}),LocalPortraitStore(roundtrip).read(module))
            System.getenv("COAST_SYNTHETIC_ZIP_OUT")?.let{path->File(path).writeBytes(output.readBytes())}
        } finally {dir.deleteRecursively()}
    }
}
