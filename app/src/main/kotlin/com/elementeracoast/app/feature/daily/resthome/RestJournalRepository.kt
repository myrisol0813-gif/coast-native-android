package com.elementeracoast.app.feature.daily.resthome

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.elementeracoast.app.core.auth.AndroidKeystoreAuthStore
import com.elementeracoast.app.core.local.*
import com.elementeracoast.app.core.model.ChatSearchHit
import com.elementeracoast.app.core.network.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import java.time.Instant

/** Online workspace uses the owner API, local workspace uses its own durable journal. */
internal class RestJournalRepository(private val local:LocalPersistence?,private val api:CoastApiClient?,private val master:()->com.elementeracoast.app.core.model.RestHomeMasterCatalog.Loaded?={null}){
    suspend fun state(cid:String="",model:String="",room:String="")=withContext(Dispatchers.IO){
        val scoped=cid.isNotBlank()&&model.isNotBlank()&&room.isNotBlank()
        local?.readConsistent{val j=LocalRestJournal(it,master());if(scoped)j.settings(cid,model,room)else j.settings()}?:if(scoped)requireNotNull(api).getRestJournal("",mapOf("conversation_id" to cid,"model" to model,"room" to room))else requireNotNull(api).getRestJournal()
    }
    suspend fun save(expected:Int,v:LocalRestJournal.Settings)=withContext(Dispatchers.IO){
        local?.let{LocalRestJournal(it,master()).saveSettings(expected,v)}?:requireNotNull(api).putRestJournalSettings(expected,LocalRestJournal.json.encodeToJsonElement(LocalRestJournal.Settings.serializer(),v).jsonObject)
    }
    suspend fun notes(kind:String,q:String,cursor:Long?,limit:Int,cycle:String?=null)=withContext(Dispatchers.IO){
        val args=buildJsonObject{put("kind",kind);if(q.isNotBlank())put("query",q);cursor?.let{put("cursor",it)};put("limit",limit);cycle?.let{put("cycle_id",it)}}
        local?.readConsistent{LocalRestJournal(it).notes(args)}?:requireNotNull(api).getRestJournal("/notes",args.mapValues{it.value.jsonPrimitive.content})
    }
    suspend fun evidence(id:String):JsonObject?=withContext(Dispatchers.IO){
        val args=buildJsonObject{put("note_id",id);put("limit",1)}
        val response=local?.readConsistent{LocalRestJournal(it).notes(args)}?:requireNotNull(api).getRestJournal("/notes",mapOf("note_id" to id,"limit" to "1"))
        require(response["ok"]?.jsonPrimitive?.booleanOrNull==true)
        response.getValue("items").jsonArray.singleOrNull()?.jsonObject?.takeIf{it["id"]?.jsonPrimitive?.content==id}
    }
    suspend fun cycles(cursor:Long?=null)=withContext(Dispatchers.IO){
        local?.readConsistent{LocalRestJournal(it).cycles(cursor)}?:requireNotNull(api).getRestJournal("/cycles",buildMap{put("limit","20");cursor?.let{put("cursor",it.toString())}})
    }
    suspend fun events(cid:String,cycle:String?,model:String)=withContext(Dispatchers.IO){
        local?.readConsistent{LocalRestJournal(it).events(cid,cycle,model)}?:requireNotNull(api).getRestJournal("/events",buildMap{put("conversation_id",cid);cycle?.let{put("cycle_id",it)};put("model",model);put("limit","20")})
    }
    suspend fun addEvent(event:JsonObject)=withContext(Dispatchers.IO){
        local?.let{LocalRestJournal(it).addEvent(event)}?:requireNotNull(api).postRestJournalEvent(event)
    }
    companion object{
        fun production(context:Context):RestJournalRepository{
            val app=context.applicationContext;val config=CoastApiConfig.production()
            return if(config.localTransport!=null){val store=NativeWorkspace.persistence(app);RestJournalRepository(store,null){NativeWorkspace.masterFor(store)}}
                else RestJournalRepository(null,CoastApiClient(config,CoastHttpClient(config,AndroidKeystoreAuthStore(app)).client))
        }
    }
}
