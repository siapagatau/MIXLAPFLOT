package com.kendang.realpads

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

// Pemutar YOUTUBE di latar belakang (seperti pemutar musik lain).
// Saat app ditinggalkan (Home / app lain) dan mode YOUTUBE sedang nyala, service foreground ini dijalankan:
//   - menjaga proses tetap hidup supaya WebView YouTube terus memutar suara (tidak berhenti),
//   - menampilkan notifikasi media (judul video, tombol Putar/Jeda dan Tutup) + MediaSession (tombol headset / layar kunci).
// Begitu app dibuka lagi, service dihentikan dan notifikasinya hilang. Tidak menyentuh jalur audio mic / native sama sekali.
class YtPlaybackService : Service() {

    companion object {
        private const val CHANNEL_ID = "yt_playback_channel"
        private const val NOTIF_ID = 1003
        const val ACTION_TOGGLE = "com.kendang.realpads.action.YT_TOGGLE"
        const val ACTION_CLOSE = "com.kendang.realpads.action.YT_CLOSE"

        @Volatile private var instance: YtPlaybackService? = null
        private val main = Handler(Looper.getMainLooper())

        val running: Boolean get() = instance != null

        fun start(context: Context) {
            if (instance != null) return
            runCatching {
                ContextCompat.startForegroundService(context.applicationContext, Intent(context.applicationContext, YtPlaybackService::class.java))
            }
        }

        fun stop(context: Context) {
            context.applicationContext.stopService(Intent(context.applicationContext, YtPlaybackService::class.java))
        }

        /** Judul / status putar berubah -> perbarui notifikasi (aman dipanggil dari thread mana pun). */
        fun notifyChanged() {
            if (instance == null) return
            main.post { instance?.refresh() }
        }
    }

    private var session: MediaSession? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Pemutar YouTube", NotificationManager.IMPORTANCE_LOW))
        session = MediaSession(this, "MixjosYoutube").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() { YtWeb.play() }
                override fun onPause() { YtWeb.pause() }
                override fun onSeekTo(pos: Long) { YtWeb.seekTo(pos / 1000.0); refresh() }
                override fun onStop() { closeAll() }
            })
            isActive = true
        }
        ServiceCompat.startForeground(this, NOTIF_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        updateSession()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> YtWeb.togglePlay()
            ACTION_CLOSE -> closeAll()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        instance = null
        session?.run { isActive = false; release() }
        session = null
        super.onDestroy()
    }

    // Tombol Tutup: video dijeda dan notifikasi dihilangkan.
    private fun closeAll() {
        YtWeb.pause()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun refresh() {
        if (instance == null) return
        updateSession()
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification())
    }

    private fun updateSession() {
        val s = session ?: return
        val playing = YtWeb.lastPlaying
        s.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, YtWeb.title.ifEmpty { "YouTube" })
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "YouTube")
                .putLong(MediaMetadata.METADATA_KEY_DURATION, if (YtWeb.lastDuration > 0) (YtWeb.lastDuration * 1000).toLong() else -1L)
                .build()
        )
        s.setPlaybackState(
            PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP or PlaybackState.ACTION_SEEK_TO)
                .setState(
                    if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                    (YtWeb.lastTime * 1000).toLong(),
                    if (playing) 1f else 0f
                )
                .build()
        )
    }

    private fun action(act: String, req: Int): PendingIntent =
        PendingIntent.getService(
            this, req, Intent(this, YtPlaybackService::class.java).apply { action = act },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun fmt(sec: Double): String {
        val t = sec.toLong().coerceAtLeast(0)
        val h = t / 3600; val m = (t % 3600) / 60; val s = t % 60
        return if (h > 0) String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, s) else String.format(java.util.Locale.US, "%d:%02d", m, s)
    }

    /** "1:23 / 4:56" (siaran langsung / durasi belum diketahui: nama app). */
    private fun timeText(): String =
        if (YtWeb.lastDuration > 0) fmt(YtWeb.lastTime) + " / " + fmt(YtWeb.lastDuration) else getString(R.string.app_name)

    private fun buildNotification(): Notification {
        val playing = YtWeb.lastPlaying
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val toggle = Notification.Action.Builder(
            Icon.createWithResource(this, if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play),
            if (playing) "Jeda" else "Putar",
            action(ACTION_TOGGLE, 10)
        ).build()
        val close = Notification.Action.Builder(
            Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel),
            "Tutup",
            action(ACTION_CLOSE, 11)
        ).build()
        val b = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(YtWeb.title.ifEmpty { "YouTube" })
            .setContentText(timeText())
            .setContentIntent(open)
            .setOngoing(playing)
            .setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(toggle)
            .addAction(close)
        // Android 12 ke bawah: slider tidak bisa digeser dari notifikasi, tapi bilah progres tetap tampil. Android 13+ memakai
        // bilah geser bawaan sistem dari MediaSession (posisi + durasi + ACTION_SEEK_TO).
        if (android.os.Build.VERSION.SDK_INT < 33 && YtWeb.lastDuration > 0) {
            b.setProgress(YtWeb.lastDuration.toInt(), YtWeb.lastTime.toInt().coerceIn(0, YtWeb.lastDuration.toInt()), false)
        }
        session?.let { b.setStyle(Notification.MediaStyle().setMediaSession(it.sessionToken).setShowActionsInCompactView(0, 1)) }
        return b.build()
    }
}
