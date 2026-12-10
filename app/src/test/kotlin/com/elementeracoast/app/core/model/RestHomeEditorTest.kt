package com.elementeracoast.app.core.model
import com.elementeracoast.app.core.model.RestHomeContract as Home
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
class RestHomeEditorTest{
    private val cat=Home.Catalog("synthetic-v1",mapOf("body" to Home.Body(setOf("plain"),slots=setOf("ink"),neck=true)),emptyMap(),emptyMap())
    private val a=Home.Appearance("one","Synthetic one","body",cat.version,"plain")
    private val b=a.copy(id="two",name="Synthetic two")
    private val start=Home.initial(cat,a,b)
    @Test fun editingAndPoseDoNotChangeServerBaseline(){
        val e=RestHomeEditor.fromResponse(cat,buildJsonObject{put("ok",true);put("revision",0);put("household",JsonNull)}){start}
        e.previewPose("sleep");assertEquals(start,e.document)
        e.edit(Home.Edit.Copy("one","three","Synthetic three"))
        e.edit(Home.Edit.Bind("model","three"));assertEquals(0,e.baseRevision)
        assertEquals(mapOf("model" to "three","human" to "two"),e.document.bindings)
        assertTrue(runCatching{e.edit(Home.Edit.Delete("three"))}.isFailure)
        e.edit(Home.Edit.Delete("one"));e.undo();assertTrue(e.document.appearances.any{it.id=="one"})
        assertEquals(start,e.discard())
        assertFalse(e.payload().containsKey("pose"))
        val saved=e.document.copy(revision=1)
        val response=buildJsonObject{put("ok",true);put("revision",1);put("household",Json.parseToJsonElement(Home.encode(cat,saved)))}
        assertEquals(saved,e.verifiedSaved(response))
        assertTrue(runCatching{e.verifiedSaved(buildJsonObject{put("ok",true);put("revision",2);put("household",response.getValue("household"))})}.isFailure)
        val reopened=RestHomeEditor.fromResponse(cat,response){error("must not replace stored identity")}
        assertEquals(saved,reopened.document);assertEquals(1,reopened.baseRevision)
    }
}
