package app.fluxerhooks.android

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.fluxerhooks.ui.AppLifecycle
import app.fluxerhooks.ui.CoreApi
import app.fluxerhooks.ui.FluxerHooksApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Thème sombre de Fluxer : icônes claires dans les barres système.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        val core = CoreHolder.get(this)
        val app = applicationContext
        // Sur Android, le bot tourne dans un service au premier plan (notification).
        val api = object : CoreApi by core {
            override suspend fun startBot() {
                if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 4107)
                }
                BotService.start(app)
            }
            override suspend fun stopBot() = BotService.stop(app)
        }
        val host = AndroidHost(this)
        setContent { FluxerHooksApp(api, host) }
    }

    override fun onStart() {
        super.onStart()
        started++
        AppLifecycle.foreground = true // mises à jour recherchées tant que l'app est visible
    }

    override fun onStop() {
        started--
        // Redémarrage (changement d'icône) : la nouvelle activité démarre avant que l'ancienne s'arrête.
        AppLifecycle.foreground = started > 0
        // le brouillon est écrit tout de suite : Android peut arrêter l'app en arrière-plan
        CoreHolder.get(this).flushDraft()
        super.onStop()
    }

    private companion object {
        var started = 0
    }
}
