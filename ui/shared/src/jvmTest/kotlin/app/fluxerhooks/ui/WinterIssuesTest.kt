package app.fluxerhooks.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import app.fluxerhooks.core.MemorySecretStorage
import app.fluxerhooks.core.RustApp
import app.fluxerhooks.core.RustColors
import app.fluxerhooks.core.RustCore
import app.fluxerhooks.core.RustText
import app.fluxerhooks.ui.theme.Dc
import app.fluxerhooks.ui.theme.FluxerTheme
import app.fluxerhooks.ui.theme.LocalSnow
import app.fluxerhooks.ui.theme.fluxerWinter
import app.fluxerhooks.ui.updates.LocalUpdates
import app.fluxerhooks.ui.updates.UpdateModel
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.EncodedImageFormat

/** Thème d'hiver : glaçons de la liste des erreurs (test d'interface à part : il a sa propre horloge). */
class WinterIssuesTest {
    private fun newCore(): RustCore {
        val dir = kotlin.io.path.createTempDirectory("fh-winter-issues").toFile()
        return RustCore(dir.resolve("data").path, dir.resolve("cache").path, "linux", "test", MemorySecretStorage())
    }

    /** Liste des erreurs à corriger : glaçons sous la pastille, puis sous la liste dépliée. */
    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    @Test
    fun issuesIcicles() = androidx.compose.ui.test.runComposeUiTest {
        Native.text = RustText
        Native.colors = RustColors
        Native.app = RustApp
        I18n.setLanguage("fr")
        val core = newCore()
        core.docImport("""{"messages":[{"content":"Bonjour","embeds":[{"title":"Règles","fields":[{"name":"","value":"Valeur"}]}]},{"content":""}]}""")
        val editor = app.fluxerhooks.ui.editor.EditorModel(core, CoroutineScope(Dispatchers.Default))
        setContent {
            FluxerTheme(fluxerWinter()) {
                CompositionLocalProvider(LocalSnow provides true) {
                    Box(Modifier.size(420.dp, 640.dp)) { app.fluxerhooks.ui.editor.EditorPane(editor) }
                }
            }
        }
        val dir = File("build/previews").apply { mkdirs() }
        fun shot(name: String) = dir.resolve("$name.png").writeBytes(
            org.jetbrains.skia.Image.makeFromBitmap(onRoot().captureToImage().asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)!!.bytes,
        )
        waitForIdle()
        shot("winter-issues-closed")
        onNodeWithText("2 erreurs à corriger").performClick()
        mainClock.advanceTimeBy(1500)
        waitForIdle()
        shot("winter-issues-open")
    }

}
