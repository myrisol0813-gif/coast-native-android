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
}