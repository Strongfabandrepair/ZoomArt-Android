package com.example.zoomart

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.test.core.app.ApplicationProvider
import com.example.zoomart.model.BrushLibraryCatalog
import com.example.zoomart.model.BrushSpec
import com.example.zoomart.model.HudConfig
import com.example.zoomart.model.HudConfigCodec
import com.example.zoomart.model.HudPlacement
import com.example.zoomart.model.HudPreferencesStore
import com.example.zoomart.model.HudSurface
import com.example.zoomart.model.LagoonWedgeId
import com.example.zoomart.model.PuckCenterAction
import com.example.zoomart.model.QuickToolsConfig
import com.example.zoomart.model.SessionWriter
import com.example.zoomart.model.TopPillItemId
import com.example.zoomart.ui.HudCustomizeContentView
import com.example.zoomart.ui.LagoonMenuView
import com.example.zoomart.ui.ZoomableCanvasView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HudCustomizationAndQuickToolsTest {

    private lateinit var ctx: Context

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        HudPreferencesStore.reset(ctx)
    }

    private fun collectViews(root: View): List<View> = listOf(root) +
        if (root is ViewGroup) (0 until root.childCount).flatMap { collectViews(root.getChildAt(it)) } else emptyList()

    private fun measureAndLayout(activity: MainActivity, w: Int = 1080, h: Int = 1920) {
        val root = activity.findViewById<View>(android.R.id.content)
        root.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, w, h)
    }

    @Test
    fun defaultTopPillRestoresUndoRedoSelectAndOpensQuickToolsPopover() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val main = controller.get()
            measureAndLayout(main)
            val allViews = collectViews(main.overlay)
            val buttons = allViews.filterIsInstance<ImageButton>()

            fun chip(resId: Int): ImageButton? {
                val expected = main.getString(resId)
                return buttons.firstOrNull { it.contentDescription?.toString() == expected }
            }

            assertNotNull("Expected Quick Tools chip on top pill", chip(R.string.dock_quick_tools))
            val undo = chip(R.string.dock_undo)
            val redo = chip(R.string.dock_redo)
            val select = chip(R.string.dock_select)
            val layers = chip(R.string.dock_layers)
            val delete = chip(R.string.dock_delete)
            val more = chip(R.string.more_tools)
            assertNotNull("Expected Undo chip", undo)
            assertNotNull("Expected Redo chip", redo)
            assertNotNull("Expected Select chip", select)
            assertNotNull("Expected Layers chip", layers)
            assertNotNull("Expected contextual Delete chip", delete)
            assertNotNull("Expected More chip", more)

            // Contextual Delete stays hidden outside SELECT mode, appears inside SELECT mode.
            assertEquals(View.GONE, (delete!!.parent as View).visibility)
            select!!.performClick()
            assertEquals(ZoomableCanvasView.Tool.SELECT, main.canvasView.tool)
            assertEquals(View.VISIBLE, (delete.parent as View).visibility)

            // Tapping Quick Tools opens QuickToolsPopoverView (NOT BrushStudioModal directly).
            val quickBtn = chip(R.string.dock_quick_tools)!!
            quickBtn.performClick()
            assertTrue("Expected QuickToolsPopoverView open", main.quickToolsPopover.isOpen)
            assertFalse("BrushStudioModal must not open directly on Quick Tools tap", main.brushStudioModal.isOpen)

            // Secondary "Edit / Brush Studio" inside popover opens BrushStudioModal.
            val studioBtn = collectViews(main.quickToolsPopover)
                .filterIsInstance<TextView>()
                .first { it.text?.toString() == main.getString(R.string.quick_tools_edit_studio) }
            studioBtn.performClick()
            assertFalse(main.quickToolsPopover.isOpen)
            assertTrue("Expected BrushStudioModal to open from secondary button", main.brushStudioModal.isOpen)
        } finally {
            controller.pause().stop().destroy()
            SessionWriter.awaitIdle()
        }
    }

    @Test
    fun quickToolsRecentRankingRecencyDecayAndPinReorderingPersistAcrossRecreation() {
        val now = 1_700_000_000_000L
        var qt = QuickToolsConfig()
        // Heavy stale usage (48 hours ago -> decayed by 0.25) vs. fresh frequent tool
        qt = qt.recordUsage("charcoal", nowMs = now - QuickToolsConfig.HALF_LIFE_MS.toLong() * 2)
        qt = qt.recordUsage("charcoal", nowMs = now - QuickToolsConfig.HALF_LIFE_MS.toLong() * 2)
        qt = qt.recordUsage("inking_pen", nowMs = now - 5_000L)
        qt = qt.recordUsage("inking_pen", nowMs = now - 2_000L)
        qt = qt.recordUsage("watercolor_wash", nowMs = now - 1_000L)
        val ranked = qt.rankedRecentAndFrequent(BrushLibraryCatalog.builtInPresets, nowMs = now)
        assertEquals(QuickToolsConfig.DEFAULT_RECENT_COUNT, ranked.size)
        assertEquals("inking_pen", ranked.first().id)

        // Count stays clamped to [4, 8]
        assertEquals(4, qt.withRecentCount(1).recentCount)
        assertEquals(8, qt.withRecentCount(20).recentCount)
        qt = qt.withRecentCount(7)
        qt = qt.togglePin("soft_airbrush")
        assertTrue(qt.isPinned("soft_airbrush"))
        val pinCount = qt.pinnedPresetIds.size
        qt = qt.movePinned(pinCount - 1, 0)
        assertEquals("soft_airbrush", qt.pinnedPresetIds.first())

        val cfg = HudConfig.default().copy(quickTools = qt)
        val roundTripped = HudConfigCodec.fromJson(HudConfigCodec.toJson(cfg))
        assertEquals(7, roundTripped.quickTools.recentCount)
        assertEquals("soft_airbrush", roundTripped.quickTools.pinnedPresetIds.first())
        assertTrue(roundTripped.quickTools.usageStats["inking_pen"]!!.count == 2)

        // Recreate MainActivity and confirm saved QuickTools + open popover survive process state
        HudPreferencesStore.save(ctx, roundTripped)
        val saved = Bundle()
        val c1 = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val m1 = c1.get()
            measureAndLayout(m1)
            m1.toggleQuickToolsPopover()
            assertTrue(m1.quickToolsPopover.isOpen)
            c1.saveInstanceState(saved)
        } finally {
            c1.pause().stop().destroy()
            SessionWriter.awaitIdle()
        }

        val c2 = Robolectric.buildActivity(MainActivity::class.java, Intent()).create(saved).start().resume().visible()
        try {
            val m2 = c2.get()
            measureAndLayout(m2)
            assertEquals(7, m2.hudConfig.quickTools.recentCount)
            assertEquals("soft_airbrush", m2.hudConfig.quickTools.pinnedPresetIds.first())
            assertTrue("QuickToolsPopoverView must stay open after recreation", m2.quickToolsPopover.isOpen)
        } finally {
            c2.pause().stop().destroy()
            SessionWriter.awaitIdle()
        }
    }

    @Test
    fun fullFourSurfaceHudCustomizationSupportsPlacementReorderLockoutGuardAndReset() {
        var cfg = HudConfig.default()
        // Anti-lockout: Top Pill MORE cannot leave HUD
        val lockedAttempt = cfg.setPlacement(HudSurface.TOP_PILL, TopPillItemId.MORE.name, HudPlacement.HIDDEN)
        assertEquals(
            HudPlacement.HUD,
            lockedAttempt.topPill.first { it.id == TopPillItemId.MORE.name }.placement,
        )
        assertTrue(cfg.isPlacementLocked(HudSurface.TOP_PILL, TopPillItemId.MORE.name))

        // Anti-lockout: Lagoon UI_TOGGLE cannot be hidden
        val lagoonLock = cfg.setPlacement(HudSurface.LAGOON, LagoonWedgeId.UI_TOGGLE.name, HudPlacement.HIDDEN)
        assertEquals(
            HudPlacement.HUD,
            lagoonLock.lagoonWedges.first { it.id == LagoonWedgeId.UI_TOGGLE.name }.placement,
        )

        // Move Undo to Modal and reorder Lagoon wedges & Puck action
        cfg = cfg.setPlacement(HudSurface.TOP_PILL, TopPillItemId.UNDO.name, HudPlacement.MODAL)
            .moveItem(HudSurface.TOP_PILL, 2, 1)
            .setPlacement(HudSurface.LAGOON, LagoonWedgeId.FILE_CANVAS.name, HudPlacement.HIDDEN)
            .copy(leftPaletteVisible = false, puckCenterAction = PuckCenterAction.QUICK_TOOLS)
            .normalized()

        HudPreferencesStore.save(ctx, cfg)
        val c = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val main = c.get()
            measureAndLayout(main)
            assertEquals(View.GONE, main.leftBrushPalette.visibility)
            assertTrue(main.lagoonMenu.visibleWedges.none { it == com.example.zoomart.ui.LagoonMenuView.Wedge.FILE_CANVAS })
            val undoOnStrip = collectViews(main.overlay)
                .filterIsInstance<ImageButton>()
                .firstOrNull { it.isShown && it.contentDescription == main.getString(R.string.dock_undo) }
            assertEquals("Moved Undo to MODAL should remove it from Top Pill HUD", null, undoOnStrip)

            // Open HUD Customize modal and reset Top Pill tab
            main.openHudCustomize(HudSurface.TOP_PILL)
            assertTrue(main.hudCustomizeModal.isOpen)
            val resetSurfaceBtn = collectViews(main.hudCustomizeModal)
                .filterIsInstance<TextView>()
                .first { it.text?.toString() == main.getString(R.string.hud_reset_surface) }
            resetSurfaceBtn.performClick()
            assertEquals(
                HudPlacement.HUD,
                main.hudConfig.topPill.first { it.id == TopPillItemId.UNDO.name }.placement,
            )

            // Reset All restores Left Palette visibility, Lagoon wedges, and Puck center action
            val resetAllBtn = collectViews(main.hudCustomizeModal)
                .filterIsInstance<TextView>()
                .first { it.text?.toString() == main.getString(R.string.hud_reset_all) }
            resetAllBtn.performClick()
            assertTrue(main.hudConfig.leftPaletteVisible)
            assertEquals(View.VISIBLE, main.leftBrushPalette.visibility)
            assertEquals(PuckCenterAction.TOGGLE_ERASER, main.hudConfig.puckCenterAction)
        } finally {
            c.pause().stop().destroy()
            SessionWriter.awaitIdle()
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-mdpi")
    fun compactPhoneWidthKeepsTopPillAndPopoversUnclippedAndMin48dp() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val main = controller.get()
            measureAndLayout(main, 360, 640)
            val minTap = (48 * main.resources.displayMetrics.density).toInt()
            collectViews(main.overlay).filterIsInstance<ImageButton>().filter { it.isShown }.forEach { btn ->
                assertFalse(btn.contentDescription.isNullOrBlank())
                assertTrue("Chip width ${btn.width} < $minTap", btn.width >= minTap)
                assertTrue("Chip height ${btn.height} < $minTap", btn.height >= minTap)
            }

            main.toggleQuickToolsPopover()
            measureAndLayout(main, 360, 640)
            assertTrue(main.quickToolsPopover.isOpen)
            val paneInfo = AccessibilityNodeInfoCompat.obtain()
            val card = (main.quickToolsPopover.getChildAt(0))
            ViewCompat.getAccessibilityDelegate(card)!!.onInitializeAccessibilityNodeInfo(card, paneInfo)
            assertEquals(main.getString(R.string.quick_tools_title), paneInfo.paneTitle?.toString())
            assertTrue(card.right <= 360)
            assertTrue(card.bottom <= 640)

            main.openHudCustomize(HudSurface.BRUSH_PUCK)
            measureAndLayout(main, 360, 640)
            assertTrue(main.hudCustomizeModal.isOpen)
            assertTrue(main.hudCustomizeModal.contentView.width <= 360)
            assertTrue(main.hudCustomizeModal.contentView.height <= 640)
        } finally {
            controller.pause().stop().destroy()
            SessionWriter.awaitIdle()
        }
    }

    @Test
    @Config(qualifiers = "ar-rEG-ldrtl-w360dp-h640dp-mdpi")
    fun rtlCompactAndLargeFontScaleRemainAccessibleAndClamped() {
        val prevScale = RuntimeEnvironment.getFontScale()
        RuntimeEnvironment.setFontScale(2.0f)
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val main = controller.get()
            measureAndLayout(main, 360, 640)
            val root = main.findViewById<View>(android.R.id.content)
            assertEquals(View.LAYOUT_DIRECTION_RTL, root.layoutDirection)
            main.toggleQuickToolsPopover()
            measureAndLayout(main, 360, 640)
            val card = main.quickToolsPopover.getChildAt(0)
            assertTrue("RTL popover must stay in bounds (left=${card.left})", card.left >= 0)
            assertTrue("RTL popover must stay in bounds (right=${card.right})", card.right <= 360)
            val minTap = (48 * main.resources.displayMetrics.density).toInt()
            collectViews(main.overlay).filterIsInstance<ImageButton>().filter { it.isShown }.forEach { btn ->
                assertFalse("Missing contentDescription at 200% fontScale", btn.contentDescription.isNullOrBlank())
                assertTrue("Touch height ${btn.height} < $minTap", btn.height >= minTap)
            }
        } finally {
            RuntimeEnvironment.setFontScale(prevScale)
            controller.pause().stop().destroy()
            SessionWriter.awaitIdle()
        }
    }

    @Test
    fun allFourLocalesHaveExactStringPlaceholderParityAndLocalizedUserGuides() {
        val resRoot = File("src/main/res").let { if (it.exists()) it else File("app/src/main/res") }
        assertTrue("Expected res dir at ${resRoot.absolutePath}", resRoot.exists())

        fun parseStringPlaceholders(files: List<File>): Map<String, List<String>> {
            val out = LinkedHashMap<String, List<String>>()
            val placeholderRegex = Regex("%(?:\\d+\\$)?[\\d.]*[sdf]")
            val factory = XmlPullParserFactory.newInstance()
            for (file in files) {
                val parser = factory.newPullParser()
                file.bufferedReader(Charsets.UTF_8).use { reader ->
                    parser.setInput(reader)
                    var ev = parser.eventType
                    while (ev != XmlPullParser.END_DOCUMENT) {
                        if (ev == XmlPullParser.START_TAG && parser.name == "string") {
                            val name = parser.getAttributeValue(null, "name")
                            val sb = StringBuilder()
                            var inner = parser.next()
                            var depth = 1
                            while (depth > 0 && inner != XmlPullParser.END_DOCUMENT) {
                                when (inner) {
                                    XmlPullParser.START_TAG -> depth++
                                    XmlPullParser.END_TAG -> depth--
                                    XmlPullParser.TEXT, XmlPullParser.CDSECT -> sb.append(parser.text)
                                }
                                if (depth > 0) inner = parser.next()
                            }
                            if (name != null) {
                                val placeholders = placeholderRegex.findAll(sb.toString()).map { it.value }.toList()
                                out[name] = placeholders
                            }
                        }
                        ev = parser.next()
                    }
                }
            }
            return out
        }

        val baseFiles = File(resRoot, "values").listFiles { _, name ->
            name.endsWith(".xml") && name != "colors.xml" && name != "studio_theme.xml" && name != "styles.xml"
        }!!.toList()
        val baseMap = parseStringPlaceholders(baseFiles)
        assertTrue(baseMap.containsKey("quick_tools_title"))
        assertTrue(baseMap.containsKey("limit_depth_reached"))

        for (localeDir in listOf("values-es", "values-fr", "values-ar")) {
            val locFile = File(resRoot, "$localeDir/strings.xml")
            assertTrue("Missing $localeDir/strings.xml", locFile.exists())
            val locMap = parseStringPlaceholders(listOf(locFile))
            val missing = baseMap.keys - locMap.keys
            assertTrue("Missing keys in $localeDir: $missing", missing.isEmpty())
            for ((k, expectedPh) in baseMap) {
                assertEquals("Placeholder mismatch for $k in $localeDir", expectedPh, locMap[k])
            }
        }

        // Verify offline UserGuideActivity resolves all 4 packaged markdown files cleanly
        val prevQualifiers = RuntimeEnvironment.getQualifiers()
        try {
            for ((tag, expectedHeading) in listOf(
                "en" to "Your first drawing",
                "es" to "Tu primer dibujo",
                "fr" to "Votre premier dessin",
                "ar" to "رسمتك الأولى",
            )) {
                RuntimeEnvironment.setQualifiers(if (tag == "ar") "ar-rEG-ldrtl" else tag)
                val guide = Robolectric.buildActivity(UserGuideActivity::class.java).setup()
                try {
                    val labels = collectViews(guide.get().window.decorView)
                        .filterIsInstance<TextView>()
                        .map { it.text.toString() }
                    assertTrue("Expected localized heading '$expectedHeading' for locale=$tag", labels.contains(expectedHeading))
                    assertFalse("Unrendered markdown '**' in locale=$tag guide", labels.any { it.contains("**") })
                } finally {
                    guide.pause().stop().destroy()
                }
            }
        } finally {
            RuntimeEnvironment.setQualifiers(prevQualifiers)
        }
    }

    @Test
    fun hudModalFooterLagoonHubModalDrawerPuckOrderAndFullscreenReconcileWork() {
        fun bottomRelativeTo(child: View, ancestor: View): Int {
            var top = child.top
            var p = child.parent
            while (p is View && p !== ancestor) {
                top += p.top
                p = p.parent
            }
            return top + child.height
        }

        // 1. HudCustomizeModal & Settings AlertDialog content keep Reset Surface, Reset All, and Done visible at 200% fontScale
        val prevScale = RuntimeEnvironment.getFontScale()
        RuntimeEnvironment.setFontScale(2.0f)
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val main = controller.get()
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            main.openHudCustomize(HudSurface.BRUSH_PUCK)
            measureAndLayout(main, 360, 640)
            val card = main.hudCustomizeModal.contentView
            assertTrue("Footer buttons must stay within modal height", card.bottom <= 640)
            for (resId in listOf(R.string.hud_reset_surface, R.string.hud_reset_all, R.string.done_action)) {
                val btn = collectViews(card).filterIsInstance<TextView>().first { it.text?.toString() == main.getString(resId) }
                val btnBottom = bottomRelativeTo(btn, card)
                assertTrue("${btn.text} clipped below modal bottom ($btnBottom > ${card.height})", btnBottom <= card.height)
                assertTrue("${btn.text} zero height", btn.height > 0)
            }
            main.hudCustomizeModal.close()

            // Verify standalone AlertDialog-style UNSPECIFIED height measurement (SettingsActivity flow)
            val standalone = HudCustomizeContentView(
                context = main,
                initialConfig = HudConfig.default(),
                initialSurface = HudSurface.TOP_PILL,
                onApplyConfig = { _, _ -> },
                onClose = {},
            )
            standalone.measure(
                View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            )
            standalone.layout(0, 0, standalone.measuredWidth, standalone.measuredHeight)
            for (resId in listOf(R.string.hud_reset_surface, R.string.hud_reset_all, R.string.done_action)) {
                val btn = collectViews(standalone).filterIsInstance<TextView>().first { it.text?.toString() == main.getString(resId) }
                val btnBottom = bottomRelativeTo(btn, standalone)
                assertTrue("Standalone dialog ${btn.text} clipped ($btnBottom > ${standalone.height})", btnBottom <= standalone.height)
                assertTrue("Standalone dialog ${btn.text} zero height", btn.height > 0)
            }

            // 2. Lagoon ExploreByTouchHelper keeps center UI_TOGGLE node accessible even when UI_TOGGLE is MODAL
            val customCfg = HudConfig.default()
                .setPlacement(HudSurface.LAGOON, LagoonWedgeId.UI_TOGGLE.name, HudPlacement.MODAL)
                .setPlacement(HudSurface.LEFT_PALETTE, com.example.zoomart.model.LeftPaletteItemId.PENCILS.name, HudPlacement.MODAL)
                .copy(leftPaletteVisible = false)
                .normalized()
            main.applyHudConfig(customCfg, persist = false)
            val decor = main.window.decorView
            decor.measure(
                View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(470, View.MeasureSpec.EXACTLY),
            )
            decor.layout(0, 0, 320, 470)
            val helper = main.lagoonMenu.accessibilityHelperForTest()
            val ids = ArrayList<Int>()
            val m = helper.javaClass.getDeclaredMethod("getVisibleVirtualViews", MutableList::class.java)
            m.isAccessible = true
            m.invoke(helper, ids)
            assertTrue(ids.contains(LagoonMenuView.Wedge.UI_TOGGLE.ordinal))
            val hubNode = helper.getAccessibilityNodeProvider(main.lagoonMenu)!!
                .createAccessibilityNodeInfo(LagoonMenuView.Wedge.UI_TOGGLE.ordinal)!!
            assertFalse(hubNode.contentDescription.isNullOrBlank())
            val hubRect = android.graphics.Rect()
            hubNode.getBoundsInScreen(hubRect)
            assertFalse("Center hub bounds on screen must stay non-empty when UI_TOGGLE is MODAL", hubRect.isEmpty)

            // Verify standalone LagoonMenuView as well
            val standaloneLagoon = LagoonMenuView(main, {}, {}).apply {
                visibleWedges = customCfg.lagoonWedges
                    .filter { it.placement == HudPlacement.HUD }
                    .mapNotNull { runCatching { LagoonMenuView.Wedge.valueOf(it.id) }.getOrNull() }
                val spec = View.MeasureSpec.makeMeasureSpec(288, View.MeasureSpec.EXACTLY)
                measure(spec, spec)
                layout(0, 0, 288, 288)
            }
            val saHelper = standaloneLagoon.accessibilityHelperForTest()
            val saIds = ArrayList<Int>()
            m.invoke(saHelper, saIds)
            assertTrue(saIds.contains(LagoonMenuView.Wedge.UI_TOGGLE.ordinal))
            val saHub = saHelper.getAccessibilityNodeProvider(standaloneLagoon)!!
                .createAccessibilityNodeInfo(LagoonMenuView.Wedge.UI_TOGGLE.ordinal)!!
            assertFalse(saHub.contentDescription.isNullOrBlank())
            val saScreenRect = android.graphics.Rect()
            saHub.getBoundsInScreen(saScreenRect)
            assertFalse("Center hub screen bounds must stay non-empty when UI_TOGGLE is MODAL", saScreenRect.isEmpty)

            // 3. LeftBrushPaletteView modal drawer stays visible even when leftPaletteVisible == false
            assertEquals(View.GONE, main.leftBrushPalette.visibility)
            main.leftBrushPalette.toggleDrawer(com.example.zoomart.model.BrushCategory.PENCILS)
            assertTrue(main.leftBrushPalette.drawerOpen)
            assertEquals(View.VISIBLE, main.leftBrushPalette.visibility)
            main.leftBrushPalette.setDrawerOpen(false)
            assertEquals(View.GONE, main.leftBrushPalette.visibility)

            // 4. Fullscreen Hide keeps config changes hidden until SHOW, then reconciles them cleanly
            main.toggleAllUiPalettes() // HIDE
            assertTrue(main.overlay.allPalettesHidden)
            main.applyHudConfig(
                main.hudConfig.copy(leftPaletteVisible = true).normalized(),
                persist = false,
            )
            assertEquals("Left palette must stay hidden while fullscreen active", View.GONE, main.leftBrushPalette.visibility)
            main.toggleAllUiPalettes() // SHOW
            assertFalse(main.overlay.allPalettesHidden)
            assertEquals("Config change during fullscreen must apply on SHOW", View.VISIBLE, main.leftBrushPalette.visibility)

            // 5. BrushPuckView reorders badge hit targets when QUICK_MENU is moved before MODE_TOGGLE
            val puck = main.brushPuck
            measureAndLayout(main, 1080, 1920)
            val reorderedPuckCfg = main.hudConfig
                .setPlacement(HudSurface.BRUSH_PUCK, com.example.zoomart.model.BrushPuckItemId.QUICK_MENU.name, HudPlacement.HUD)
                .moveItem(HudSurface.BRUSH_PUCK, 2, 0)
            main.applyHudConfig(reorderedPuckCfg, persist = false)
            var quickTapped = 0
            puck.onQuickActionTap = { quickTapped++ }
            val topLeftOffset = puck.width * 0.5f - (48f * main.resources.displayMetrics.density) * 0.72f
            val ev = android.view.MotionEvent.obtain(
                100L, 100L, android.view.MotionEvent.ACTION_DOWN, topLeftOffset, topLeftOffset, 0,
            )
            assertTrue(puck.onTouchEvent(ev))
            ev.recycle()
            assertEquals("Moving QUICK_MENU to index 0 must move its tap target to top-left badge slot", 1, quickTapped)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        } finally {
            RuntimeEnvironment.setFontScale(prevScale)
            controller.pause().stop().destroy()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            SessionWriter.awaitIdle()
        }
    }
}
