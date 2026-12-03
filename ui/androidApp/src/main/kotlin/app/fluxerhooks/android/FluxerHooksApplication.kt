package app.fluxerhooks.android

import android.app.Application
import android.content.Context
import android.os.Build
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.fluxerhooks.core.RustCore
import java.util.concurrent.TimeUnit

class FluxerHooksApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AutomationWorker.schedule(this)
    }
}

/** Un seul cœur par processus : activité, service du bot et tâches de fond le partagent. */
object CoreHolder {
    @Volatile private var core: RustCore? = null

    fun get(context: Context): RustCore = core ?: synchronized(this) {
        core ?: open(context.applicationContext).also { core = it }
    }

    private fun open(app: Context): RustCore {
        val c = RustCore(
            dataDir = app.filesDir.path,
            cacheDir = app.cacheDir.path,
            platform = "android",
            deviceName = listOf(Build.MANUFACTURER, Build.MODEL).filter { it.isNotBlank() }.joinToString(" "),
            secrets = KeystoreSecrets(app),
        )
        // Reprise des fichiers de l'ancienne app quand elle a été remplacée sur place (même identifiant,
        // même clé). Sans effet pour app.fluxerhook, installée à côté : la migration passe alors par la
        // sauvegarde complète.
        runCatching { c.raw.importLegacyData(app.getDatabasePath("RKStorage").path) }
        c.startBackground()
        return c
    }
}

/**
 * Automatisations échues, lancées par Android environ toutes les 15 minutes (plus rarement en
 * économie d'énergie) ; l'app ouverte les lance aussi d'elle-même.
 */
class AutomationWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = runCatching {
        CoreHolder.get(applicationContext).raw.runDueAutomations()
        Result.success()
    }.getOrElse { Result.retry() }

    companion object {
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<AutomationWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("fluxerhooks-automations", ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
