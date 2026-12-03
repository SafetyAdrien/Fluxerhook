package app.fluxerhooks.android

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import androidx.compose.ui.graphics.asImageBitmap
import app.fluxerhooks.ui.AppHost
import app.fluxerhooks.ui.UpdateAsset
import app.fluxerhooks.ui.settings.APP_ICONS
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

    /* ---------- Icône de l'app : une activity-alias par icône (AndroidManifest.xml) ---------- */

    /** `.IconDefault`, `.IconSombre`… (relatifs à l'espace de noms, pas à l'identifiant de l'app). */
    private fun component(key: String) =
        ComponentName(app.packageName, "app.fluxerhooks.Icon" + key.replaceFirstChar(Char::uppercase))

    override fun currentAppIcon(): String {
        val pm = app.packageManager
        return APP_ICONS.firstOrNull { icon ->
            when (runCatching { pm.getComponentEnabledSetting(component(icon.key)) }.getOrNull()) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
                // jamais touchée : l'état du manifeste (seule « Défaut » y est active)
                PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> icon.key == "default"
                else -> false
            }
        }?.key ?: "default"
    }

    /** La nouvelle entrée d'abord : l'app garde toujours une icône dans le lanceur. */
    override fun setAppIcon(key: String) {
        val pm = app.packageManager
        pm.setComponentEnabledSetting(component(key), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        for (other in APP_ICONS) if (other.key != key) {
            pm.setComponentEnabledSetting(component(other.key), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        }
    }

    override val appIconNeedsRestart: Boolean get() = true

    /**
     * Relance l'écran principal dans une tâche neuve (directement, pas par l'entrée du lanceur qui
     * vient de changer). Le processus reste : le bot et la base ne s'arrêtent pas.
     */
    override fun restartApp() {
        app.startActivity(
            Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
    }

    /** L'icône telle que le lanceur la dessine (icône adaptative : masque de l'appareil). */
    override fun appIconImage(key: String): androidx.compose.ui.graphics.ImageBitmap? {
        val res = app.resources.getIdentifier("ic_app_$key", "mipmap", app.packageName).takeIf { it != 0 } ?: return null
        val drawable = androidx.core.content.ContextCompat.getDrawable(app, res) ?: return null
        val size = 192
        val bitmap = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, size, size)
        drawable.draw(android.graphics.Canvas(bitmap))
        return bitmap.asImageBitmap()
    }
}
