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
}