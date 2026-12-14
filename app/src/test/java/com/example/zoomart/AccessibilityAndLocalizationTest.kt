package com.example.zoomart

import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.test.core.app.ApplicationProvider
import com.example.zoomart.model.BrushSpec
import com.example.zoomart.model.DynamicsCurve
import com.example.zoomart.model.SessionWriter
import com.example.zoomart.ui.BrushPuckView
import com.example.zoomart.ui.BrushStudioModal
import com.example.zoomart.ui.DynamicsCurveView
import com.example.zoomart.ui.LagoonMenuView
import com.example.zoomart.ui.LayersPanel
import com.example.zoomart.ui.ZoomableCanvasView
import com.example.zoomart.ui.glass.Brand
import com.example.zoomart.ui.glass.GlassStyle
import com.example.zoomart.ui.glass.StudioOverlayTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AccessibilityAndLocalizationTest {

    private fun linearize(channel255: Int): Double {
        val c = channel255 / 255.0
        return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }

    private fun relativeLuminance(color: Int): Double =
        0.2126 * linearize(Color.red(color)) +
            0.7152 * linearize(Color.green(color)) +
            0.0722 * linearize(Color.blue(color))

    private fun compositeOver(fg: Int, bg: Int): Int {
        val a = Color.alpha(fg) / 255.0
        val r = (Color.red(fg) * a + Color.red(bg) * (1.0 - a)).toInt().coerceIn(0, 255)
        val g = (Color.green(fg) * a + Color.green(bg) * (1.0 - a)).toInt().coerceIn(0, 255)
        val b = (Color.blue(fg) * a + Color.blue(bg) * (1.0 - a)).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }

    private fun contrastRatio(fg: Int, bg: Int): Double {
        val opaqueBg = if (Color.alpha(bg) < 255) compositeOver(bg, Brand.BACKGROUND) else bg
        val opaqueFg = if (Color.alpha(fg) < 255) compositeOver(fg, opaqueBg) else fg
        val l1 = relativeLuminance(opaqueFg)
        val l2 = relativeLuminance(opaqueBg)
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }

    private fun collectViews(root: View): List<View> = listOf(root) +
        if (root is ViewGroup) (0 until root.childCount).flatMap { collectViews(root.getChildAt(it)) } else emptyList()

    @Test
    fun textTokensMeetWcagAaContrast() {
        val darkSurfaces = listOf(
            Brand.BACKGROUND,
            0xFF1B2335.toInt(),
            0xFF171F30.toInt(),
            StudioOverlayTokens.ORBIT_TEAL,
            StudioOverlayTokens.ORBIT_VIOLET,
            StudioOverlayTokens.FLOATING_PANEL_BG,
            StudioOverlayTokens.STUDIO_MODAL_BG,
        )
        for (bg in darkSurfaces) {
            val primaryRatio = contrastRatio(GlassStyle.TEXT_PRIMARY, bg)
            val secondaryRatio = contrastRatio(GlassStyle.TEXT_SECONDARY, bg)
            assertTrue("Primary contrast $primaryRatio < 4.5 on $bg", primaryRatio >= 4.5)
            assertTrue("Secondary contrast $secondaryRatio < 4.5 on $bg", secondaryRatio >= 4.5)
        }
        val lightSurfaces = listOf(GlassStyle.LIGHT_PANEL, GlassStyle.LIGHT_ROW)
        for (bg in lightSurfaces) {
            val inkRatio = contrastRatio(GlassStyle.LIGHT_INK, bg)
            val secRatio = contrastRatio(GlassStyle.LIGHT_INK_SECONDARY, bg)
            assertTrue("Light ink contrast $inkRatio < 4.5 on $bg", inkRatio >= 4.5)
            assertTrue("Light secondary contrast $secRatio < 4.5 on $bg", secRatio >= 4.5)
        }
    }

    @Test
    fun lagoonExploreByTouchHelperExposesSixWedgesAndActions() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val tapped = ArrayList<LagoonMenuView.Wedge>()
        val flicked = ArrayList<LagoonMenuView.Wedge>()
        val lagoon = LagoonMenuView(ctx, { tapped.add(it) }, { flicked.add(it) })
        val sizeSpec = View.MeasureSpec.makeMeasureSpec(288, View.MeasureSpec.EXACTLY)
        lagoon.measure(sizeSpec, sizeSpec)
        lagoon.layout(0, 0, 288, 288)

        val helper = lagoon.accessibilityHelperForTest()
        val visibleIds = ArrayList<Int>()
        val method = helper.javaClass.getDeclaredMethod("getVisibleVirtualViews", MutableList::class.java)
        method.isAccessible = true
        method.invoke(helper, visibleIds)
        assertEquals(LagoonMenuView.Wedge.entries.size, visibleIds.size)

        val provider = helper.getAccessibilityNodeProvider(lagoon)
        assertNotNull(provider)
        assertNotNull(lagoon.accessibilityNodeProvider)
        val bounds = Rect()
        for (id in visibleIds) {
            val node = provider!!.createAccessibilityNodeInfo(id)
            assertNotNull("Missing node for wedge $id", node)
            assertFalse(node!!.contentDescription.isNullOrBlank())
            node.getBoundsInScreen(bounds)
            assertFalse("Empty bounds for wedge $id", bounds.isEmpty)
            val actionIds = node.actionList.map { it.id }
            assertTrue(actionIds.contains(AccessibilityNodeInfoCompat.ACTION_CLICK))
            assertTrue(actionIds.contains(AccessibilityNodeInfoCompat.ACTION_LONG_CLICK))
            assertTrue(provider.performAction(id, AccessibilityNodeInfoCompat.ACTION_CLICK, null))
            assertTrue(provider.performAction(id, AccessibilityNodeInfoCompat.ACTION_LONG_CLICK, null))
        }
        assertEquals(LagoonMenuView.Wedge.entries.toList(), tapped)
        assertEquals(LagoonMenuView.Wedge.entries.toList(), flicked)

        // Mirrored RTL/left-handed corner still keeps valid bounds
        lagoon.mirrored = true
        val mirroredNode = provider!!.createAccessibilityNodeInfo(0)!!
        mirroredNode.getBoundsInScreen(bounds)
        assertFalse(bounds.isEmpty)
    }

    @Test
    fun brushPuckAndDynamicsCurveAndLayersOpacityAccessibilityActionsWork() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()

            // BrushPuckView delegate
            var sizeUpdates = 0
            var toggledEraser = 0
            val puck = BrushPuckView(
                activity,
                onSizeChanged = { sizeUpdates++ },
                onOpacityChanged = {},
                onColorChanged = {},
                onToggleEraser = { toggledEraser++ },
                onScrubStateChanged = { _, _, _, _, _ -> },
            )
            assertTrue(puck.isFocusable)
            assertFalse(puck.contentDescription.isNullOrBlank())
            val initialState = ViewCompat.getStateDescription(puck)?.toString()
            assertFalse(initialState.isNullOrBlank())
            val startSize = puck.brushSizePx
            assertTrue(puck.performAccessibilityAction(AccessibilityNodeInfoCompat.ACTION_SCROLL_FORWARD, null))
            assertTrue(puck.brushSizePx > startSize)
            assertTrue(sizeUpdates > 0)
            assertFalse(ViewCompat.getStateDescription(puck).toString() == initialState)
            assertTrue(puck.performAccessibilityAction(AccessibilityNodeInfoCompat.ACTION_SCROLL_BACKWARD, null))
            assertEquals(startSize, puck.brushSizePx, 0.5f)
            assertTrue(puck.performAccessibilityAction(AccessibilityNodeInfoCompat.ACTION_CLICK, null))
            assertEquals(1, toggledEraser)

            // DynamicsCurveView delegate
            val curveView = DynamicsCurveView(activity)
            var curveCallbacks = 0
            curveView.onCurveChanged = { curveCallbacks++ }
            assertTrue(curveView.isFocusable)
            assertFalse(curveView.contentDescription.isNullOrBlank())
            assertFalse(ViewCompat.getStateDescription(curveView).isNullOrBlank())
            val firstCurve = curveView.curve
            assertTrue(curveView.performAccessibilityAction(AccessibilityNodeInfoCompat.ACTION_CLICK, null))
            assertFalse(curveView.curve == firstCurve)
            assertEquals(1, curveCallbacks)

            // LayersPanel ActiveOpacityTrackView delegate
            val canvas = ZoomableCanvasView(activity)
            var panelChanged = 0
            val layers = LayersPanel(activity, canvas) { panelChanged++ }
            val a11yLabel = activity.getString(R.string.active_layer_opacity_a11y)
            val track = collectViews(layers).firstOrNull { it.contentDescription == a11yLabel }
            assertNotNull("Expected ActiveOpacityTrackView with localized description", track)
            assertTrue(track!!.isFocusable)
            assertFalse(ViewCompat.getStateDescription(track).isNullOrBlank())
            assertTrue(track.performAccessibilityAction(AccessibilityNodeInfoCompat.ACTION_SCROLL_BACKWARD, null))
            assertTrue(canvas.viewModel.document.activeLayer.opacity < 1f)
            assertTrue(panelChanged > 0)
        } finally {
            controller.pause().stop().destroy()
            SessionWriter.awaitIdle()
        }
    }

    private fun verifyAllActivitiesForLocale(
        expectedLayersTitle: String,
        expectRtl: Boolean = false,
        fontScale: Float = 1.0f,
    ) {
        val prevScale = RuntimeEnvironment.getFontScale()
        RuntimeEnvironment.setFontScale(fontScale)
        try {
            val mainCtrl = Robolectric.buildActivity(MainActivity::class.java).setup()
            try {
                val main = mainCtrl.get()
                assertEquals(expectedLayersTitle, main.getString(R.string.layers_title))
                main.brushStudioModal.openFor(null, BrushSpec())
                val root = main.findViewById<View>(android.R.id.content)
                root.measure(
                    View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
                )
                root.layout(0, 0, 1080, 1920)
                if (expectRtl) {
                    assertEquals(View.LAYOUT_DIRECTION_RTL, root.layoutDirection)
                }
                assertTrue(main.canvasView.width > 0 && main.canvasView.height > 0)
                assertTrue(main.brushStudioModal.isOpen && main.brushStudioModal.width > 0)
                val minTargetPx = (48 * main.resources.displayMetrics.density).toInt()
                collectViews(root).filterIsInstance<ImageButton>().filter { it.isShown }.forEach { btn ->
                    assertFalse("Blank contentDescription on $btn", btn.contentDescription.isNullOrBlank())
                    assertTrue("Touch height ${btn.height} < $minTargetPx on $btn", btn.height >= minTargetPx)
                }
            } finally {
                mainCtrl.pause().stop().destroy()
                SessionWriter.awaitIdle()
            }

            for (cls in listOf(TitleActivity::class.java, SettingsActivity::class.java, ProjectLibraryActivity::class.java)) {
                val c = Robolectric.buildActivity(cls).setup()
                try {
                    val act = c.get()
                    val r = act.findViewById<View>(android.R.id.content)
                    r.measure(
                        View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
                    )
                    r.layout(0, 0, 1080, 1920)
                    assertTrue("${cls.simpleName} failed to lay out", r.width > 0 && r.height > 0)
                } finally {
                    c.pause().stop().destroy()
                }
            }
        } finally {
            RuntimeEnvironment.setFontScale(prevScale)
        }
    }

    @Test
    @Config(qualifiers = "es")
    fun spanishLocaleInflatesCleanly() = verifyAllActivitiesForLocale("Capas")

    @Test
    @Config(qualifiers = "fr")
    fun frenchLocaleInflatesCleanly() = verifyAllActivitiesForLocale("Calques")

    @Test
    @Config(qualifiers = "ar-rEG-ldrtl")
    fun arabicRtlLocaleInflatesCleanly() = verifyAllActivitiesForLocale("الطبقات", expectRtl = true)

    @Test
    @Config(qualifiers = "en-rUS")
    fun largeFontScaleInflatesAndKeepsTouchTargets() =
        verifyAllActivitiesForLocale("Layers", fontScale = 2.0f)
}
