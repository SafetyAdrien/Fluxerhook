package app.fluxerhooks.ui

actual val supportsBlur: Boolean = true

actual fun fileLength(path: String): Long = java.io.File(path).length()

actual val MoveCursor: androidx.compose.ui.input.pointer.PointerIcon =
    androidx.compose.ui.input.pointer.PointerIcon(java.awt.Cursor(java.awt.Cursor.MOVE_CURSOR))

actual val ResizeHorizontalCursor: androidx.compose.ui.input.pointer.PointerIcon =
    androidx.compose.ui.input.pointer.PointerIcon(java.awt.Cursor(java.awt.Cursor.E_RESIZE_CURSOR))

actual val ResizeVerticalCursor: androidx.compose.ui.input.pointer.PointerIcon =
    androidx.compose.ui.input.pointer.PointerIcon(java.awt.Cursor(java.awt.Cursor.S_RESIZE_CURSOR))

actual fun deleteUpdateFiles(dir: String) {
    java.io.File(dir).listFiles()?.forEach { f ->
        if (f.isFile && f.name.startsWith("fluxerhooks", ignoreCase = true)) f.delete()
    }
}

/** Bureau : boîte de dialogue de fichiers (le fichier reste où il est ; le cœur en fait une copie). */
@androidx.compose.runtime.Composable
actual fun rememberFilePicker(onPicked: (List<PickedFile>) -> Unit): (mimeFilter: String) -> Unit {
    val latest = androidx.compose.runtime.rememberUpdatedState(onPicked)
    return androidx.compose.runtime.remember {
        { filter: String ->
            val dialog = java.awt.FileDialog(null as java.awt.Frame?, "Joindre des fichiers", java.awt.FileDialog.LOAD)
            dialog.isMultipleMode = true
            val prefix = filter.substringBefore('/').takeIf { it != "*" }
            if (prefix != null) {
                dialog.setFilenameFilter { dir, name ->
                    (java.nio.file.Files.probeContentType(java.io.File(dir, name).toPath()) ?: "").startsWith("$prefix/")
                }
            }
            dialog.isVisible = true
            val files = dialog.files.orEmpty().map {
                PickedFile(it.absolutePath, it.name, java.nio.file.Files.probeContentType(it.toPath()) ?: "")
            }
            if (files.isNotEmpty()) latest.value(files)
        }
    }
}
