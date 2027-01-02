package com.gtranca

import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.lifecycleScope
import com.gtranca.ui.sound.AndroidSoundPlayer
import com.gtranca.ui.sound.LocalSound
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import android.graphics.Color
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import com.gtranca.ui.AppNavHost
import com.gtranca.ui.online.FriendLink
import com.gtranca.ui.online.NoticeLink
import com.gtranca.ui.theme.GTrancaTheme

class MainActivity : ComponentActivity() {
    private val sound by lazy { AndroidSoundPlayer(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DebugCrashReport.install(this)
        if (savedInstanceState == null) {
            DebugCrashReport.showPending(this)
            FriendLink.open(intent)
            NoticeLink.open(intent)
        }
        // Cria os efeitos sonoros fora da thread principal, antes de o primeiro ser tocado.
        lifecycleScope.launch(Dispatchers.Default) { sound.warmUp() }
        // Todas as telas têm fundo verde escuro: ícones claros nas barras do sistema.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        setContent {
            GTrancaTheme {
                CompositionLocalProvider(LocalSound provides sound) {
                    AppNavHost()
                }
            }
        }
    }

    /** O app já estava aberto (`singleTask`) quando o link foi tocado. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        FriendLink.open(intent)
        NoticeLink.open(intent)
    }

    override fun onDestroy() {
        super.onDestroy()
        sound.release()
    }
}
