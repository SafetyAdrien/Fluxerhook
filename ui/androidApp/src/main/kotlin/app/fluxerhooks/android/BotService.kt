package app.fluxerhooks.android

import app.fluxerhooks.ui.tr
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import uniffi.fluxerhooks.BotActivityInfo
import uniffi.fluxerhooks.BotListener
import uniffi.fluxerhooks.BotStateInfo

/**
 * Service au premier plan qui garde le bot en ligne, même app fermée. La connexion au gateway et
 * les systèmes du bot tournent dans le cœur Rust ; le service garde le processus en vie et affiche
 * l'état dans une notification (avec « Arrêter le bot »).
 */
class BotService : Service(), BotListener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var wakeLock: PowerManager.WakeLock? = null
    @Volatile private var state: BotStateInfo? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val core = CoreHolder.get(this)
        // langue des notifications : celle de l'app, même si le bot démarre sans son interface
        runCatching { app.fluxerhooks.ui.I18n.useSettings(core.settingsJson()) }
        if (intent?.action == ACTION_STOP) {
            scope.launch {
                core.raw.stopBot()
                stopSelf()
            }
            return START_NOT_STICKY
        }
        startInForeground()
        core.raw.setBotListener(this)
        scope.launch {
            runCatching { core.raw.startBot() }.onFailure {
                state = BotStateInfo("error", "", "", 0u, null, it.message, null)
                updateNotification()
            }
        }
        // Tué par le système : relancé, et le bot se reconnecte.
        return START_STICKY
    }

    override fun onDestroy() {
        CoreHolder.get(this).raw.setBotListener(null)
        wakeLock?.takeIf { it.isHeld }?.release()
        scope.cancel()
        super.onDestroy()
    }

    override fun onState(state: BotStateInfo) {
        this.state = state
        updateNotification()
        if (state.status == "error" && state.closeCode != null) stopSelf()
    }

    override fun onActivity(activity: BotActivityInfo) {}

    private fun startInForeground() {
        val n = notification()
        if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(NOTIF_ID, n)
        if (wakeLock == null) {
            // Verrou partiel léger : le processeur ne s'endort pas entre deux battements de cœur.
            wakeLock = (getSystemService(POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "FluxerHooks:bot")
                .apply { setReferenceCounted(false); acquire() }
        }
    }

    private fun updateNotification() {
        runCatching { (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIF_ID, notification()) }
    }

    private fun notification(): Notification {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, tr("Bot Fluxer en ligne"), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        }
        val s = state
        val name = s?.username?.ifEmpty { null } ?: tr("Bot Fluxer")
        val title = when (s?.status) {
            "online" -> tr("{0} est en ligne", "0" to name)
            "reconnecting" -> tr("{0} : reconnexion…", "0" to name)
            "error" -> tr("{0} : erreur", "0" to name)
            else -> tr("{0} : connexion…", "0" to name)
        }
        val text = when {
            s?.status == "error" -> s.error ?: ""
            s != null && s.guilds > 0u -> tr("{0} serveur(s)", "0" to s.guilds)
            else -> ""
        }
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), flags)
        val stop = PendingIntent.getService(this, 1, Intent(this, BotService::class.java).setAction(ACTION_STOP), flags)
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else @Suppress("DEPRECATION") Notification.Builder(this)
        b.setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(applicationInfo.icon.takeIf { it != 0 } ?: android.R.drawable.stat_notify_sync)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, tr("Arrêter le bot"), stop).build())
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        return b.build()
    }

    companion object {
        private const val CHANNEL = "fluxerhooks_bot"
        private const val NOTIF_ID = 4107
        private const val ACTION_STOP = "app.fluxerhooks.bot.STOP"

        fun start(context: Context) {
            val i = Intent(context, BotService::class.java)
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(i) else context.startService(i)
        }

        fun stop(context: Context) {
            context.startService(Intent(context, BotService::class.java).setAction(ACTION_STOP))
        }
    }
}
