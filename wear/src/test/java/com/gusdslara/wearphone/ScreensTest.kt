package com.gusdslara.wearphone

import android.app.Application
import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.gusdslara.wearphone.core.Feature
import com.gusdslara.wearphone.core.FieldInfo
import com.gusdslara.wearphone.core.FieldSnapshot
import com.gusdslara.wearphone.core.Info
import com.gusdslara.wearphone.core.Link
import com.gusdslara.wearphone.core.Msg
import com.gusdslara.wearphone.core.Packet
import com.gusdslara.wearphone.core.TextBuf
import com.gusdslara.wearphone.core.TextState
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Telas de verdade, com toques e medidas, num celular de mentira. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w240dp-h240dp-round-watch-xhdpi")
class ScreensTest {
    @get:Rule val rule = createComposeRule()

    /** O que chegou ao celular, sem os pedidos de imagem. */
    private val sent = CopyOnWriteArrayList<Int>()
    private lateinit var vm: MainVm
    private var side by mutableStateOf(225)
    private var font by mutableStateOf(1f)

    @Before fun connect() {
        vm = MainVm(ApplicationProvider.getApplicationContext())
        vm.showTips(false)
        vm.view = View()
        vm.client.link = object : Link {
            override val label = "teste"
            override fun send(type: Int, payload: ByteArray) { if (type != Msg.REQ_FRAME) sent += type }
            override fun receive(): Packet = error("não usado")
            override fun close() = Unit
        }
        vm.client.info.value = Info(1080, 2400, true, false, false, "Celular", Feature.ALL)
        vm.client.state.value = ConnState(Status.CONNECTED)
        vm.client.frame.value = frame()
    }

    private fun frame(locked: Boolean = false, on: Boolean = true) =
        ViewFrame(ImageBitmap(9, 20), 0f, 0f, 1f, 1f, 1080, 2400, on, false, locked)

    private fun show(content: @Composable () -> Unit) = rule.setContent {
        key(side, font) {
            val conf = Configuration(LocalConfiguration.current).apply { screenWidthDp = side; screenHeightDp = side }
            CompositionLocalProvider(LocalConfiguration provides conf, LocalDensity provides Density(2f, font)) {
                Box(Modifier.requiredSize(side.dp).testTag("relogio")) { content() }
            }
        }
    }

    private fun SemanticsNodeInteraction.rect(): Rect = fetchSemanticsNode().boundsInRoot
    private val watch get() = rule.onNodeWithTag("relogio")

    private fun settled(): List<Int> { rule.waitForIdle(); Thread.sleep(150); rule.waitForIdle(); return sent.toList() }

    /** Retângulo de cantos com raio [r] inteiro dentro do círculo do relógio. */
    private fun assertInCircle(what: String, b: Rect, r: Float) {
        val w = watch.rect()
        val far = listOf(b.left + r to b.top + r, b.right - r to b.top + r, b.left + r to b.bottom - r, b.right - r to b.bottom - r)
            .maxOf { (x, y) -> hypot(x - w.center.x, y - w.center.y) + r }
        assertTrue("$what passa do círculo em ${side}dp, fonte $font: $far > ${w.width / 2}", far <= w.width / 2)
    }

    // ---- toques ----

    @Test fun oneFingerWorksOnTheImageAndOnTheButtons() {
        show { RemoteScreen(vm) }
        watch.performTouchInput { down(center); up() }
        assertEquals(listOf(Msg.GESTURE), settled())
        rule.onNodeWithContentDescription("Preencher").performClick()
        rule.waitForIdle()
        assertEquals(ViewMode.FILL, vm.view.mode)
        assertEquals(listOf(Msg.GESTURE), settled())
    }

    @Test fun fingerOnAButtonPlusFingerOnTheImageDoNothing() {
        vm.client.field.value = FieldInfo(true)
        show { RemoteScreen(vm) }
        for (label in listOf("Preencher", "Ações", "Escrever")) for (buttonFirst in listOf(true, false)) for (buttonUpFirst in listOf(true, false)) {
            val b = rule.onNodeWithContentDescription(label).rect().center - watch.rect().topLeft
            watch.performTouchInput {
                val image = center + Offset(4f, 4f)
                down(if (buttonFirst) 1 else 2, if (buttonFirst) b else image)
                advanceEventTime(60)
                down(if (buttonFirst) 2 else 1, if (buttonFirst) image else b)
                advanceEventTime(60)
                up(if (buttonUpFirst) 1 else 2)
                advanceEventTime(60)
                up(if (buttonUpFirst) 2 else 1)
            }
            assertEquals(label, emptyList<Int>(), settled())
            assertEquals(label, Screen.REMOTE, vm.screen)
            assertEquals(label, ViewMode.FIT, vm.view.mode)
        }
    }

    @Test fun oldImageDoesNotTakeTouches() {
        vm.client.frame.value = frame().aged()
        show { RemoteScreen(vm) }
        rule.onNodeWithText("Reconectando…").assertIsDisplayed()
        watch.performTouchInput { down(center); up() }
        assertEquals(emptyList<Int>(), settled())
        rule.runOnIdle { vm.client.frame.value = null }
        rule.onNodeWithText("Carregando a tela…").assertIsDisplayed()
        rule.runOnIdle { vm.client.frame.value = frame() }
        watch.performTouchInput { down(center); up() }
        assertEquals(listOf(Msg.GESTURE), settled())
    }

    // ---- controles ----

