package io.github.novicek000.recoveryswaper

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.github.takahirom.roborazzi.captureScreenRoboImage
import io.github.novicek000.recoveryswaper.core.Bootloader
import io.github.novicek000.recoveryswaper.core.Device
import io.github.novicek000.recoveryswaper.core.Entry
import io.github.novicek000.recoveryswaper.core.ImageWarning
import io.github.novicek000.recoveryswaper.core.Partition
import io.github.novicek000.recoveryswaper.core.RecoveryLocation
import io.github.novicek000.recoveryswaper.core.Release
import io.github.novicek000.recoveryswaper.core.Source
import io.github.novicek000.recoveryswaper.ui.AppTheme
import io.github.novicek000.recoveryswaper.ui.AppUi
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "pl-w392dp-h850dp-xxhdpi")
class ScreensTest {
    @get:Rule
    val compose = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private val calls = mutableListOf<String>()
    private val actions = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Actions::class.java)) { proxy, method, args ->
        when (method.name) {
            "hashCode" -> 0
            "equals" -> proxy === args[0]
            else -> {
                calls += method.name
                if (method.name == "warnings") setOf(ImageWarning.OTHER_HEADER_VERSION) else null
            }
        }
    } as Actions

    private val partition = Partition("recovery", "/dev/block/sda17", 128L shl 20)
    private val device = Device(RecoveryLocation.RECOVERY, partition, listOf(partition), null, Bootloader.UNLOCKED)
    private fun entry(id: String, name: String, mb: Long, source: Source = Source.IMPORTED, note: String = "", sha: String = id) =
        Entry(id, name, note, mb shl 20, sha, source, null, 1_798_334_000_000)

    private val original = entry("0", "", 128, Source.ORIGINAL, sha = "000003")
    private val twrp = entry("1", "TWRP", 128, sha = "000000")
    private val ready = UiState(
        phase = Phase.READY, device = device, current = twrp,
        entries = listOf(
            original, twrp,
            entry("2", "OrangeFox", 96, sha = "000001"),
            entry("3", "LineageOS", 64, note = "działa z Androidem 17", sha = "000008"),
            entry("4", "PitchBlack", 96, sha = "00000f"),
        ),
    )

    private fun show(state: UiState, dark: Boolean = false) = compose.setContent {
        AppTheme(dark, wallpaperColors = false) { AppUi(state, actions, {}, {}) }
    }

    private fun shoot(name: String) {
        compose.waitForIdle()
        captureScreenRoboImage("build/screens/$name.png")
    }

    @Test
    fun home() {
        show(ready)
        shoot("home")
        compose.onAllNodesWithText("Wgraj").assertCountEquals(3)
        compose.onAllNodesWithText("Wgraj")[0].performClick()
        shoot("flash")
        compose.onNodeWithText("Wgrać OrangeFox?").assertExists()
        assertEquals(listOf("warnings"), calls)
        compose.onAllNodesWithText("Wgraj")[3].performClick()
        assertEquals("flash", calls.last())
    }

    @Test
    @Config(qualifiers = "en-w392dp-h850dp-xxhdpi")
    fun readmeHome() {
        show(ready.copy(entries = ready.entries.map { if (it.note.isEmpty()) it else it.copy(note = "works with Android 17") }))
        shoot("readme-home")
        compose.onAllNodesWithText("Flash")[0].performClick()
        shoot("readme-flash")
    }

    @Test
    @Config(qualifiers = "en-w392dp-h850dp-xxhdpi")
    fun readmeDark() {
        show(ready.copy(current = original, entries = ready.entries.map { it.copy(note = "") }), dark = true)
        shoot("readme-dark")
    }

    @Test
    fun menuHidesDeletingTheOriginal() {
        show(ready.copy(current = original))
        compose.onNodeWithContentDescription("Więcej: Oryginalne recovery").performClick()
        shoot("menu")
        compose.onNodeWithText("Nazwa i notatka").assertExists()
        compose.onAllNodesWithText("Usuń").assertCountEquals(0)
    }

    @Test
    fun homeDark() {
        show(ready, dark = true)
        shoot("home-dark")
    }

    @Test
    @Config(qualifiers = "en-w360dp-h700dp-xxhdpi", fontScale = 1.3f)
    fun homeSmallWithLargeText() {
        show(ready)
        shoot("home-small-en")
    }

    @Test
    fun changed() {
        show(ready.copy(current = null, changed = true, replaced = twrp, update = Release("1.1.0", "https://github.com")))
        shoot("changed")
        compose.onNodeWithText("Zaktualizuj").performClick()
        compose.onNodeWithText("Zostaw obecne").performScrollTo().performClick()
        assertEquals(listOf("installUpdate", "keepCurrent"), calls)
    }

    @Test
    fun bootOnlyNeverOffersFlashing() {
        show(
            ready.copy(
                device = device.copy(location = RecoveryLocation.BOOT), current = original, entries = listOf(original),
            ),
        )
        shoot("boot-only")
        compose.onAllNodesWithText("Wgraj").assertCountEquals(0)
        compose.onAllNodesWithText("Przywróć").assertCountEquals(0)
    }

    @Test
    fun whatsNewComesFirstAfterAnUpdate() {
        show(ready.copy(whatsNew = true))
        shoot("whats-new")
        compose.onAllNodesWithText("TWRP").assertCountEquals(0)
        compose.onNodeWithText("Jasne").performClick()
        assertEquals(listOf("dismissWhatsNew"), calls)
    }

    @Test
    @Config(qualifiers = "en-w360dp-h700dp-xxhdpi", fontScale = 1.3f)
    fun whatsNewSmallWithLargeText() {
        show(ready.copy(whatsNew = true), dark = true)
        shoot("whats-new-small-en")
        compose.onNodeWithText("Got it").assertIsDisplayed()
    }

    @Test
    fun updating() {
        show(ready.copy(busy = R.string.busy_updating))
        shoot("updating")
    }

    @Test
    fun noRoot() {
        show(UiState(phase = Phase.NO_ROOT))
        shoot("no-root")
        compose.onNodeWithText("Spróbuj ponownie").performClick()
        assertEquals(listOf("start"), calls)
    }

    @Test
    fun firstStart() {
        show(ready.copy(current = original, entries = listOf(original), offerExport = true))
        shoot("first-start")
        compose.onNodeWithText("Dodaj pierwsze recovery").assertExists()
    }

    @Test
    fun onlyAddedRecoveryIsActive() {
        show(ready.copy(entries = listOf(original, twrp)), dark = true)
        shoot("only-added-active")
        compose.onAllNodesWithText("Dodaj pierwsze recovery").assertCountEquals(0)
        compose.onAllNodesWithText("Moje recovery").assertCountEquals(0)
        compose.onNodeWithText("Przywróć").assertExists()
    }

    @Test
    fun locked() {
        show(ready.copy(locked = true))
        shoot("locked")
        compose.onAllNodesWithText("TWRP").assertCountEquals(0)
    }

    @Test
    fun settings() {
        show(ready)
        compose.onNodeWithContentDescription("Ustawienia").performClick()
        shoot("settings")
        compose.onNodeWithText("O telefonie").performScrollTo().performClick()
        shoot("phone")
        compose.onNodeWithText("Odblokowany").assertExists()
    }
}
