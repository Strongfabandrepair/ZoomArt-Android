package com.example.zoomart

import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import androidx.core.widget.TextViewCompat
import com.example.zoomart.model.HudResponsivePolicy
import com.example.zoomart.model.SessionWriter
import com.example.zoomart.ui.glass.FloatingPanel
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
class CompactLayoutTest {
    private fun children(view: View): List<View> = listOf(view) +
        if(view is ViewGroup) (0 until view.childCount).flatMap { children(view.getChildAt(it)) } else emptyList()
    private fun checkCanvas(width: Int,height: Int, expectCompactLabels: Boolean = true) {
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity=controller.get()
            val root=activity.findViewById<View>(android.R.id.content)
            root.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY))
            root.layout(0,0,width,height)
            assertEquals(width,activity.canvasView.width)
            assertTrue(activity.canvasView.height>0)
            val buttons=children(root).filterIsInstance<ImageButton>().filter { it.isShown }
            assertTrue(buttons.isNotEmpty())
            val minimum=(48*activity.resources.displayMetrics.density).toInt()
            buttons.forEach { assertFalse(it.contentDescription.isNullOrBlank());assertTrue(it.height>=minimum) }

            val palette = activity.leftBrushPalette
            assertEquals(expectCompactLabels, palette.compactLabelModeForTest)
            val labels = palette.slotLabelViewsForTest()
            assertTrue(labels.isNotEmpty())
            val minFloorPx = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP,
                HudResponsivePolicy.LEFT_PALETTE_COMPACT_MIN_LABEL_SP.toFloat(),
                activity.resources.displayMetrics,
            ).toInt()
            for (tv in labels) {
                assertEquals(1, tv.maxLines)
                assertNull("Left toolbar labels must not ellipsize", tv.ellipsize)
                assertNotEquals(ViewGroup.LayoutParams.WRAP_CONTENT, tv.layoutParams.width)
                val innerW = (tv.width - tv.paddingLeft - tv.paddingRight).toFloat()
                assertTrue("Label '${tv.text}' must have non-zero bounded width", innerW > 0f)
                val textW = tv.paint.measureText(tv.text.toString())
                assertTrue("Label '${tv.text}' textW=$textW exceeds innerW=$innerW", textW <= innerW + 1f)
                if (expectCompactLabels) {
                    assertEquals(
                        TextViewCompat.AUTO_SIZE_TEXT_TYPE_UNIFORM,
                        TextViewCompat.getAutoSizeTextType(tv),
                    )
                    assertTrue(
                        "AutoSize min text size ${TextViewCompat.getAutoSizeMinTextSize(tv)} < $minFloorPx",
                        TextViewCompat.getAutoSizeMinTextSize(tv) >= minFloorPx - 1,
                    )
                    assertTrue("Rendered textSize ${tv.textSize} < floor $minFloorPx", tv.textSize >= minFloorPx - 1f)
                } else {
                    assertEquals(
                        TextViewCompat.AUTO_SIZE_TEXT_TYPE_NONE,
                        TextViewCompat.getAutoSizeTextType(tv),
                    )
                }
            }
        } finally { controller.pause().stop().destroy();SessionWriter.awaitIdle() }
    }
    @Test @Config(qualifiers="w360dp-h640dp-mdpi") fun phonePortrait() = checkCanvas(360,640, true)
    @Test @Config(qualifiers="w640dp-h360dp-land-mdpi") fun shortLandscape() = checkCanvas(640,360, true)
    @Test @Config(qualifiers="w411dp-h846dp-mdpi") fun note8Portrait() = checkCanvas(411,846, true)
    @Test @Config(qualifiers="w846dp-h411dp-land-mdpi") fun note8Landscape() = checkCanvas(846,411, true)
    @Test @Config(qualifiers="w720dp-h1152dp-mdpi") fun tabletPreservesFullSizeLabels() = checkCanvas(720,1152, false)
    @Test @Config(qualifiers="w320dp-h480dp-mdpi") fun narrowWindow() = checkCanvas(320,480, true)
    @Test @Config(qualifiers="ar-rEG-ldrtl-w360dp-h640dp-mdpi") fun rightToLeftWindow() = checkCanvas(360,640, true)

    @Test
    @Config(qualifiers="w360dp-h640dp-mdpi")
    fun safeDismissControlsFitCompactPhoneWithoutClippingOrOverlap() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            val root = activity.findViewById<View>(android.R.id.content)
            val minTap = (48 * activity.resources.displayMetrics.density).toInt()

            // FloatingPanel header X fits comfortably within 360dp compact phone width
            val blendShell = children(activity.overlay).filterIsInstance<FloatingPanel>().first { it.key == "BlendPanel" }
            blendShell.show()
            root.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, 360, 640)
            val closeBtn = blendShell.closeButtonForTest()!!
            assertTrue(closeBtn.isShown)
            assertTrue(closeBtn.width >= minTap)
            assertTrue(closeBtn.height >= minTap)
            assertTrue(blendShell.right <= 360)
            blendShell.dismissImmediately()

            // BrushStudioModal X + Cancel + Done remain in-bounds
            activity.brushStudioModal.openFor(null, activity.canvasView.viewModel.currentBrush)
            root.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, 360, 640)
            assertTrue(activity.brushStudioModal.closeButtonForTest().width >= minTap)
            assertTrue(activity.brushStudioModal.cancelButtonForTest().height >= minTap)
            assertTrue(activity.brushStudioModal.doneButtonForTest().height >= minTap)
            activity.brushStudioModal.cancelAndClose()

            // HudCustomizeModal X + Cancel + Done remain in-bounds
            activity.openHudCustomize()
            root.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, 360, 640)
            assertTrue(activity.hudCustomizeModal.closeButtonForTest().width >= minTap)
            assertTrue(activity.hudCustomizeModal.cancelButtonForTest().height >= minTap)
            assertTrue(activity.hudCustomizeModal.doneButtonForTest().height >= minTap)
            activity.hudCustomizeModal.cancelAndClose()
        } finally {
            controller.pause().stop().destroy()
            SessionWriter.awaitIdle()
        }
    }

    @Test
    @Config(qualifiers="w720dp-h1152dp-mdpi")
    fun tabletTopActionBarRendersQuickToolsAndAllLabelsWithoutEllipsis() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            val root = activity.findViewById<View>(android.R.id.content)
            root.measure(
                View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1152, View.MeasureSpec.EXACTLY),
            )
            root.layout(0, 0, 720, 1152)

            val dock = children(activity.overlay).filterIsInstance<FloatingPanel>().first { it.key == "Dock" }
            val labels = children(dock).filterIsInstance<androidx.appcompat.widget.AppCompatTextView>().filter { it.isShown }
            val quickToolsLabel = labels.firstOrNull { it.text?.toString() == activity.getString(R.string.dock_quick_tools) }
            assertNotNull("Tablet top bar must contain full 'Quick Tools' label", quickToolsLabel)
            for (tv in labels) {
                assertNull("Tablet top bar label '${tv.text}' must not ellipsize", tv.ellipsize)
                val innerW = (tv.width - tv.paddingLeft - tv.paddingRight).toFloat()
                assertTrue("Top bar label '${tv.text}' width=$innerW collapsed", innerW > 0f)
                val measured = tv.paint.measureText(tv.text.toString())
                assertTrue("Top bar label '${tv.text}' measured=$measured exceeds innerW=$innerW", measured <= innerW + 1.5f)
            }
        } finally {
            controller.pause().stop().destroy()
            SessionWriter.awaitIdle()
        }
    }
}
