package com.elementeracoast.app.feature.chatgpt

import com.elementeracoast.app.core.remote.RemoteDeskSlip
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class NativeRecordReceiptTest {
    @Test fun toolPreviewRetainsSentSnapshotAndUnknownFields(){
        fun receipt(time:Int,name:String)=Json.decodeFromJsonElement(RemoteDeskSlip.serializer(),buildJsonObject{
            put("reality_context",buildJsonObject{put("context","position "+time)})
            put("future_field",time)
            put("workbench",buildJsonObject{
                put("tool_results",buildJsonArray{add(buildJsonObject{put("name",name);put("delivered",true);put("content","observed")})})
            })
        })
        val before=receipt(100,"records_read")
        val result=mergeToolReceipt(before,receipt(200,"records_control"),true)
        assertEquals(listOf("records_read","records_control"),result.workbench.toolResults.map{it.name})
        val raw=Json.encodeToJsonElement(RemoteDeskSlip.serializer(),result).jsonObject
        assertEquals(100,raw.getValue("future_field").jsonPrimitive.int)
        assertEquals("position 100",raw.getValue("reality_context").jsonObject.getValue("context").jsonPrimitive.content)
        assertEquals(2,raw.getValue("workbench").jsonObject.getValue("tool_results").jsonArray.size)
    }
}
