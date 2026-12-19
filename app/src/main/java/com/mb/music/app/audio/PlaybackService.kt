package com.mb.music.app.audio

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.AudioAttributes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.mb.music.app.MusicApp
import com.mb.music.app.data.Items
import com.mb.music.app.data.MediaIds
import com.mb.music.app.data.withoutArtwork
import com.mb.music.app.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.guava.future

@UnstableApi
class PlaybackService : MediaLibraryService() {

    private lateinit var player: ExoPlayer
    private var librarySession: MediaLibrarySession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val app get() = application as MusicApp
    private var replayGain: ReplayGainInfo? = null

    companion object {
        /** Arayüzün "Uygulamayı Kapat" için servise gönderdiği özel oturum komutu. */
        const val ACTION_EXIT = "com.mb.music.app.EXIT"
    }

    override fun onCreate() {
        super.onCreate()

        // Denge için ses hattına kendi işlemcimizi ekleyen üretici
        val factory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink = DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(enableFloatOutput)
                .setAudioProcessors(arrayOf<AudioProcessor>(BalanceProcessor { app.eq.state.value.balance }))
                .build()
        }
        // FFmpeg uzantısı: FLAC, ALAC, Opus, Vorbis, MP3, AAC vb. için öncelikli (PREFER)
        val renderers = factory
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
            .setEnableDecoderFallback(true)

        player = ExoPlayer.Builder(this, renderers)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()

        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                app.eq.attach(audioSessionId)
            }

            // Her parça değişiminde yeni parçanın ReplayGain etiketleri okunur (etiket yoksa null)
            override fun onTracksChanged(tracks: Tracks) {
                var info: ReplayGainInfo? = null
                for (g in tracks.groups) {
                    if (g.type != C.TRACK_TYPE_AUDIO || !g.isSelected) continue
                    for (i in 0 until g.length) {
                        if (!g.isTrackSelected(i)) continue
                        info = ReplayGain.merge(info, ReplayGain.parse(g.getTrackFormat(i).metadata))
                    }
                }
                replayGain = info
                app.eq.setReplayGain(info)
            }

            override fun onMetadata(metadata: Metadata) {
                val add = ReplayGain.parse(metadata) ?: return
                replayGain = ReplayGain.merge(replayGain, add)
                app.eq.setReplayGain(replayGain)
            }
        })
        // Ağa yayın açıkken yerel çıkış kısılır (uzak cihaz yerel oynatıcıyı izler)
        app.eq.bindVolume { v -> player.volume = if (app.cast.active.value) 0f else v }
        app.cast.onActiveChanged = {
            if (app.cast.active.value) app.bt.clear() // ağ yayını başladıysa BT yönlendirmesi bırakılır
            app.eq.refreshVolume()
        }
        app.bt.attach(player)
        app.cast.attach(player)
        app.eq.attach(player.audioSessionId)

        SleepTimer.onExpire = { player.pause() }

        librarySession = createSession()
    }

    private fun createSession(): MediaLibrarySession {
        val activityIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val session = MediaLibrarySession.Builder(this, player, LibraryCallback())
            .setBitmapLoader(ArtBitmapLoader(this))
            .setSessionActivity(activityIntent)
            .build()

        // Kilit ekranı kartında yalnızca Önceki / Oynat-Duraklat / Sonraki: ek (özel) düğme yok, simetrik düzen
        session.setMediaButtonPreferences(ImmutableList.of())
        return session
    }

    // Çıkışta oturum bırakılır; servis (ör. Android Auto bağlıyken) yaşıyorsa sonraki bağlantıda yenisi kurulur
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? =
        librarySession ?: createSession().also { librarySession = it }

    /**
     * Görev kapatıldığında: çalmıyorsa oturum ve oynatıcı temiz biçimde sonlandırılır (hayalet oturum kalmaz).
     * Müzik çalıyorsa arka planda devam eder; kullanıcı "Uygulamayı Kapat" ile tamamen çıkabilir.
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = librarySession?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) exitService()
    }

    /** Oynatmayı durdurur, kuyruğu ve uyku zamanlayıcısını temizler, servisi sonlandırır. */
    private fun exitService() {
        SleepTimer.cancel()
        if (::player.isInitialized) {
            player.stop()
            player.clearMediaItems()
        }
        // Oturum, süren komut yanıtlandıktan hemen sonra bırakılır: bildirim ve medya kartı asılı kalmaz
        val closing = librarySession
        Handler(Looper.getMainLooper()).post {
            if (closing != null && librarySession === closing) {
                if (isSessionAdded(closing)) removeSession(closing)
                closing.release()
                librarySession = null
            }
        }
        stopSelf()
    }

    override fun onDestroy() {
        app.cast.onActiveChanged = null
        app.cast.detach()
        app.bt.detach()
        SleepTimer.cancel()
        SleepTimer.onExpire = null
        // Önce oturum, sonra oynatıcı serbest bırakılır; bildirim ve medya oturumu sistemden kalkar
        librarySession?.release()
        librarySession = null
        player.release()
        app.eq.bindVolume(null)
        app.eq.setReplayGain(null)
        app.eq.release()
        scope.cancel()
        super.onDestroy()
    }

    private inner class LibraryCallback : MediaLibrarySession.Callback {

        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo
        ): MediaSession.ConnectionResult {
            val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon()
                .add(SessionCommand(ACTION_EXIT, Bundle.EMPTY))
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(commands)
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction == ACTION_EXIT) {
                exitService()
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            return super.onCustomCommand(session, controller, customCommand, args)
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: MediaLibraryService.LibraryParams?
        ): ListenableFuture<LibraryResult<MediaItem>> =
            Futures.immediateFuture(
                LibraryResult.ofItem(Items.browsable(MediaIds.ROOT, "Müzik"), params)
            )

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: MediaLibraryService.LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.future {
            val all = app.repo.children(parentId)
            val from = (page.toLong() * pageSize.toLong()).coerceAtMost(all.size.toLong()).toInt()
            val to = (from.toLong() + pageSize.toLong()).coerceAtMost(all.size.toLong()).toInt()
            LibraryResult.ofItemList(ImmutableList.copyOf(all.subList(from, to)), params)
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String
        ): ListenableFuture<LibraryResult<MediaItem>> = scope.future {
            val item = app.repo.itemFor(mediaId)
            if (item != null) LibraryResult.ofItem(item, null)
            else LibraryResult.ofError<MediaItem>(LibraryResult.RESULT_ERROR_BAD_VALUE)
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>
        ): ListenableFuture<MutableList<MediaItem>> = scope.future {
            app.repo.resolve(mediaItems).map { it.withoutArtwork() }.toMutableList()
        }

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.future {
            // Android Auto tek parça gönderir: bağlamındaki tüm listeyi kuyruğa yükle
            if (mediaItems.size == 1 && mediaItems[0].localConfiguration == null) {
                val expanded = app.repo.expandForPlayback(mediaItems[0])
                if (expanded != null) {
                    return@future MediaSession.MediaItemsWithStartPosition(
                        expanded.first.map { it.withoutArtwork() }, expanded.second, C.TIME_UNSET
                    )
                }
            }
            MediaSession.MediaItemsWithStartPosition(
                app.repo.resolve(mediaItems).map { it.withoutArtwork() }, startIndex, startPositionMs
            )
        }
    }
}
