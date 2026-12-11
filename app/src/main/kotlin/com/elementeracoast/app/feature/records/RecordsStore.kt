package com.elementeracoast.app.feature.records

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import java.util.UUID
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

internal class RecordsStore(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("records-v1", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    fun sidebarVisible() = prefs.getBoolean("sidebar",true)
    fun setSidebarVisible(value:Boolean) { prefs.edit().putBoolean("sidebar",value).apply() }
    fun preferences() = prefs
    fun tracks(): List<RecordTrack> = prefs.getString("tracks", null)?.let { json.decodeFromString<List<RecordTrack>>(it) } ?: emptyList()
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
    fun lastId() = prefs.getString("lastId",null)
    fun lastPosition() = prefs.getLong("position",0)
    fun savePosition(id: String?, position: Long) { prefs.edit().putString("lastId",id).putLong("position",position).apply() }
}
