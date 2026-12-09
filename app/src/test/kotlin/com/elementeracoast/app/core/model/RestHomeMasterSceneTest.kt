package com.elementeracoast.app.core.model

import org.junit.Assert.*
import org.junit.Test
import java.security.MessageDigest

class RestHomeMasterSceneTest {
    private fun resource(path:String)=requireNotNull(javaClass.getResourceAsStream("/rest-home/masters/$path")).use{it.readBytes()}
    private fun load()=RestHomeMasterCatalog.load{resource(it).decodeToString()}
    @Test fun verifiedMasterMetadata(){
        val hashes=mapOf(
            "creatures/index.json" to "d454617a6d316e33217a698278b8749d6af4a191",
            "creatures/appearance.json" to "b3c77822c9b6422427fade761fb56017a579074b",
            "rooms/living.json" to "9b36ab8ec21f8f4b4eb3a179cb549193a94ac33f",
            "rooms/study.json" to "90256ea098114bd37e40ebc3ecd0e02663c1b18e",
            "rooms/bedroom.json" to "154e077e0f42286450a0b74de0ed49deeaff278c",
            "extras/afternoon.json" to "6376bf55fda4f69da0d5818841953ec5198e96ce",
            "extras/stationery.json" to "dbf030e129643cf168cf2374ee5398f6fe875a80",
            "props/mounts.json" to "80e840028d2dd7dee1fa04bb9ed1d716fd2f522d"
        )
        for((path,sha) in hashes){
            val bytes=resource(path)
            val digest=MessageDigest.getInstance("SHA-1")
            digest.update("blob ${bytes.size}\u0000".encodeToByteArray())
            assertEquals(path,sha,digest.digest(bytes).joinToString(""){"%02x".format(it)})
        }
        val reads=mutableMapOf<String,Int>()
        val loaded=RestHomeMasterCatalog.load{path->
            reads[path]=(reads[path]?:0)+1
            resource(path).decodeToString()
        }
        assertEquals(hashes.keys.associateWith{1},reads)
        assertEquals(hashes.keys,loaded.documents.keys)
        for(path in hashes.keys)assertEquals(kotlinx.serialization.json.Json.parseToJsonElement(resource(path).decodeToString()),loaded.documents.getValue(path))
        assertEquals(16,loaded.catalog.bodies.size);assertEquals(55,loaded.catalog.furniture.size)
        assertEquals(setOf("living","study","bedroom"),loaded.layouts.keys)
    }
    @Test fun invalidOrMissingCatalogDocumentCannotBecomeReusable(){
        for(bad in listOf("rooms/study.json","creatures/appearance.json","extras/stationery.json","props/mounts.json")){
            val original=resource(bad).decodeToString()
            val obj=kotlinx.serialization.json.Json.parseToJsonElement(original) as kotlinx.serialization.json.JsonObject
            val wrongVersion=kotlinx.serialization.json.JsonObject(obj+("version" to kotlinx.serialization.json.JsonPrimitive(2))).toString()
            for(replacement in listOf(wrongVersion,"{")){
                val failure=runCatching{RestHomeMasterCatalog.load{if(it==bad)replacement else resource(it).decodeToString()}}
                assertTrue("must reject invalid document: "+bad,failure.isFailure)
            }
            assertTrue(runCatching{RestHomeMasterCatalog.load{if(it==bad)error("missing master") else resource(it).decodeToString()}}.isFailure)
        }
        assertEquals(8,load().documents.size)
    }
    @Test fun savedBindingsUseIndependentCanonicalSlotsAndOcclusion(){
        val (catalog,layouts)=load()
        val a=RestHomeContract.Appearance("a","Model","penguin",catalog.version,"black","rockhopper",neck="scarf")
        val b=RestHomeContract.Appearance("b","Human","cat",catalog.version,catalog.bodies.getValue("cat").palettes.first())
        val doc=RestHomeContract.initial(catalog,a,b).copy(humanEnabled=true)
        val expected=mapOf(
            "living" to listOf("living-nest" to "nest","living-sofa" to "seat"),
            "study" to listOf("study-chair" to "seat","study-cushion" to "rest"),
            "bedroom" to listOf("bedroom-bed" to "sleep-left","bedroom-bed" to "sleep-right")
        )
        for((room,layout) in layouts){
            val scene=RestHomeContract.scene(catalog,room,layout,doc)
            val actors=scene.layers.filter{it.actor!=null}.associateBy{it.actor!!.role}
            assertEquals(setOf("model","human"),actors.keys)
            for((role,slot) in listOf("model","human").zip(expected.getValue(room))){
                val layer=actors.getValue(role);val actor=layer.actor!!
                assertEquals(slot.first,layer.instance.assetId);assertEquals(slot.second,actor.anchorId)
                assertEquals("actor:$role",actor.id);assertEquals(doc.bindings[role],actor.appearance.id)
                val back=scene.layers.first{it.instance.id==layer.instance.id&&it.part!="actor"}
                val anchor=back.anchors.single{it.id==actor.anchorId}
                assertEquals(anchor.action,actor.pose)
                assertEquals(118.0*anchor.scale*layer.instance.scale,layer.height,1e-8)
                val body=catalog.bodies.getValue(actor.appearance.bodyId)
                assertEquals(layer.height*body.viewWidth!!/body.viewHeight!!,layer.width,1e-8)
                assertEquals(anchor.x-layer.width/2,actor.x,1e-8)
                assertEquals(anchor.y-layer.height*.84,actor.y,1e-8)
                assertTrue(scene.layers.indexOf(back)<scene.layers.indexOf(layer))
                scene.layers.firstOrNull{it.instance.id==layer.instance.id&&it.part=="front"}?.let{assertTrue(scene.layers.indexOf(layer)<scene.layers.indexOf(it))}
            }
            assertEquals(1,RestHomeContract.scene(catalog,room,layout,doc.copy(humanEnabled=false)).layers.count{it.actor!=null})
            assertFalse(RestHomeContract.scene(catalog,room,layout).layers.any{it.actor!=null})
            val rebound=RestHomeContract.apply(catalog,doc,doc.revision,RestHomeContract.Edit.Bind("model","b"))
            val changed=RestHomeContract.scene(catalog,room,layout,rebound).layers.filter{it.actor!=null}.associateBy{it.actor!!.role}
            assertEquals("actor:model",changed.getValue("model").actor!!.id)
            assertEquals(actors.getValue("model").actor!!.anchorId,changed.getValue("model").actor!!.anchorId)
            assertEquals(actors.getValue("human"),changed.getValue("human"))
        }
        assertEquals(doc,RestHomeContract.validate(catalog,doc))
    }
}
