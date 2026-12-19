package com.mb.music.app.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import com.mb.music.app.data.ExternalAudio
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { App(vm) }
        // Ekran döndürme / süreç yeniden oluşturma durumunda aynı dosya tekrar başlatılmasın
        if (savedInstanceState == null) handleExternal(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleExternal(intent)
    }

    /** "Birlikte aç" ile gelen ses dosyasını tek seferlik çalar; kütüphane ayarlarına dokunmaz. */
    private fun handleExternal(intent: Intent?) {
        val uri = ExternalAudio.consume(intent) ?: return
        vm.playExternal(uri)
    }
}

@Composable
fun App(vm: AppViewModel = viewModel()) {
    val mode by vm.theme.collectAsStateWithLifecycle()
    val dark = isDarkTheme(mode, isSystemInDarkTheme())
    val activity = LocalContext.current as ComponentActivity
    SideEffect {
        val transparent = android.graphics.Color.TRANSPARENT
        val style = if (dark) SystemBarStyle.dark(transparent)
        else SystemBarStyle.light(transparent, transparent)
        activity.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }
    MusicTheme(mode) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Root(vm)
        }
    }
}
