package com.mb.music.app

import android.app.Application
import com.mb.music.app.audio.BluetoothRouter
import com.mb.music.app.audio.EqualizerManager
import com.mb.music.app.cast.CastManager
import com.mb.music.app.audio.PlayerConnection
import com.mb.music.app.data.MusicDb
import com.mb.music.app.data.Prefs
import com.mb.music.app.data.Repository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class MusicApp : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    lateinit var db: MusicDb
        private set
    lateinit var repo: Repository
        private set
    lateinit var prefs: Prefs
        private set
    lateinit var eq: EqualizerManager
        private set
    lateinit var connection: PlayerConnection
        private set
    lateinit var cast: CastManager
        private set
    lateinit var bt: BluetoothRouter
        private set

    override fun onCreate() {
        super.onCreate()
        db = MusicDb.build(this)
        prefs = Prefs(this)
        repo = Repository(this, db, prefs)
        eq = EqualizerManager(this, appScope)
        connection = PlayerConnection(this)
        cast = CastManager(this)
        bt = BluetoothRouter(this)
        repo.startObserving(appScope)
    }
}