    @Test fun lockedPhoneOffersOnlyUnlock() {
        vm.client.field.value = FieldInfo(true, true)
        vm.client.frame.value = frame(locked = true)
        show { RemoteScreen(vm) }
        rule.onNodeWithContentDescription("Desbloquear").assertIsDisplayed()
        rule.onAllNodesWithContentDescription("Escrever").assertCountEquals(0)
        rule.runOnIdle { vm.client.frame.value = frame() }
        rule.onNodeWithContentDescription("Escrever").assertIsDisplayed()
        rule.onAllNodesWithContentDescription("Desbloquear").assertCountEquals(0)
    }

    @Test fun zoomButtonsComeOnlyWhenAskedFor() {
        show { RemoteScreen(vm) }
        rule.onNodeWithContentDescription("Preencher").performClick()
        rule.onNodeWithContentDescription("Tela inteira").assertIsDisplayed()
        rule.onAllNodesWithContentDescription("Ampliar").assertCountEquals(0)
        watch.performTouchInput { down(Offset(centerX, height - 8f)); up() }
        rule.onNodeWithContentDescription("Ampliar").assertIsDisplayed()
        rule.onNodeWithContentDescription("Reduzir").assertIsDisplayed()
        assertEquals(emptyList<Int>(), settled())
    }

    @Test fun tipsHideTheControls() {
        vm.showTips(true)
        show { RemoteScreen(vm) }
        rule.onNodeWithText("Toque para usar").assertIsDisplayed()
        rule.onAllNodesWithContentDescription("Ações").assertCountEquals(0)
    }

    @Test fun labelledButtonIsReadOnce() {
        vm.client.frame.value = frame(on = false)
        show { RemoteScreen(vm) }
        rule.onAllNodesWithText("Acordar").assertCountEquals(1)
        rule.onAllNodesWithContentDescription("Acordar").assertCountEquals(0)
        rule.onNodeWithText("Acordar").performClick()
        assertEquals(listOf(Msg.ACTION), settled())
    }

    @Test fun disconnectingAsksFirstThenErasesTheKeyAndTellsThePhone() {
        vm.prefs.cachedSecret = ByteArray(32) { 7 }
        show { SettingsScreen(vm) }
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Desconectar"))
        rule.onNodeWithText("Desconectar").performClick()
        assertEquals(emptyList<Int>(), settled())
        assertTrue(vm.prefs.cachedSecret != null && !vm.prefs.forgotten)

        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Sim, desconectar"))
        rule.onNodeWithText("Sim, desconectar").performClick()
        assertTrue(vm.prefs.cachedSecret == null && vm.prefs.forgotten)
        rule.waitUntil(5000) { vm.client.state.value.reason == Cause.FORGOTTEN }
        assertEquals(listOf(Msg.REVOKE), sent.toList())
        // Abrir de novo não reconecta sozinho.
        vm.client.connect()
        rule.waitUntil(5000) { vm.client.state.value.let { it.status == Status.ERROR && it.reason == Cause.FORGOTTEN } }
    }

    // ---- medidas ----

    private val watches = listOf(192 to 1f, 213 to 1f, 225 to 1f, 240 to 1f, 192 to 1.3f)

    @Test fun menuTilesFitTheCircle() {
        show { MenuScreen(vm) }
        for ((d, f) in watches) {
            side = d; font = f
            rule.waitForIdle()
            val tiles = listOf("Voltar", "Início", "Apps", "Escrever").map { it to rule.onNodeWithText(it).rect() }
            for ((label, b) in tiles) assertInCircle(label, b, 48f)
            for ((label, _) in tiles) {
                val out = ArrayList<TextLayoutResult>()
                rule.onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(out)
                assertTrue("$label cortado em $d, fonte $f", !out[0].hasVisualOverflow)
            }
            val all = tiles.map { it.second }.reduce { a, b -> Rect(minOf(a.left, b.left), minOf(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom)) }
            val c = all.center - watch.rect().center
            assertTrue("grade fora do centro em $d: $c", abs(c.x) <= 2f && abs(c.y) <= 2f)
        }
    }

    @Test fun writeScreenFitsTheCircle() {
        vm.go(Screen.WRITE)
        show { WriteScreen(vm, {}, {}) }
        for ((d, f) in watches) for (lines in listOf(0, 1, 2, 4, 9)) {
            side = d; font = f
            rule.runOnIdle {
                val text = List(lines) { "linha" }.joinToString("\n")
                vm.client.texts.tryEmit(TextState.of(FieldSnapshot(1, false, TextBuf.of(text), hint = "Mensagem"), lines + 1, field = 1))
            }
            rule.waitForIdle()
            val at = "$lines linhas em $d, fonte $f"
            val w = watch.rect()
            val box = rule.onNodeWithTag("campo", useUnmergedTree = true).rect()
            assertInCircle("campo, $at", box, 32f)
            val line = 20 * 2 * f
            assertTrue("menos de 2 linhas: $at (${box.height})", box.height >= 2 * line)
            val buttons = listOf("Teclado", "Ditar", "Apagar").map { rule.onNodeWithContentDescription(it).rect() }
            assertTrue("campo sobre os botões: $at", box.bottom <= buttons.minOf { it.top })
            buttons.forEach { assertInCircle("botão, $at", it, it.width / 2) }
            // Com texto curto, a sobra acima do rótulo e abaixo do campo se equilibra.
            val label = rule.onNodeWithText("No celular").takeIf { lines == 0 } ?: rule.onNodeWithText("Mensagem")
            val gap = (buttons.minOf { it.top } - box.bottom) - (label.rect().top - w.top)
            assertTrue("fora do centro: $at ($gap)", abs(gap) <= 0.06f * w.width)
            // Nada da lista aparece pela metade na base.
            assertTrue("lasca na base: $at", rule.onNodeWithText("Concluir").fetchSemanticsNode().positionInRoot.y >= w.bottom)
        }
    }
}
