package com.elementeracoast.app.core.local

import com.elementeracoast.app.core.model.RestFurniture
import com.elementeracoast.app.core.model.RestHomeMasterCatalog
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.ZipFile
import java.util.zip.CRC32

class RestRoomCrossArchiveTest {
    @Test fun originalWebRoomZipRestoresAndRendersHtml(){
        // Actual Web producer 272798cae4652b37279d62e300e6bad012d35cda,
        // CI48315894362/job148345053985. Gzip is transport only.
        val resource=requireNotNull(javaClass.getResourceAsStream("/r68-web-room.zip.gz.b64")).bufferedReader().use{it.readText()}
        val raw=GZIPInputStream(Base64.getDecoder().decode(resource.trim()).inputStream()).use{it.readBytes()}
        assertEquals(9459,raw.size)
        assertEquals("b9d9e040264982c36f04197e5f5c9f301d89f2004ef4fac2ef7a762595a4b24f",MessageDigest.getInstance("SHA-256").digest(raw).joinToString(""){"%02x".format(it)})
        val dir=Files.createTempDirectory("r69-web-room").toFile()
        try{
            val source=File(dir,"original.zip");source.writeBytes(raw)
            ZipFile(source).use{zip->
                val entries=zip.entries()
                var count=0
                while(entries.hasMoreElements()){
                    val e=entries.nextElement();val bytes=zip.getInputStream(e).use{it.readBytes()}
                    assertEquals(e.size,bytes.size.toLong());assertEquals(e.crc,CRC32().apply{update(bytes)}.value);count++
                }
                assertEquals(3,count)
            }
            val stage=ArchiveV2Stage(dir,"objects")
            val manifest=ArchiveV2ZipReader.stage(source,stage)
            val app="com.elementeracoast.app"
            assertEquals("backend",manifest.workspace);assertEquals(app,manifest.applicationId)
            val loaded=RestHomeMasterCatalog.load{path->requireNotNull(javaClass.getResourceAsStream("/rest-home/masters/"+path)).bufferedReader().use{it.readText()}}
            val catalog=loaded.catalog
            val rows=manifest.records.filter{it.module=="rest_furniture"}
            assertEquals(listOf("living","study"),rows.map{it.id}.sorted())
            val expected=rows.associate{r->
                val d=manifest.objects.single{it.objectSha256==r.recordObject}
                val envelope=Json.parseToJsonElement(stage.verify(d,d.size).readText()).jsonObject
                assertEquals(JsonPrimitive("rest_furniture"),envelope["kind"])
                r.id to RestFurniture.decode(catalog,envelope.getValue("data").toString())
            }
            val old=expected.getValue("living");val named=expected.getValue("study")
            assertNull(old.name);assertEquals("客厅",RestFurniture.displayName("living",old))
            assertEquals("Synthetic <study>",named.name)
            val target=MemoryLocalPersistence();val selection=setOf("rest_furniture")
            fun restore(confirm:Boolean)=ArchiveV2Local.restore(manifest,stage,selection,app,target,confirm,restCatalog=catalog)
            assertEquals(2,restore(false).counts.getValue("rest_furniture").ready)
            assertTrue(target.get(RestFurniture.key("living")).isEmpty());assertTrue(target.get(RestFurniture.key("study")).isEmpty())
            restore(true)
            for((id,value) in expected)assertEquals(value,RestFurniture.decode(catalog,target.get(RestFurniture.key(id))))
            assertEquals(2,restore(true).counts.getValue("rest_furniture").existing)
            val conflict=named.copy(name="Other room")
            target.put(RestFurniture.key("study"),RestFurniture.encode(catalog,conflict))
            assertTrue(runCatching{restore(true)}.isFailure)
            assertEquals(conflict,RestFurniture.decode(catalog,target.get(RestFurniture.key("study"))))
            assertEquals(old,RestFurniture.decode(catalog,target.get(RestFurniture.key("living"))))
            assertTrue(target.get(RestFurniture.key("bedroom")).isEmpty());assertNull(LocalRestJournal(target).archive())
            val output=java.io.ByteArrayOutputStream()
            com.elementeracoast.app.feature.wolf.OfflineV2HtmlArchive.write(source,output)
            val pages=mutableListOf<String>()
            java.util.zip.ZipInputStream(output.toByteArray().inputStream()).use{zip->
                while(true){val e=zip.nextEntry?:break;if(e.name.endsWith(".html"))pages.add(zip.readBytes().decodeToString());zip.closeEntry()}
            }
            assertTrue(pages.any{it.contains("Synthetic &lt;study&gt;")})
            assertTrue(pages.any{it.contains("客厅")})
        }finally{dir.deleteRecursively()}
    }
}
