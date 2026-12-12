package com.elementeracoast.app.feature.records

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import java.util.UUID
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.*

internal class RecordsStore(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("records-v1", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    fun sidebarVisible() = prefs.getBoolean("sidebar",true)
    fun setSidebarVisible(value:Boolean) { prefs.edit().putBoolean("sidebar",value).apply() }
    fun preferences() = prefs
    private val builtins:List<RecordTrack> by lazy { app.assets.open("records/daisy-catalog.json").bufferedReader().use{reader->
        json.parseToJsonElement(reader.readText()).jsonArray.map{v->
            val row=v.jsonObject
            json.decodeFromJsonElement(RecordTrack.serializer(),JsonObject(row+("uri" to JsonPrimitive("asset:///records/"+row.getValue("file").jsonPrimitive.content))))
        }
    } }
    fun tracks(): List<RecordTrack> {
        val saved=prefs.getString("tracks",null)?.let{json.decodeFromString<List<RecordTrack>>(it)}.orEmpty()
        return builtins.map{t->saved.find{it.id==t.id}?.copy(uri=t.uri,duration_ms=t.duration_ms)?:t}+saved.filter{t->builtins.none{it.id==t.id}}
    }
    fun addReview(id:String,body:String):RecordReview {
        val text=body.trim();require(text.isNotEmpty()&&text.length<=4000){"曲评需为1–4000字"}
        val rows=tracks();require(rows.any{it.id==id}){"曲目不存在"}
        val review=RecordReview(UUID.randomUUID().toString(),id,"owner",created_at=java.time.Instant.now().toString(),body=text)
        saveTracks(rows.map{if(it.id==id)it.copy(reviews=it.reviews+review)else it})
        return review
    }
    fun saveTracks(tracks: List<RecordTrack>) { check(prefs.edit().putString("tracks",json.encodeToString(tracks)).commit()) }
    fun importReference(uri: Uri): RecordTrack {
        app.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val name = app.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use { if(it.moveToFirst()) it.getString(0) else null } ?: "Audio"
        val track = RecordTrack(UUID.randomUUID().toString(),name.substringBeforeLast('.'),uri.toString())
        saveTracks(tracks()+track)
        return track
    }
    fun saveLyrics(id: String, text: String) {
        val lines=RecordsContract.parseLrc(text)
        saveTracks(tracks().map { if(it.id==id)it.copy(lyrics_kind=if(lines.isNotEmpty())"timed" else if(text.isBlank())"none" else "plain",lyrics=lines,lyrics_text=text) else it })
    }
    fun playlists(): List<RecordPlaylist> = prefs.getString("playlists",null)?.let{json.decodeFromString<List<RecordPlaylist>>(it)}.orEmpty()
    fun savePlaylist(id:String?, name:String, ids:List<String>):RecordPlaylist {
        val title=name.trim();require(title.isNotEmpty()&&title.length<=100){"歌单名称需为1–100字"}
        val old=playlists();require(id==null||old.any{it.id==id}){"歌单不存在"}
        val keys=ids.distinct();val known=tracks().map{it.id}.toSet();require(keys.all{it in known}){"歌单含有不存在的曲目"}
        val next=RecordPlaylist(id?:UUID.randomUUID().toString(),title,keys)
        check(prefs.edit().putString("playlists",json.encodeToString(old.filterNot{it.id==next.id}+next)).commit())
        return next
    }
    fun deletePlaylist(id:String) { check(prefs.edit().putString("playlists",json.encodeToString(playlists().filterNot{it.id==id})).commit()) }
    fun restoredQueue():List<RecordTrack> {
        val all=tracks();val ids=prefs.getString("queue",null)?.let{json.decodeFromString<List<String>>(it)}.orEmpty()
        return ids.mapNotNull{id->all.find{it.id==id}}.ifEmpty{all}
    }
    fun savePlayback(id:String,position:Long,queue:List<String>) {
        val keys=tracks().map{it.id}.toSet();if(id !in keys)return
        prefs.edit().putString("lastId",id).putLong("position",position.coerceAtLeast(0)).putString("queue",json.encodeToString(queue.filter{it in keys})).apply()
    }
    fun lastId() = prefs.getString("lastId",null)
    fun lastPosition() = prefs.getLong("position",0)
}
