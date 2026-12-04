package app.fluxerhooks.ui

actual val supportsBlur: Boolean = android.os.Build.VERSION.SDK_INT >= 31

actual fun fileLength(path: String): Long = java.io.File(path).length()

/** Android : pas de curseur de bureau (Modifier.cursor ne fait rien hors du bureau). */
actual val MoveCursor: androidx.compose.ui.input.pointer.PointerIcon = androidx.compose.ui.input.pointer.PointerIcon.Default
actual val ResizeHorizontalCursor: androidx.compose.ui.input.pointer.PointerIcon = androidx.compose.ui.input.pointer.PointerIcon.Default
actual val ResizeVerticalCursor: androidx.compose.ui.input.pointer.PointerIcon = androidx.compose.ui.input.pointer.PointerIcon.Default

actual fun deleteUpdateFiles(dir: String) {
    java.io.File(dir).listFiles()?.forEach { f ->
        if (f.isFile && f.name.startsWith("fluxerhooks", ignoreCase = true)) f.delete()
    }
}

/**
 * Android : sélecteur du système. Le contenu choisi est copié dans le cache de l'app (le cœur
 * lit un chemin de fichier), puis le cœur en garde sa propre copie.
 */
@androidx.compose.runtime.Composable
actual fun rememberFilePicker(onPicked: (List<PickedFile>) -> Unit): (mimeFilter: String) -> Unit {
    val context = androidx.compose.ui.platform.LocalContext.current
    val latest = androidx.compose.runtime.rememberUpdatedState(onPicked)
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetMultipleContents(),
    ) { uris ->
        val resolver = context.contentResolver
        val dir = java.io.File(context.cacheDir, "picked").apply { mkdirs() }
        val files = uris.mapNotNull { uri ->
            runCatching {
                var name = "fichier"
                resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0)?.let { name = it }
                }
                val out = java.io.File(dir, "${System.nanoTime()}_${name.replace('/', '_')}")
                resolver.openInputStream(uri)!!.use { input -> out.outputStream().use { input.copyTo(it) } }
                PickedFile(out.absolutePath, name, resolver.getType(uri) ?: "")
            }.getOrNull()
        }
        if (files.isNotEmpty()) latest.value(files)
    }
    return androidx.compose.runtime.remember(launcher) { { filter: String -> launcher.launch(filter) } }
}
