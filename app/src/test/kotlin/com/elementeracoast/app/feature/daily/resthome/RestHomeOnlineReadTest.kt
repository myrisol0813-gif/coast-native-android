package com.elementeracoast.app.feature.daily.resthome

import com.elementeracoast.app.core.auth.AuthSession
import com.elementeracoast.app.core.auth.MemoryAuthStore
import com.elementeracoast.app.core.local.MemoryLocalPersistence
import com.elementeracoast.app.core.model.RestHomeContract as Home
import com.elementeracoast.app.core.model.RestHomeEditor
import com.elementeracoast.app.core.model.RestHomeMasterCatalog
import com.elementeracoast.app.core.network.CoastApiClient
import com.elementeracoast.app.core.network.CoastApiConfig
import com.elementeracoast.app.core.network.CoastHttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.collect
import kotlinx.serialization.json.*
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class RestHomeOnlineReadTest {
    private lateinit var server:MockWebServer
    private lateinit var config:CoastApiConfig
    private lateinit var api:CoastApiClient
    private val loaded=RestHomeMasterCatalog.load{path->
        requireNotNull(javaClass.getResourceAsStream("/rest-home/masters/$path")).bufferedReader().use{it.readText()}
    }
    private val catalog=loaded.catalog
    private fun appearance(id:String,bodyId:String):Home.Appearance {
        val body=catalog.bodies.getValue(bodyId)
        return Home.Appearance(id,"Synthetic $id",bodyId,catalog.version,body.palettes.first(),body.variants.firstOrNull())
    }
    private val household=Home.initial(catalog,appearance("fixture-a","wolf"),appearance("fixture-b","cat")).copy(humanEnabled=true)

    @Before fun setup(){
        server=MockWebServer();server.start()
        config=CoastApiConfig(server.url("/").toString().trimEnd('/'))
        api=CoastApiClient(config,CoastHttpClient(config,MemoryAuthStore(AuthSession("__Host-coast_session=fixture-cookie",4_000_000_000L))).client)
    }
    @After fun teardown(){server.shutdown()}
    private fun online()=RestHomeHouseholds(catalog,null,api)
    private fun receipt(doc:Home.Household?)=buildJsonObject{
        put("ok",true);put("revision",doc?.revision?:0)
        put("household",doc?.let{Json.parseToJsonElement(Home.encode(catalog,it))}?:JsonNull)
    }
    private fun response(body:String,status:Int=200)=MockResponse().setResponseCode(status).setHeader("Content-Type","application/json").setBody(body)
    private fun request(method:String="GET"):okhttp3.mockwebserver.RecordedRequest{
        val request=requireNotNull(server.takeRequest(5,TimeUnit.SECONDS))
        assertEquals("/api/rest-home/appearance",request.path)
        assertEquals(method,request.method)
        assertEquals("__Host-coast_session=fixture-cookie",request.getHeader("Cookie"))
        return request
    }
    private fun noExtraRequest(){assertNull(server.takeRequest(100,TimeUnit.MILLISECONDS))}
    private fun scenes(state:RestHomeReadState,actors:Int){
        assertEquals(setOf("living","study","bedroom"),loaded.layouts.keys)
        for((room,layout) in loaded.layouts){
            val scene=Home.scene(catalog,room,layout,state.documentOrNull)
            val roomOnly=Home.scene(catalog,room,layout,null)
            assertTrue("approved furniture remains visible",roomOnly.layers.isNotEmpty())
            assertEquals(roomOnly.layers,scene.layers.filter{it.actor==null})
            assertEquals(actors,scene.layers.count{it.actor!=null})
            assertEquals(catalog.rooms.getValue(room).width,scene.width,0.0)
            assertEquals(catalog.rooms.getValue(room).height,scene.height,0.0)
        }
    }
    @Test fun foregroundGrantAfterActualHistorySaveAndChatHttpSend()=runBlocking{
        val store=MemoryLocalPersistence()
        val cache=com.elementeracoast.app.core.remote.RemoteCacheStore(store,strictReads=true)
        val cid="fixture-duration";val model="fixture-model"
        cache.putConversations(listOf(com.elementeracoast.app.core.remote.RemoteConversation(cid,"Fixture duration")))
        val repo=com.elementeracoast.app.feature.chat.DefaultChatRepository(api,cache)
        val activity=com.elementeracoast.app.core.model.ForegroundInputActivity()
        var history=com.elementeracoast.app.core.remote.RemoteHistory(conversationId=cid)
        var saves=0;var posts=0
        val firstPut=java.util.concurrent.CountDownLatch(1)
        val release=java.util.concurrent.CountDownLatch(1)
        val requests=java.util.Collections.synchronizedList(mutableListOf<JsonObject>())
        server.dispatcher=object:okhttp3.mockwebserver.Dispatcher(){
            override fun dispatch(request:okhttp3.mockwebserver.RecordedRequest):MockResponse{
                val raw=Json.parseToJsonElement(request.body.readUtf8()).jsonObject
                return when{
                    request.method=="PUT"&&request.path?.startsWith("/api/chat/history?")==true->{
                        saves++
                        if(saves==5){firstPut.countDown();check(release.await(10,TimeUnit.SECONDS))}
                        assertFalse(raw.toString().contains("foreground_input"))
                        response(buildJsonObject{put("ok",true);put("history",JsonObject(raw+("conversation_id" to JsonPrimitive(cid))))}.toString())
                    }
                    request.method=="POST"&&request.path=="/api/chat"->{
                        posts++;requests.add(raw)
                        MockResponse().setHeader("Content-Type","text/event-stream").setBody("event: delta\\ndata: {\"content\":\"fixture reply\"}\\n\\nevent: done\\ndata: {\"finish_reason\":\"stop\"}\\n\\n")
                    }
                    else->MockResponse().setResponseCode(400)
                }
            }
        }
        suspend fun send(n:Int,grant:(()->Int?)?):com.elementeracoast.app.core.remote.RemoteHistory{
            val tid="turn-"+n;val uid="user-"+n
            val turn=com.elementeracoast.app.core.remote.RemoteTurn(tid,user=com.elementeracoast.app.core.remote.RemoteUserBranch(variants=listOf(com.elementeracoast.app.core.remote.RemoteVariant(uid,"fixture "+n))))
            val saved=repo.persistHistory(cid,history.copy(turns=history.turns+turn))
            val source=saved.turns.single{it.id==tid}
            val duration=com.elementeracoast.app.core.model.claimForegroundInput(grant,source,cid,model,true)
            var result:com.elementeracoast.app.core.remote.RemoteHistory?=null
            repo.streamReply(cid,saved,tid,model,8,16000,"normal",1024,com.elementeracoast.app.core.model.CrossWindowRequest(),com.elementeracoast.app.core.remote.RemoteRealityContext(foregroundInput=duration)).collect{progress->
                if(progress is com.elementeracoast.app.feature.chat.ChatProgress.Completed)result=progress.history
            }
            return requireNotNull(result)
        }
        try{
            history=send(1,null)
            activity.observe(0);activity.observe(1500)
            history=send(2,activity.takeGrant())
            activity.observe(0);activity.observe(1500)
            val grant=activity.takeGrant()!!
            val pending=async(Dispatchers.IO){send(3,grant)}
            assertTrue(firstPut.await(10,TimeUnit.SECONDS))
            activity.reset();release.countDown()
            history=pending.await()
            assertEquals(6,saves);assertEquals(3,posts);assertEquals(9,server.requestCount)
            val inputs=requests.map{(it["reality_context"] as? JsonObject)?.get("foreground_input")}
            assertTrue(inputs[0]==null||inputs[0]==JsonNull)
            assertEquals(buildJsonObject{put("seconds",2);put("conversation_id",cid);put("turn_id","turn-2");put("user_variant_id","user-2");put("model",model)},inputs[1])
            assertTrue(inputs[2]==null||inputs[2]==JsonNull)
            assertEquals(3,history.turns.size)
            assertNull(grant())
            println("FOREGROUND_INPUT_NATIVE_HTTP_SEND_OK actual history PUT and chat SSE, revoked while save in flight, three normal sends")
        }finally{release.countDown()}
    }
    @Test fun confirmedOnlineEmptyDoesNotWriteAndPreservesThreeRooms()=runBlocking{
        server.enqueue(response(receipt(null).toString()))
        val state=RestHomeReadState.load{online().read()}
        assertEquals(RestHomeReadState.Ready(null),state)
        assertTrue(state.isConfirmedEmpty)
        scenes(state,0)
        assertEquals(0L,request().bodySize)
        noExtraRequest()
    }
    @Test fun confirmedExistingHouseholdUsesActualMastersAndBothRoles()=runBlocking{
        server.enqueue(response(receipt(household).toString()))
        val state=RestHomeReadState.load{online().read()}
        assertEquals(RestHomeReadState.Ready(household),state)
        assertFalse(state.isConfirmedEmpty)
        scenes(state,2)
        request();noExtraRequest()
    }
    @Test fun oldRouterAndOtherFailuresAreNotEmptyAndRetryRestoresSavedHousehold()=runBlocking{
        val cases=listOf(
            Triple(404,"""{"ok":false,"error":{"type":"not_found","message":"Not found."}}""",RestHomeReadState.Reason.NOT_FOUND),
            Triple(401,"""{"ok":false,"error":{"type":"unauthorized","message":"Synthetic session failure"}}""",RestHomeReadState.Reason.AUTH),
            Triple(403,"""{"ok":false,"error":{"type":"forbidden","message":"Synthetic refusal"}}""",RestHomeReadState.Reason.FORBIDDEN),
            Triple(503,"""{"ok":false,"error":{"type":"database_unavailable","message":"Synthetic unavailable"}}""",RestHomeReadState.Reason.SERVER),
            Triple(200,"<html>synthetic non-JSON response</html>",RestHomeReadState.Reason.RESPONSE),
            Triple(200,"""{"ok":false,"revision":0,"household":null}""",RestHomeReadState.Reason.RESPONSE),
            Triple(200,"""{"revision":0,"household":null}""",RestHomeReadState.Reason.RESPONSE),
            Triple(200,"""{"ok":true,"revision":"0","household":null}""",RestHomeReadState.Reason.RESPONSE),
            Triple(200,"""{"ok":true,"revision":1,"household":null}""",RestHomeReadState.Reason.RESPONSE),
            Triple(200,receipt(household).toMutableMap().let{it["revision"]=JsonPrimitive(2);JsonObject(it).toString()},RestHomeReadState.Reason.RESPONSE)
        )
        val store=online()
        for((code,body,reason) in cases){
            server.enqueue(response(body,code))
            val state=RestHomeReadState.load{store.read()}
            assertEquals(RestHomeReadState.Unavailable(reason),state)
            assertFalse(state.isConfirmedEmpty)
            scenes(state,0)
            request()
        }
        server.enqueue(response(receipt(household).toString()))
        val recovered=RestHomeReadState.load{store.read()}
        assertEquals(RestHomeReadState.Ready(household),recovered)
        scenes(recovered,2)
        request();noExtraRequest()
    }
    @Test fun cancelledReadDoesNotBecomeEmptyOrFailure()=runBlocking{
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val pending=async(Dispatchers.IO){RestHomeReadState.load{online().read()}}
        request()
        pending.cancel();pending.join()
        assertTrue(pending.isCancelled)
        noExtraRequest()
    }
    @Test fun localReadSaveReopenAndDiscardStayInLocalStorage()=runBlocking{
        val persistence=MemoryLocalPersistence()
        fun store()=RestHomeHouseholds(catalog,persistence,null)
        val empty=RestHomeReadState.load{store().read()}
        assertTrue(empty.isConfirmedEmpty);scenes(empty,0)
        assertEquals("",persistence.get(RestHomeHouseholds.KEY))
        val cancelled=RestHomeEditor(catalog,household,0)
        cancelled.edit(Home.Edit.Copy("fixture-a","cancelled","Synthetic cancelled"))
        cancelled.previewPose("sleep")
        assertEquals(household,cancelled.discard())
        assertEquals("",persistence.get(RestHomeHouseholds.KEY))
        val editor=RestHomeEditor(catalog,household,0)
        editor.edit(Home.Edit.Copy("fixture-a","saved","Synthetic saved"))
        editor.edit(Home.Edit.Bind("model","saved"))
        val saved=store().saveLocal(editor.baseRevision,editor.document)
        assertEquals(1,saved.revision)
        val reopened=RestHomeReadState.load{store().read()}
        assertEquals(RestHomeReadState.Ready(saved),reopened);scenes(reopened,2)
        assertTrue(runCatching{store().saveLocal(0,household)}.isFailure)
        assertEquals(saved,store().read())
        assertFalse(persistence.get(RestHomeHouseholds.KEY).contains("\"pose\""))
        noExtraRequest()
    }
    @Test fun onlineEditorOnlySavesExplicitlyAndRequiresAcknowledgedReceipt()=runBlocking{
        val failed=buildJsonObject{put("ok",false);put("revision",0);put("household",JsonNull)}
        var defaults=0
        assertTrue(runCatching{RestHomeEditor.fromResponse(catalog,failed){defaults++;household}}.isFailure)
        assertEquals(0,defaults)
        val cancelled=RestHomeEditor.fromResponse(catalog,receipt(null)){household}
        cancelled.edit(Home.Edit.Copy("fixture-a","cancelled","Synthetic cancelled"))
        assertEquals(household,cancelled.discard());noExtraRequest()
        val editor=RestHomeEditor.fromResponse(catalog,receipt(null)){household}
        editor.edit(Home.Edit.Copy("fixture-a","saved","Synthetic saved"))
        editor.edit(Home.Edit.Bind("model","saved"))
        editor.previewPose("sleep")
        val expected=editor.document.copy(revision=1)
        server.enqueue(response(receipt(expected).toString()))
        assertEquals(expected,editor.commit(api))
        val sent=request("PUT")
        assertEquals(config.origin,sent.getHeader("Origin"))
        val body=Json.parseToJsonElement(sent.body.readUtf8()).jsonObject
        assertEquals(setOf("expected_revision","household"),body.keys)
        assertEquals(0,body.getValue("expected_revision").jsonPrimitive.int)
        assertFalse(body.getValue("household").jsonObject.containsKey("pose"))
        server.enqueue(response(receipt(expected).toString()))
        val reopened=RestHomeReadState.load{online().read()}
        assertEquals(RestHomeReadState.Ready(expected),reopened);request();scenes(reopened,2)
        val unconfirmed=JsonObject(receipt(expected)+("ok" to JsonPrimitive(false)))
        assertTrue(runCatching{editor.verifiedSaved(unconfirmed)}.isFailure)
        noExtraRequest()
    }
}
