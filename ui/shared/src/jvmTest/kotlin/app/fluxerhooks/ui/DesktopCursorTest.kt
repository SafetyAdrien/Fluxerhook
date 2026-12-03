package app.fluxerhooks.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerIcon
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertNotSame
import kotlin.test.assertSame

/** Curseurs de souris : seulement dans l'app de bureau ; ailleurs (Android) le modificateur reste le même. */
class DesktopCursorTest {
    @AfterTest
    fun reset() { DesktopPlatform.active = false }

    @Test
    fun noEffectOutsideDesktop() {
        DesktopPlatform.active = false
        assertSame(Modifier, Modifier.hand())
        assertSame(Modifier, Modifier.hand(enabled = false))
        assertSame(Modifier, Modifier.cursor(PointerIcon.Crosshair))
        assertSame(Modifier, Modifier.cursor(MoveCursor))
    }

    @Test
    fun handOnDesktopUnlessDisabled() {
        DesktopPlatform.active = true
        assertNotSame(Modifier, Modifier.hand())
        assertSame(Modifier, Modifier.hand(enabled = false), "désactivé : flèche normale")
        assertNotSame(Modifier, Modifier.cursor(MoveCursor))
    }
}
