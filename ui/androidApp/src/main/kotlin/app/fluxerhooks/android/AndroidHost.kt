package app.fluxerhooks.android

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import app.fluxerhooks.ui.AppHost
import app.fluxerhooks.ui.UpdateAsset
import java.io.File

/**
 * Android : l'APK de mise à jour (même identifiant, même clé) est confié à l'installateur du système,
 * comme DiscoAppHooks (AppViewModel.installUpdate).
 */
class AndroidHost(context: Context) : AppHost {
    private val app = context.applicationContext

    /**
     * FluxerHooks Dev (app.fluxerhooks.dev) installe l'APK Dev de chaque release (même identifiant,
     * même clé qu'elle) ; FluxerHooks (app.fluxerhook) l'APK normal.
     */
    override val updateAsset: UpdateAsset = if (app.packageName.endsWith(".dev")) UpdateAsset.APK_DEV else UpdateAsset.APK

    override val updateDir: String get() = File(app.cacheDir, "updates").apply { mkdirs() }.path

    override val canInstall: Boolean
        get() = Build.VERSION.SDK_INT < 26 || app.packageManager.canRequestPackageInstalls()

    override fun installUpdate(path: String): String? {
        val apk = File(path)
        if (!apk.isFile) return "Le fichier téléchargé a disparu : télécharge-le à nouveau."
        if (!canInstall) {
            app.startActivity(
                Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return "Autorise l'installation d'applications pour FluxerHooks : l'installation reprendra à ton retour."
        }
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.files", apk)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return runCatching { app.startActivity(intent); null }.getOrElse { "Impossible d'ouvrir l'installateur." }
    }

    override fun openUrl(url: String) {
        runCatching { app.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}
