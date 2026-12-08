package com.elementeracoast.app.core.model

import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test
import com.elementeracoast.app.core.model.RestHomeContract as Home

class RestHomeContractTest {
    private val catalog=Home.Catalog("synthetic-v1",
        mapOf("body-a" to Home.Body(setOf("plain","shade"),slots=setOf("ink"),neck=true),"body-b" to Home.Body(setOf("plain"),setOf("pattern-a","pattern-b"))),
        mapOf("object-a" to Home.Furniture(20.0,30.0,true,listOf(Home.Anchor("seat",4.0,9.0))),"object-b" to Home.Furniture(5.0,6.0)),
        mapOf("room-a" to Home.Room(100.0,80.0),"room-b" to Home.Room(120.0,90.0)))
    private fun appearance(id:String,body:String="body-a")=Home.Appearance(id,"Synthetic "+id,body,catalog.version,"plain",if(body=="body-b")"pattern-a" else null)
    @Test fun stableRolesLibraryCopyBindDeleteAndStaleProtection(){
        val initial=Home.initial(catalog,appearance("one"),appearance("two","body-b"))
        assertEquals(setOf("model","human"),initial.bindings.keys);assertFalse(initial.humanEnabled)
        val changed=Home.apply(catalog,initial,1,Home.Edit.Put(appearance("one","body-b")))
        assertEquals(initial.bindings,changed.bindings);assertEquals(initial.appearances[1],changed.appearances[1]);assertEquals("body-b",changed.appearances[0].bodyId)
        val copied=Home.apply(catalog,changed,2,Home.Edit.Copy("one","three","Synthetic copy"))
        val bound=Home.apply(catalog,copied,3,Home.Edit.Bind("human","three"))
        val enabled=Home.apply(catalog,bound,4,Home.Edit.HumanEnabled(true))
        assertEquals(mapOf("model" to "one","human" to "three"),enabled.bindings)
        assertTrue(enabled.humanEnabled);assertEquals(3,enabled.appearances.size)
        assertTrue(runCatching{Home.apply(catalog,enabled,5,Home.Edit.Delete("one"))}.isFailure)
        assertTrue(runCatching{Home.apply(catalog,enabled,4,Home.Edit.HumanEnabled(false))}.isFailure)
        val deleted=Home.apply(catalog,enabled,5,Home.Edit.Delete("one",mapOf("model" to "two")))
        assertEquals(mapOf("model" to "two","human" to "three"),deleted.bindings)
        val encoded=Json.encodeToString(Home.Household.serializer(),deleted)
        assertEquals(deleted,Home.validate(catalog,Json.decodeFromString(Home.Household.serializer(),encoded)))
        assertFalse(encoded.contains("cycle"));assertFalse(encoded.contains("event"));assertFalse(encoded.contains("conversation"))
        assertTrue(runCatching{Home.validate(catalog,appearance("one").copy(assetVersion="obsolete"))}.isFailure)
        assertTrue(runCatching{Home.validate(catalog,appearance("one").copy(palette="missing"))}.isFailure)
        assertTrue(runCatching{Home.validate(catalog,appearance("one","body-b").copy(variant=null))}.isFailure)
        assertTrue(runCatching{Home.validate(catalog,appearance("one").copy(colors=mapOf("ink" to "url(fake)")))}.isFailure)
    }
    @Test fun layoutUsesIndependentInstancesAndExactAnchors(){
        val a=Home.Instance("instance-a","object-a",catalog.version,10.0,20.0,2.0,true,true)
        val b=Home.Instance("instance-b","object-a",catalog.version,1.0,2.0,1.0,false,true)
        val c=Home.Instance("instance-c","object-b",catalog.version,0.0,0.0,visible=false)
        val scene=Home.scene(catalog,"room-a",listOf(a,b,c))
        assertEquals(listOf("back","front","back","front"),scene.layers.map{it.part})
        assertEquals(listOf("instance-a","instance-a","instance-b","instance-b"),scene.layers.map{it.instance.id})
        assertEquals(40.0,scene.layers.first().width,0.0);assertEquals(60.0,scene.layers.first().height,0.0)
        assertEquals(Home.WorldAnchor("seat",42.0,38.0),scene.layers.first().anchors.single())
        assertEquals(Home.WorldAnchor("seat",5.0,11.0),scene.layers.last().anchors.single())
        assertEquals(120.0,Home.scene(catalog,"room-b",listOf(a)).width,0.0)
        assertTrue(runCatching{Home.scene(catalog,"room-a",listOf(a,a))}.isFailure)
        assertTrue(runCatching{Home.scene(catalog,"room-a",listOf(a.copy(assetVersion="obsolete")))}.isFailure)
        assertTrue(runCatching{Home.scene(catalog,"room-a",listOf(a.copy(scale=Double.NaN)))}.isFailure)
        assertTrue(runCatching{Home.scene(catalog,"room-a",listOf(a.copy(assetId="missing")))}.isFailure)
    }
}
