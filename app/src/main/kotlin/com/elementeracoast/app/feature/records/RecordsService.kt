package com.elementeracoast.app.feature.records

import android.app.PendingIntent
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.elementeracoast.app.MainActivity

class RecordsService : MediaSessionService() {
    private var session: MediaSession? = null
    private lateinit var player: ExoPlayer
    private lateinit var store: RecordsStore
    private val handler = Handler(Looper.getMainLooper())
    private val persist = object : Runnable {
        override fun run() {
            store.savePosition(player.currentMediaItem?.mediaId, player.currentPosition)
            handler.postDelayed(this, 2000)
        }
    }
    override fun onCreate() {
        super.onCreate()
        store=RecordsStore(this)
        player=ExoPlayer.Builder(this).build().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),true)
            setHandleAudioBecomingNoisy(true)
            val tracks=store.tracks()
            val index=tracks.indexOfFirst{it.id==store.lastId()}
            if(index>=0) { setMediaItems(tracks.map(::recordItem),index,store.lastPosition()); prepare() }
        }
        val activity=PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session=MediaSession.Builder(this,player).setSessionActivity(activity).build()
        handler.post(persist)
    }
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session
    override fun onDestroy() {
        handler.removeCallbacks(persist)
        store.savePosition(player.currentMediaItem?.mediaId,player.currentPosition)
        session?.release(); session=null
        player.release()
        super.onDestroy()
    }
}
internal fun recordItem(t: RecordTrack): MediaItem = MediaItem.Builder().setMediaId(t.id).setUri(t.uri).setMediaMetadata(MediaMetadata.Builder().setTitle(t.title).build()).build()
