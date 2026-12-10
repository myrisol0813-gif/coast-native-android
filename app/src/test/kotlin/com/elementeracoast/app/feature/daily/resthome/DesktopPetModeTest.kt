package com.elementeracoast.app.feature.daily.resthome
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
class DesktopPetModeTest{
    private fun state(s:String)=Json.parseToJsonElement(s).jsonObject
    @Test fun onlyConfirmedCycleControlsPresentation(){
        assertEquals("pet",desktopPetMode(state("""{"ok":true,"settings":{"rest_enabled":false},"active_cycle":null}""")))
        assertEquals("door",desktopPetMode(state("""{"ok":true,"settings":{"rest_enabled":true},"active_cycle":{"id":"real"}}""")))
        assertNull(desktopPetMode(state("""{"ok":true,"settings":{"rest_enabled":false},"active_cycle":{"id":"real"}}""")))
        assertNull(desktopPetMode(state("""{"ok":true,"settings":{"rest_enabled":true}}""")))
        assertNull(desktopPetMode(state("""{"ok":false,"settings":{"rest_enabled":true},"active_cycle":null}""")))
    }
    @org.junit.Test fun dragClampsBothAxesWithinReservedLane(){
        org.junit.Assert.assertEquals(0f,desktopPetDragPosition(.5f,-50f,40f),0f)
        org.junit.Assert.assertEquals(1f,desktopPetDragPosition(.5f,50f,40f),0f)
        org.junit.Assert.assertEquals(.75f,desktopPetDragPosition(.5f,10f,40f),0f)
        org.junit.Assert.assertEquals(.5f,desktopPetDragPosition(.5f,100f,0f),0f)
    }
    @org.junit.Test fun foregroundInputOnlyCountsAdjacentIntervalsAndConsumesOnce(){
        val activity=com.elementeracoast.app.core.model.ForegroundInputActivity()
        activity.observe(0);activity.observe(1000);activity.observe(8000);activity.observe(9500)
        org.junit.Assert.assertEquals(3,activity.take());org.junit.Assert.assertNull(activity.take())
        activity.observe(0);activity.observe(1000);activity.reset();activity.observe(1500)
        org.junit.Assert.assertNull(activity.take())
    }
    @Test fun ownerAnchorDoesNotMoveModel(){
        val loaded=com.elementeracoast.app.core.model.RestHomeMasterCatalog.load{path->requireNotNull(javaClass.getResourceAsStream("/rest-home/masters/$path")).bufferedReader().use{it.readText()}}
        val c=loaded.catalog;val layout=loaded.layouts.getValue("bedroom");val contract=com.elementeracoast.app.core.model.RestHomeContract
        val a=com.elementeracoast.app.core.model.RestHomeContract.Appearance("a","Model","penguin",c.version,"black","rockhopper",neck="scarf")
        val b=com.elementeracoast.app.core.model.RestHomeContract.Appearance("b","Human","cat",c.version,c.bodies.getValue("cat").palettes.first())
        val doc=contract.initial(c,a,b).copy(humanEnabled=true)
        val before=contract.scene(c,"bedroom",layout,doc).layers.filter{it.actor!=null}.associateBy{it.actor!!.role}
        val occupied=before.getValue("model");val human=before.getValue("human")
        val free=layout.filter{it.visible}.flatMap{i->c.furniture.getValue(i.assetId).anchors.map{i.id to it.id}}.first{it!=(occupied.instance.id to occupied.actor!!.anchorId)&&it!=(human.instance.id to human.actor!!.anchorId)}
        val after=contract.scene(c,"bedroom",layout,doc,free).layers.filter{it.actor!=null}.associateBy{it.actor!!.role}
        assertEquals(occupied,after.getValue("model"));assertEquals(free,after.getValue("human").let{it.instance.id to it.actor!!.anchorId})
        assertEquals(before,contract.scene(c,"bedroom",layout,doc,occupied.instance.id to occupied.actor!!.anchorId).layers.filter{it.actor!=null}.associateBy{it.actor!!.role})
        val activity=com.elementeracoast.app.core.model.ForegroundInputActivity()
        activity.observe(0);activity.observe(1500);val grant=activity.takeGrant()!!;activity.reset();assertNull(grant())
        activity.observe(0);activity.observe(1500);val accepted=activity.takeGrant()!!;assertEquals(2,accepted());assertNull(accepted())
    }
}
