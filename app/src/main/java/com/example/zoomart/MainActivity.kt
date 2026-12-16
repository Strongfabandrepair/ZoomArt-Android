package com.example.zoomart

import android.annotation.SuppressLint
import android.content.ComponentCallbacks2
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.AtomicFile
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import com.example.zoomart.export.MediaSaver
import java.io.File
import com.example.zoomart.export.PngExporter
import com.example.zoomart.export.ZoomVideoExporter
import com.example.zoomart.model.BrushCategory
import com.example.zoomart.model.BrushLibraryCatalog
import com.example.zoomart.model.BrushPreset
import com.example.zoomart.model.BrushPresets
import com.example.zoomart.model.CrashGuard
import com.example.zoomart.model.DocumentCodec
import com.example.zoomart.model.DocumentLimits
import com.example.zoomart.model.DrawingViewModel
import com.example.zoomart.model.EraserMode
import com.example.zoomart.model.GuideMode
import com.example.zoomart.model.HudConfig
import com.example.zoomart.model.HudPlacement
import com.example.zoomart.model.HudPreferencesStore
import com.example.zoomart.model.HudResponsivePolicy
import com.example.zoomart.model.HudSurface
import com.example.zoomart.model.LagoonWedgeId
import com.example.zoomart.model.LeftPaletteItemId
import com.example.zoomart.model.PresetToolMode
import com.example.zoomart.model.PuckCenterAction
import com.example.zoomart.model.TopPillItemId
import com.example.zoomart.ui.BlendPanel
import com.example.zoomart.ui.BrushPanel
import com.example.zoomart.ui.BrushPuckView
import com.example.zoomart.ui.BrushStudioModal
import com.example.zoomart.ui.BrushTextureCache
import com.example.zoomart.ui.ColorPickerDialog
import com.example.zoomart.ui.ColorWheelView
import com.example.zoomart.ui.HudCustomizeModal
import com.example.zoomart.ui.ImagePanel
import com.example.zoomart.ui.LagoonMenuView
import com.example.zoomart.ui.LayersPanel
import com.example.zoomart.ui.LeftBrushPaletteView
import com.example.zoomart.ui.PinsPanel
import com.example.zoomart.ui.QuickToolsPopoverView
import com.example.zoomart.ui.ShapesPanel
import com.example.zoomart.ui.ZoomableCanvasView
import com.example.zoomart.ui.glass.BackdropSnapshotter
import com.example.zoomart.ui.glass.Brand
import com.example.zoomart.ui.glass.FloatingPanel
import com.example.zoomart.ui.glass.GlassStyle
import com.example.zoomart.ui.glass.OverlayLayer
import com.example.zoomart.ui.glass.Springs
import com.example.zoomart.ui.glass.StudioOverlayTokens
import com.example.zoomart.ui.glass.ToolbarVisibilityState
import java.io.FileOutputStream
import kotlin.math.max

/**
 * U-overhaul (0.6.0): the activity content is now a full-bleed FrameLayout
 * with the canvas at the bottom and the glass OverlayLayer (floating dock
 * + draggable panels) as a sibling ABOVE it. The flat bottom toolbar strip
 * became a floating, rounded, frosted dock (same buttons, same labels);
 * every panel sits in a FloatingPanel shell with a drag handle, backdrop
 * snapshot blur (API 31+) and spring micro-animations. Auto-hide: stylus
 * strokes/pinches slide the panels away and fade the dock; they spring
 * back ~600 ms after the last gesture (OverlayLayer + AutoHideStateMachine).
 */
class MainActivity : AppCompatActivity() {

    lateinit var canvasView: ZoomableCanvasView
        private set

    /** U-overhaul: exposed for the Robolectric glass tests (same module). */
    internal lateinit var overlay: OverlayLayer
        private set
    private val shellOf = HashMap<View, FloatingPanel>()

    private lateinit var brushPanel: BrushPanel
    private lateinit var layersPanel: LayersPanel
    private lateinit var pinsPanel: PinsPanel
    private lateinit var shapesPanel: ShapesPanel
    private lateinit var blendPanel: BlendPanel
    private lateinit var imagePanel: ImagePanel
    internal lateinit var lagoonMenu: LagoonMenuView
        private set
    internal lateinit var brushPuck: BrushPuckView
        private set
    internal lateinit var leftBrushPalette: LeftBrushPaletteView
        private set
    internal lateinit var leftRailRestoreTab: TextView
        private set
    internal val toolbarVisibility = ToolbarVisibilityState()
    private var leftRailAnimGen = 0
    internal lateinit var brushStudioModal: BrushStudioModal
        private set
    internal lateinit var quickToolsPopover: QuickToolsPopoverView
        private set
    internal lateinit var hudCustomizeModal: HudCustomizeModal
        private set
    internal lateinit var activeModeBadge: TextView
        private set
    internal var hudConfig: HudConfig = HudConfig.default()
        private set
    private val customPresets = ArrayList<BrushPreset>()
    private var lastNonEraserPreset: BrushPreset = BrushLibraryCatalog.builtInPresets.first()
    private var preEraserSpec: com.example.zoomart.model.BrushSpec? = null
    /** v0.7.0: customizable top pill icon strip — every control is a >=48dp line-icon chip. */
    private val stripChips = LinkedHashMap<String, ImageButton>()
    private val stripChipContainers = LinkedHashMap<String, FrameLayout>()
    private val stripIconWells = HashMap<String, View>()
    private val stripLabels = LinkedHashMap<String, TextView>()
    private val stripDots = HashMap<String, View>()
    private lateinit var toolStripRow: LinearLayout
    internal lateinit var dockPanel: FloatingPanel
        private set
    private var toolStripVertical: Boolean = false
    private val reportedLimits = HashSet<Pair<DocumentLimits.LimitKind, DocumentLimits.LimitSeverity>>()

    private val mainHandler = Handler(Looper.getMainLooper())
    private var exportRunning = false
    private var crashHandler: Thread.UncaughtExceptionHandler? = null
    private lateinit var backdropSnapshotter: BackdropSnapshotter

    private val sessionFile: File
        get() = File(filesDir, "zoomart_session.json")

    private val crashFile: File
        get() = File(filesDir, "zoomart_crash_session.json")

    private val importLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? -> uri?.let { importImage(it) } }

    private var snapshotPending = false
    private val pendingSnapshotRunnable = Runnable {
        if (snapshotPending) {
            snapshotPending = false
            flushJournalSnapshotNow()
        }
    }
    private val stripLastActive = HashMap<String, Boolean>()
    private val stripLastEnabled = HashMap<String, Boolean>()
    private val stripActiveDrawables = HashMap<String, android.graphics.drawable.Drawable>()
    private var stripLastDeleteVisible: Boolean? = null
    private var lastModeBadgeText: String? = null
    private var lastModeBadgeAccented: Boolean? = null
    private var lastModeBadgeWarningColor: Boolean? = null

    private val autosaveRunnable = object : Runnable {
        override fun run() {
            if (!::canvasView.isInitialized || !canvasView.isDrawing) {
                queueSessionSave()
            }
            scheduleAutosave()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        canvasView = ZoomableCanvasView(this)
        val workspace=getSharedPreferences("workspace_ui",MODE_PRIVATE)
        val symValues = DrawingViewModel.Symmetry.entries
        canvasView.viewModel.symmetry = symValues[workspace.getInt("symmetry", 0).coerceIn(0, symValues.lastIndex)]
        canvasView.viewModel.radialSymmetryAxes = workspace.getInt("radial_axes", 6).coerceIn(2, 16)
        canvasView.viewModel.predictiveStrokeLevel = workspace.getInt("predictive_level", 0).coerceIn(0, 5)
        val smoothing=workspace.getInt("stabilizer",0).coerceIn(0,3)
        canvasView.viewModel.lazyEnabled=smoothing>0
        canvasView.viewModel.lazyBrush.mode=com.example.zoomart.model.LazyBrush.Mode.values()[
            workspace.getInt("stabilizer_mode",(smoothing-1).coerceAtLeast(0)).coerceIn(0,2)]
        canvasView.viewModel.lazyBrush.radiusScreen=workspace.getFloat("stabilizer_radius",60f).coerceIn(0f,200f)

        // Load saved Custom Brush Studio presets + persisted HUD customization
        AppSettings.getCustomBrushPresetsJson(this)?.let { raw ->
            customPresets.clear()
            customPresets.addAll(BrushPreset.listFromJson(raw))
        }
        hudConfig = HudPreferencesStore.load(this)
        canvasView.viewModel.eraserMode = AppSettings.getEraserMode(this)
        toolbarVisibility.leftRailHidden = AppSettings.getLeftToolbarHidden(this)
        brushPanel = BrushPanel(
            this,
            // v0.7.0: selecting a preset resets erase (smart switch back to draw).
            { brush ->
                val vm = canvasView.viewModel
                vm.selectBrushPreset(brush)
                canvasView.tool = ZoomableCanvasView.Tool.DRAW
                val matched = BrushLibraryCatalog.builtInPresets.plus(customPresets)
                    .firstOrNull { it.spec == brush }
                if (matched != null) {
                    vm.activePresetId = matched.id
                    vm.activeBrushDisplayName = null
                    if (::leftBrushPalette.isInitialized) leftBrushPalette.activePresetId = matched.id
                    recordPresetUsage(matched.id)
                } else {
                    vm.activePresetId = ""
                    vm.activeBrushDisplayName = brushPanel.selectedBrushName.takeIf { it.isNotBlank() }
                    if (::leftBrushPalette.isInitialized) leftBrushPalette.activePresetId = ""
                }
                updateSwatch()
                syncBrushPuck()
                updateStripStates()
            },
            { radius ->
                canvasView.viewModel.eraserRadiusWorld = radius
                canvasView.requestSceneRepaint()
            },
            // P3.2: lazy stabilizer toggle + rope radius (screen px)
            { on, radius ->
                canvasView.viewModel.lazyEnabled = on
                canvasView.viewModel.lazyBrush.radiusScreen = radius
                saveDrawingAids()
            },
            { mode -> applyEraserMode(mode, persist = true) },
        )
        layersPanel = LayersPanel(this, canvasView) { refreshToolbar() }
        pinsPanel = PinsPanel(this, canvasView) { refreshToolbar() }
        // P3.1/P3.3: arming a shape type or opening the Blend panel switches
        // the canvas tool so the next stylus gesture draws/smudges
        shapesPanel = ShapesPanel(
            context = this,
            vm = canvasView.viewModel,
            onArmed = {
                canvasView.tool = ZoomableCanvasView.Tool.SHAPE
                canvasView.requestSceneRepaint()
                updateStripStates()
            },
            onDone = {
                canvasView.tool = ZoomableCanvasView.Tool.SHAPE
                shellOf[shapesPanel]?.dismissImmediately()
                canvasView.requestSceneRepaint()
                refreshToolbar()
            },
            onCancel = { cancelShapesPanel() },
        )
        blendPanel = BlendPanel(
            context = this,
            vm = canvasView.viewModel,
            onDone = {
                canvasView.tool = ZoomableCanvasView.Tool.SMUDGE
                shellOf[blendPanel]?.dismissImmediately()
                canvasView.requestSceneRepaint()
                refreshToolbar()
            },
            onCancel = { cancelBlendPanel() },
        )
        // P4.3: image panel (transparency / lock / tracing / display filters)
        imagePanel = ImagePanel(this, canvasView) { refreshToolbar() }

        crashHandler = CrashGuard.install(
            sessionSerializer = {
                if (::canvasView.isInitialized) canvasView.viewModel.serialize() else null
            },
            crashFile = crashFile,
        )

        // U-overhaul: full-bleed canvas with the glass overlay above it.
        val content = FrameLayout(this)
        content.addView(canvasView, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        overlay = OverlayLayer(this)
        content.addView(overlay, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        setContentView(content)
        WindowInsetsSupport.apply(content)

        val snapshotter = BackdropSnapshotter(canvasView)
        backdropSnapshotter = snapshotter

        buildToolStrip(snapshotter)
        buildHybridStudioHud()

        applyEraserMode(canvasView.viewModel.eraserMode, persist = false)
        setLeftRailHidden(toolbarVisibility.leftRailHidden, persist = false, animate = false, showToast = false)
        updateSwatch()
        syncBrushPuck()
        overlay.autoHideEnabled = AppSettings.getAutoHide(this)

        canvasView.onStylusContact = {
            if (::shapesPanel.isInitialized) shapesPanel.clearSnapshot()
            if (::blendPanel.isInitialized) blendPanel.clearSnapshot()
            shellOf.values.forEach { it.dismissImmediately() }
            if (::leftBrushPalette.isInitialized && leftBrushPalette.drawerOpen) {
                leftBrushPalette.setDrawerOpen(false)
            }
            if (::quickToolsPopover.isInitialized && quickToolsPopover.isOpen) {
                quickToolsPopover.close()
            }
        }
        canvasView.onStateChanged = { refreshToolbar() }
        canvasView.onToolChanged = { updateStripStates() }
        canvasView.onEyedrop = { color ->
            canvasView.viewModel.currentBrush =
                canvasView.viewModel.currentBrush.copy(color = color)
            brushPanel.syncFrom(canvasView.viewModel.currentBrush)
            updateSwatch()
            syncBrushPuck()
            updateStripStates()
        }
        // U-overhaul: stylus strokes / pinches drive the auto-hide pipeline.
        canvasView.onCanvasActivityChanged = { active ->
            overlay.onCanvasActivity(active)
            onCanvasDrawingActivityChanged(active)
        }
        canvasView.onDocumentLimitNotice = { notice -> handleDocumentLimitNotice(notice) }
        canvasView.isPointOverHud = { x, y -> overlay.containsHudAt(x, y) }

        // v0.7.0: honor the entry mode passed from TitleActivity ("resume" or "new")
        // and the persisted user settings before loading the canvas state.
        val entryMode = intent.getStringExtra("zoomart.mode")
        if (entryMode == "new" && savedInstanceState == null) {
            AppSettings.putActiveProjectPath(this, null)
            // Keep a recoverable copy before replacing the current project.
            com.example.zoomart.model.SessionWriter.awaitIdle()
            com.example.zoomart.model.SessionJournal.flush(500L)
            val archive = File(filesDir, "project_backups").apply { mkdirs() }
            try {
                for (file in listOf(sessionFile, crashFile, File(sessionFile.path + ".bak"))) {
                    if (file.exists()) file.copyTo(File(archive, "${System.currentTimeMillis()}_${file.name}"))
                }
                if (!sessionFile.exists() && com.example.zoomart.model.SessionJournal.journalFile(sessionFile).exists()) {
                    val recovered = com.example.zoomart.model.SessionJournal.recover(sessionFile, null).session
                    if (recovered != null) {
                        File(archive, "${System.currentTimeMillis()}_journal_session.json")
                            .writeText(DocumentCodec.toJson(recovered.document, recovered.camera))
                    }
                }
                AtomicFile(sessionFile).delete()
                AtomicFile(crashFile).delete()
                com.example.zoomart.model.SessionWriter.clearLatest(sessionFile)
                com.example.zoomart.model.SessionJournal.clear(sessionFile)
            } catch (e: Exception) {
                toast(getString(R.string.backup_failed_toast))
            }
            toast(getString(R.string.new_project_toast))
        }
        // Apply persisted default brush preset.
        val defaultIdx = AppSettings.getBrushPresetIndex(this)
        canvasView.viewModel.currentBrush = BrushPresets.all[defaultIdx].second
        if (defaultIdx != 0) {
            canvasView.viewModel.activePresetId = ""
            canvasView.viewModel.activeBrushDisplayName = BrushPresets.all[defaultIdx].first
        } else {
            canvasView.viewModel.activeBrushDisplayName = null
        }
        brushPanel.syncFrom(canvasView.viewModel.currentBrush)
        syncBrushPuck()

        val projectPath = if (savedInstanceState == null) intent.getStringExtra("zoomart.project") else null
        if (projectPath != null) {
            try {
                com.example.zoomart.model.SessionWriter.awaitIdle()
                com.example.zoomart.model.SessionJournal.flush(500L)
                val library = com.example.zoomart.model.ProjectLibrary(filesDir)
                val selectedFile = File(projectPath)
                val selected = library.read(com.example.zoomart.model.ProjectLibrary.Entry(selectedFile, "Drawing"))
                val prevLinked = resolveActiveProjectFile()
                if (prevLinked != null && sessionFile.exists()) {
                    val prevSession = DocumentCodec.fromJson(AtomicFile(sessionFile).openRead().bufferedReader().use { it.readText() })
                    com.example.zoomart.model.SessionWriter.write(prevLinked, prevSession, 0L, useJournal = false)
                } else if (sessionFile.exists()) {
                    library.save("Before opening another drawing",
                        DocumentCodec.fromJson(AtomicFile(sessionFile).openRead().bufferedReader().use { it.readText() }))
                }
                if (crashFile.exists()) {
                    val backup = File(filesDir, "project_backups").apply { mkdirs() }
                    crashFile.copyTo(File(backup, "${System.currentTimeMillis()}_recovery.json"))
                }
                canvasView.viewModel.restore(selected)
                if (library.isOwnedProjectFile(selectedFile)) {
                    AppSettings.putActiveProjectPath(this, selectedFile.canonicalPath)
                } else {
                    AppSettings.putActiveProjectPath(this, null)
                }
                com.example.zoomart.model.SessionWriter.clearLatest(sessionFile)
                com.example.zoomart.model.SessionJournal.clear(sessionFile)
                if (saveSession(quiet = true)) AtomicFile(crashFile).delete()
            } catch (e: Exception) { toast(getString(R.string.could_not_open_drawing, e.message ?: "")); loadSession() }
        } else loadSession()
        attachDocumentJournalListener()
        applyHudConfig(hudConfig, persist = false)
        if (savedInstanceState != null) restoreUiState(savedInstanceState)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!dismissTopOverlayIfOpen()) {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                    isEnabled = true
                }
            }
        })
        refreshToolbar()
    }

    // ------------------------------------------------------------------
    // Contextual orbital dock: labeled primary actions, selection commands,
    // secondary tools under More, and draggable themed panel shells.
    // ------------------------------------------------------------------

    /** Builds the customizable pill dock + the six draggable panel shells. */
    private fun buildToolStrip(snapshotter: BackdropSnapshotter) {
        createDockShell(snapshotter, replaceExisting = false)

        // ----- the six panel shells: drag + persist + auto-hide unchanged -----
        panelShell("BrushPanel", brushPanel, Gravity.BOTTOM or Gravity.START, light = true, snapshotter = snapshotter)
        panelShell("ShapesPanel", shapesPanel, Gravity.BOTTOM or Gravity.START, snapshotter = snapshotter)
        panelShell("BlendPanel", blendPanel, Gravity.BOTTOM or Gravity.START, snapshotter = snapshotter)
        panelShell("LayersPanel", layersPanel, Gravity.END or Gravity.CENTER_VERTICAL, snapshotter = snapshotter)
        panelShell("ImagePanel", imagePanel, Gravity.BOTTOM or Gravity.START, snapshotter = snapshotter)
        panelShell("PinsPanel", pinsPanel, Gravity.TOP or Gravity.END, snapshotter = snapshotter)

        rebuildToolStrip()
        updateStripStates()
    }

    private fun createDockShell(snapshotter: BackdropSnapshotter, replaceExisting: Boolean) {
        val density = resources.displayMetrics.density
        val fontScale = resources.configuration.fontScale
        val compact = com.example.zoomart.model.HudResponsivePolicy.isCompactFormFactor(
            resources.displayMetrics.widthPixels,
            resources.displayMetrics.heightPixels,
            density,
        )
        val vertical = AppSettings.getDockOrientation(this) == 1
        toolStripVertical = vertical
        toolStripRow = LinearLayout(this).apply {
            orientation = if (vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            gravity = if (vertical) Gravity.CENTER_HORIZONTAL else Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
        }

        val preferences = getSharedPreferences("workspace_ui", MODE_PRIVATE)
        var collapsed = preferences.getBoolean("dock_collapsed", false)
        var toolsContainer: View? = null

        val toggle = android.widget.Button(this).apply {
            isAllCaps = false
            minHeight = (48 * density).toInt()
            minimumHeight = (48 * density).toInt()
            gravity = Gravity.CENTER
            background = StudioOverlayTokens.sculptedPillBackground(density, ornate = !compact, cornerDp = 11f)
            setTextColor(StudioOverlayTokens.TEXT_PRIMARY)
            Springs.attachPressFeedback(this)
            textSize = if (vertical) 10.5f else 12f
            if (vertical) {
                val colW = HudResponsivePolicy.computeChipWidthPx(density, fontScale) + (8 * density).toInt()
                isSingleLine = false
                maxLines = 2
                maxWidth = colW
                minWidth = (48 * density).toInt()
                minimumWidth = (48 * density).toInt()
                val hPad = (6 * density).toInt()
                setPadding(hPad, hPad, hPad, hPad)
            } else {
                val hPad = (10 * density).toInt()
                setPadding(hPad, (4 * density).toInt(), hPad, (4 * density).toInt())
            }
            fun update(animate: Boolean = false) {
                setText(if (collapsed) R.string.show_tools else R.string.hide_tools)
                contentDescription = text
                toolsContainer?.let { tc ->
                    if (!animate || !Springs.enabled()) {
                        tc.visibility = if (collapsed) View.GONE else View.VISIBLE
                        tc.alpha = 1f
                    } else if (collapsed) {
                        Springs.fadeThenGone(tc)
                    } else {
                        Springs.fadeBackIn(tc)
                    }
                }
                val tlp = layoutParams as? LinearLayout.LayoutParams
                if (tlp != null) {
                    val gap = if (!collapsed) (4 * density).toInt() else 0
                    if (vertical) {
                        tlp.bottomMargin = gap
                        tlp.rightMargin = 0
                    } else {
                        tlp.rightMargin = gap
                        tlp.bottomMargin = 0
                    }
                    layoutParams = tlp
                }
            }
            update(animate = false)
            setOnClickListener {
                collapsed = !collapsed
                preferences.edit().putBoolean("dock_collapsed", collapsed).apply()
                update(animate = true)
                Springs.pulse(this)
                if (::dockPanel.isInitialized) {
                    dockPanel.requestLayout()
                    dockPanel.post { dockPanel.reclampToParent() }
                }
            }
            setOnLongClickListener {
                openHudCustomize(HudSurface.TOP_PILL)
                true
            }
        }

        val container = if (vertical) {
            object : android.widget.ScrollView(this) {
                override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                    val parentH = (this@MainActivity.overlay.height.takeIf { it > 0 }
                        ?: resources.displayMetrics.heightPixels)
                    val toggleH = toggle.measuredHeight.takeIf { it > 0 } ?: (48 * density).toInt()
                    val maxH = HudResponsivePolicy.maxVerticalDockStripHeightPx(parentH, density, toggleH)
                    val cappedSpec = when (MeasureSpec.getMode(heightMeasureSpec)) {
                        MeasureSpec.AT_MOST ->
                            MeasureSpec.makeMeasureSpec(minOf(MeasureSpec.getSize(heightMeasureSpec), maxH), MeasureSpec.AT_MOST)
                        MeasureSpec.UNSPECIFIED ->
                            MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST)
                        else -> heightMeasureSpec
                    }
                    super.onMeasure(widthMeasureSpec, cappedSpec)
                }
            }.apply {
                isVerticalFadingEdgeEnabled = true
                isVerticalScrollBarEnabled = false
                addView(toolStripRow, FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                ))
            }
        } else {
            object : android.widget.HorizontalScrollView(this) {
                override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                    val parentW = (this@MainActivity.overlay.width.takeIf { it > 0 }
                        ?: resources.displayMetrics.widthPixels)
                    val toggleW = toggle.measuredWidth.takeIf { it > 0 } ?: (92 * density).toInt()
                    val maxW = HudResponsivePolicy.maxDockStripWidthPx(parentW, density, toggleW)
                    val cappedSpec = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.AT_MOST) {
                        MeasureSpec.makeMeasureSpec(minOf(MeasureSpec.getSize(widthMeasureSpec), maxW), MeasureSpec.AT_MOST)
                    } else if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) {
                        MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.AT_MOST)
                    } else {
                        widthMeasureSpec
                    }
                    super.onMeasure(cappedSpec, heightMeasureSpec)
                }
            }.apply {
                isHorizontalFadingEdgeEnabled = true
                isHorizontalScrollBarEnabled = false
                addView(toolStripRow)
            }
        }
        toolsContainer = container
        container.visibility = if (collapsed) View.GONE else View.VISIBLE

        val dock = FloatingPanel(
            this,
            "Dock",
            { p -> snapshotter.snapshot(p) },
            kind = FloatingPanel.Kind.DOCK,
        )
        dockPanel = dock
        if (vertical) {
            val hPad = (6 * density).toInt()
            dock.content.setPadding(hPad, (4 * density).toInt(), hPad, (6 * density).toInt())
        }
        val dockContent = LinearLayout(this).apply {
            orientation = if (vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            gravity = if (vertical) Gravity.CENTER_HORIZONTAL else Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
        }
        val toggleLp = LinearLayout.LayoutParams(
            if (vertical) HudResponsivePolicy.computeChipWidthPx(density, fontScale) + (8 * density).toInt() else -2,
            -2,
        ).apply {
            val gap = if (!collapsed) (4 * density).toInt() else 0
            if (vertical) bottomMargin = gap else rightMargin = gap
        }
        dockContent.addView(toggle, toggleLp)
        dockContent.addView(container, LinearLayout.LayoutParams(-2, -2))
        dock.setContent(dockContent)
        val dockGravity = if (vertical) Gravity.END or Gravity.CENTER_VERTICAL else Gravity.TOP or Gravity.CENTER_HORIZONTAL
        if (replaceExisting) {
            overlay.replaceDock(dock, dockGravity)
        } else {
            overlay.setDock(dock, dockGravity)
        }
        dock.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> repositionLeftRailRestoreTab() }
        repositionLeftRailRestoreTab()
    }

    private fun rebuildToolStrip() {
        if (!::toolStripRow.isInitialized) return
        toolStripRow.removeAllViews()
        stripChips.clear()
        stripChipContainers.clear()
        stripIconWells.clear()
        stripLabels.clear()
        stripDots.clear()
        stripLastActive.clear()
        stripLastEnabled.clear()
        stripLastDeleteVisible = null
        for (item in hudConfig.topPill) {
            if (item.placement != HudPlacement.HUD) continue
            val id = TopPillItemId.fromId(item.id) ?: continue
            val spec = topPillActionFor(id)
            stripChip(toolStripRow, spec.iconRes, spec.key, spec.label, spec.onClick)
        }
        updateStripStates()
        if (::dockPanel.isInitialized) {
            toolStripRow.requestLayout()
            dockPanel.requestLayout()
            dockPanel.reclampToParent()
        }
    }

    private data class TopPillActionSpec(
        val key: String,
        val label: String,
        val iconRes: Int,
        val onClick: () -> Unit,
    )

    private fun topPillActionFor(id: TopPillItemId): TopPillActionSpec = when (id) {
        TopPillItemId.QUICK_TOOLS -> TopPillActionSpec("QuickTools", getString(R.string.dock_quick_tools), R.drawable.ic_brush) {
            toggleQuickToolsPopover(stripChips["QuickTools"])
        }
        TopPillItemId.UNDO -> TopPillActionSpec("Undo", getString(R.string.dock_undo), R.drawable.ic_undo) {
            performUndoAction()
        }
        TopPillItemId.REDO -> TopPillActionSpec("Redo", getString(R.string.dock_redo), R.drawable.ic_redo) {
            performRedoAction()
        }
        TopPillItemId.SELECT -> TopPillActionSpec("Select", getString(R.string.dock_select), R.drawable.ic_select) {
            toggleSelect()
        }
        TopPillItemId.LAYERS -> TopPillActionSpec("Layers", getString(R.string.dock_layers), R.drawable.ic_layers) {
            togglePanel(layersPanel, stripChips["Layers"]); layersPanel.refresh()
        }
        TopPillItemId.DELETE -> TopPillActionSpec("Delete", getString(R.string.dock_delete), R.drawable.ic_delete) {
            if (canvasView.viewModel.document.selection.deleteSelection()) {
                canvasView.requestSceneRepaint()
                toast(getString(R.string.selection_deleted_toast))
            }
        }
        TopPillItemId.MORE -> TopPillActionSpec(getString(R.string.more_tools), getString(R.string.more_tools), R.drawable.ic_more) {
            openMoreToolsDialog()
        }
        TopPillItemId.BRUSH_PANEL -> TopPillActionSpec("Brush", getString(R.string.dock_brush), R.drawable.ic_brush) {
            canvasView.tool = ZoomableCanvasView.Tool.DRAW
            canvasView.viewModel.eraseOnCurrentBrush = false
            togglePanel(brushPanel, stripChips["Brush"])
        }
        TopPillItemId.BRUSH_STUDIO -> TopPillActionSpec("Studio", getString(R.string.dock_studio), R.drawable.ic_studio) {
            openBrushStudioForActive()
        }
        TopPillItemId.DRAWING_AIDS -> TopPillActionSpec(getString(R.string.drawing_aids), getString(R.string.drawing_aids), R.drawable.ic_guide) {
            showDrawingAids()
        }
        TopPillItemId.PICK -> TopPillActionSpec("Pick", getString(R.string.dock_pick), R.drawable.ic_pick) {
            togglePick()
        }
        TopPillItemId.SHAPES -> TopPillActionSpec("Shapes", getString(R.string.dock_shapes), R.drawable.ic_shapes) {
            toggleShapesTool()
        }
        TopPillItemId.BLEND -> TopPillActionSpec("Blend", getString(R.string.dock_blend), R.drawable.ic_blend) {
            toggleBlendTool()
        }
        TopPillItemId.LAZY -> TopPillActionSpec("Lazy", getString(R.string.dock_lazy), R.drawable.ic_lazy) {
            toggleLazy()
        }
        TopPillItemId.IMAGE -> TopPillActionSpec("Image", getString(R.string.dock_image), R.drawable.ic_image) {
            togglePanel(imagePanel, stripChips["Image"])
            imagePanel.refresh()
            if (shellOf[imagePanel]?.isShowing == true) {
                toast(getString(R.string.image_panel_hint_toast))
            }
        }
        TopPillItemId.PINS -> TopPillActionSpec("Pins", getString(R.string.dock_pins), R.drawable.ic_pins) {
            togglePanel(pinsPanel, stripChips["Pins"]); pinsPanel.refresh()
        }
        TopPillItemId.IMPORT -> TopPillActionSpec("Import", getString(R.string.dock_import), R.drawable.ic_import) {
            launchImageImportSaf()
        }
        TopPillItemId.TEXT -> TopPillActionSpec("Text", getString(R.string.dock_text), R.drawable.ic_import) {
            showAddTextDialog()
        }
        TopPillItemId.CLEAR -> TopPillActionSpec("Clear", getString(R.string.dock_clear), R.drawable.ic_clear) {
            confirmClearLayer()
        }
        TopPillItemId.ZOOM_OUT -> TopPillActionSpec("Zoom out", getString(R.string.dock_zoom_out), R.drawable.ic_zoom_out) {
            canvasView.zoomBy(0.5f)
        }
        TopPillItemId.ZOOM_IN -> TopPillActionSpec("Zoom in", getString(R.string.dock_zoom_in), R.drawable.ic_zoom_in) {
            canvasView.zoomBy(2f)
        }
        TopPillItemId.PNG -> TopPillActionSpec("PNG", getString(R.string.dock_png), R.drawable.ic_png) {
            androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle(R.string.export_image_title)
                .setItems(arrayOf(getString(R.string.export_view_option), getString(R.string.export_entire_option))) { _, which ->
                    previewPng(entireDrawing = which == 1)
                }.setNegativeButton(R.string.cancel_action, null).show()
        }
        TopPillItemId.VIDEO -> TopPillActionSpec("Video", getString(R.string.dock_video), R.drawable.ic_video) {
            exportVideo()
        }
        TopPillItemId.DEMO -> TopPillActionSpec("Demo", getString(R.string.dock_demo), R.drawable.ic_demo) {
            canvasView.runDemo()
        }
        TopPillItemId.CUSTOMIZE_HUD -> TopPillActionSpec("Customize", getString(R.string.dock_customize), R.drawable.ic_settings) {
            openHudCustomize(HudSurface.TOP_PILL)
        }
        TopPillItemId.SETTINGS -> TopPillActionSpec("Settings", getString(R.string.dock_settings), R.drawable.ic_settings) {
            startActivity(android.content.Intent(this, SettingsActivity::class.java))
        }
    }

    private fun performUndoAction() {
        if (canvasView.viewModel.undo()) {
            canvasView.requestSceneRepaint()
            refreshToolbar()
        }
    }

    private fun performRedoAction() {
        if (canvasView.viewModel.redo()) {
            canvasView.requestSceneRepaint()
            refreshToolbar()
        }
    }

    internal fun openMoreToolsDialog() {
        val entries = ArrayList<Pair<String, () -> Unit>>()
        // 1. Top Pill modal items
        for (item in hudConfig.topPill) {
            if (item.placement != HudPlacement.MODAL) continue
            val id = TopPillItemId.fromId(item.id) ?: continue
            val spec = topPillActionFor(id)
            entries.add(spec.label to spec.onClick)
        }
        // 2. Left Palette modal items
        for (item in hudConfig.leftPalette) {
            if (item.placement != HudPlacement.MODAL) continue
            when (LeftPaletteItemId.fromId(item.id)) {
                LeftPaletteItemId.PENCILS -> entries.add(getString(R.string.slot_pencil) to { leftBrushPalette.toggleDrawer(BrushCategory.PENCILS) })
                LeftPaletteItemId.MARKERS -> entries.add(getString(R.string.slot_copic) to { leftBrushPalette.toggleDrawer(BrushCategory.MARKERS) })
                LeftPaletteItemId.AIRBRUSH_PAINT -> entries.add(getString(R.string.slot_paint) to { leftBrushPalette.toggleDrawer(BrushCategory.AIRBRUSH_PAINT) })
                LeftPaletteItemId.SMUDGE_ERASE -> entries.add(getString(R.string.slot_smudge) to { leftBrushPalette.toggleDrawer(BrushCategory.SMUDGE_ERASE) })
                LeftPaletteItemId.CUSTOM -> entries.add(getString(R.string.slot_studio) to { openBrushStudioForActive() })
                LeftPaletteItemId.COLOR_SWATCH -> entries.add(getString(R.string.hud_left_color_swatch) to { showColorPicker() })
                LeftPaletteItemId.COLORLESS_BLENDER -> entries.add(getString(R.string.hud_left_blender) to { toggleColorlessBlenderMode() })
                null -> Unit
            }
        }
        // 3. Lagoon modal wedges
        for (item in hudConfig.lagoonWedges) {
            if (item.placement != HudPlacement.MODAL) continue
            val wedge = LagoonMenuView.Wedge.entries.firstOrNull { it.name == item.id } ?: continue
            val title = when (wedge) {
                LagoonMenuView.Wedge.FILE_CANVAS -> getString(R.string.lagoon_file_title)
                LagoonMenuView.Wedge.EDIT_TRANSFORM -> getString(R.string.lagoon_edit_title)
                LagoonMenuView.Wedge.BRUSH_COLOR -> getString(R.string.lagoon_brush_title)
                LagoonMenuView.Wedge.TOOLS_GUIDES -> getString(R.string.lagoon_tools_title)
                LagoonMenuView.Wedge.VIEW_NAV -> getString(R.string.lagoon_view_title)
                LagoonMenuView.Wedge.UI_TOGGLE -> getString(R.string.lagoon_view_toggle_ui)
            }
            entries.add(title to { handleLagoonWedge(wedge, flick = false) })
        }
        // 4. Brush Puck modal items
        for (item in hudConfig.brushPuckItems) {
            if (item.placement != HudPlacement.MODAL) continue
            when (com.example.zoomart.model.BrushPuckItemId.fromId(item.id)) {
                com.example.zoomart.model.BrushPuckItemId.MODE_TOGGLE -> {
                    entries.add(getString(R.string.hud_puck_item_mode) to {
                        if (::brushPuck.isInitialized) {
                            overlay.setHudWidgetVisibility(brushPuck, View.VISIBLE)
                            brushPuck.mode = if (brushPuck.mode == BrushPuckView.PuckMode.BRUSH) {
                                BrushPuckView.PuckMode.COLOR
                            } else {
                                BrushPuckView.PuckMode.BRUSH
                            }
                        }
                    })
                }
                com.example.zoomart.model.BrushPuckItemId.QUICK_MENU -> {
                    entries.add(getString(R.string.hud_puck_item_quick) to {
                        val anchor = if (::brushPuck.isInitialized && brushPuck.visibility == View.VISIBLE) {
                            brushPuck
                        } else {
                            dockPanel
                        }
                        toggleQuickToolsPopover(anchor)
                    })
                }
                com.example.zoomart.model.BrushPuckItemId.REPOSITION_HANDLE, null -> Unit
            }
        }
        // Anti-lockout safety: always guarantee Customize Toolbars, Settings & Brush-Rail Toggle are reachable
        if (::leftBrushPalette.isInitialized && hudConfig.leftPaletteVisible) {
            val railLabel = getString(
                if (toolbarVisibility.leftRailHidden) R.string.menu_show_brush_rail else R.string.menu_hide_brush_rail
            )
            entries.add(railLabel to {
                setLeftRailHidden(!toolbarVisibility.leftRailHidden, persist = true, animate = true)
            })
        }
        if (entries.none { it.first == getString(R.string.dock_customize) }) {
            entries.add(getString(R.string.customize_hud_btn) to { openHudCustomize(HudSurface.TOP_PILL) })
        }
        if (entries.none { it.first == getString(R.string.dock_settings) }) {
            entries.add(getString(R.string.dock_settings) to {
                startActivity(android.content.Intent(this, SettingsActivity::class.java))
            })
        }
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.more_tools)
            .setItems(entries.map { it.first }.toTypedArray()) { _, which ->
                entries[which].second.invoke()
                updateStripStates()
            }
            .setNegativeButton(R.string.cancel_action, null)
            .show()
    }

    /**
     * Installs the Sketchbook Pro + Tablet hybrid spatial HUD inside [overlay]:
     *  - Left Floating Brush Palette & Categorized Brush Library Drawer
     *  - Bottom-Left (or mirrored bottom-right) Corner Lagoon Marking Menu
     *  - Draggable Floating Dual-Ring Brush Puck (Size / Opacity / Color Puck)
     *  - Quick Tools & Pinned Favorites Popover
     *  - Custom Brush Studio Modal & Full HUD Customization Modal
     */
    private fun buildHybridStudioHud() {
        val d = resources.displayMetrics.density

        // 1. Left Floating Brush Palette + Expandable Library Drawer
        leftBrushPalette = LeftBrushPaletteView(
            context = this,
            onSelectPreset = { preset -> applyCatalogPreset(preset) },
            onOpenBrushStudio = { preset -> openBrushStudio(preset) },
            onOpenColorPicker = { showColorPicker() },
            onToggleColorlessBlender = { active -> applyColorlessBlender(active) },
        ).apply {
            customPresets = this@MainActivity.customPresets.toList()
            activePresetId = canvasView.viewModel.activePresetId
            eraserMode = canvasView.viewModel.eraserMode
            onEraserModeChanged = { mode -> applyEraserMode(mode, persist = true) }
            onCollapseRequested = { setLeftRailHidden(true, persist = true, animate = true) }
            onLongPressCustomize = { openHudCustomize(HudSurface.LEFT_PALETTE) }
        }
        val leftLp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.START or Gravity.CENTER_VERTICAL,
        ).apply {
            leftMargin = (10 * d).toInt()
        }
        overlay.addHudWidget(leftBrushPalette, leftLp, keepVisibleOnUiHide = false)
        leftBrushPalette.visibilityApplier = { v -> overlay.setHudWidgetVisibility(leftBrushPalette, v) }

        // Compact Atelier brass restore pull-tab when left brush rail is selectively hidden (gesture-exclusion safe).
        leftRailRestoreTab = TextView(this).apply {
            text = "›"
            textSize = 18f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            gravity = Gravity.CENTER
            minimumWidth = (48 * d).toInt()
            minimumHeight = (48 * d).toInt()
            contentDescription = getString(R.string.restore_left_rail_a11y)
            setTextColor(StudioOverlayTokens.ACCENT_AMBER)
            background = StudioOverlayTokens.chipBackground(d, active = true, cornerDp = 12f)
            GlassStyle.applySpatialElevation(this, GlassStyle.Z_DOCKED_HUD, cornerRadiusDp = 12f)
            Springs.attachPressFeedback(this)
            visibility = View.GONE
            addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                if (v.width > 0 && v.height > 0 && v.visibility == View.VISIBLE) {
                    ViewCompat.setSystemGestureExclusionRects(v, listOf(Rect(0, 0, v.width, v.height)))
                } else {
                    ViewCompat.setSystemGestureExclusionRects(v, emptyList())
                }
            }
            setOnClickListener {
                GlassStyle.selectionTap(this@MainActivity)
                setLeftRailHidden(false, persist = true, animate = true)
            }
        }
        val restoreTabLp = FrameLayout.LayoutParams(
            (48 * d).toInt(),
            (48 * d).toInt(),
            Gravity.TOP or Gravity.START,
        ).apply {
            leftMargin = (8 * d).toInt()
            topMargin = (74 * d).toInt()
        }
        overlay.addHudWidget(leftRailRestoreTab, restoreTabLp, keepVisibleOnUiHide = false)
        overlay.onHudReclamped = { repositionLeftRailRestoreTab() }
        repositionLeftRailRestoreTab()

        // 2. Floating Dual-Ring Brush Puck
        brushPuck = BrushPuckView(
            context = this,
            onSizeChanged = { newSize ->
                val vm = canvasView.viewModel
                if (canvasView.effectiveTool == ZoomableCanvasView.Tool.ERASE) {
                    vm.eraserRadiusWorld = newSize
                } else {
                    vm.currentBrush = vm.currentBrush.copy(baseWidthWorld = newSize)
                    brushPanel.syncFrom(vm.currentBrush)
                }
                canvasView.requestSceneRepaint()
            },
            onOpacityChanged = { newOp ->
                val vm = canvasView.viewModel
                vm.currentBrush = vm.currentBrush.copy(opacity = newOp)
                brushPanel.syncFrom(vm.currentBrush)
                canvasView.requestSceneRepaint()
            },
            onColorChanged = { newColor ->
                val vm = canvasView.viewModel
                vm.currentBrush = vm.currentBrush.copy(color = newColor)
                brushPanel.syncFrom(vm.currentBrush)
                updateSwatch()
            },
            onToggleEraser = { dispatchPuckCenterAction() },
            onScrubStateChanged = { active, sizePx, opacity, color, label ->
                canvasView.setPuckPreview(active, sizePx, opacity, color, label)
            },
        ).apply {
            onQuickActionTap = { toggleQuickToolsPopover(this) }
        }
        brushPuck.visibility = if (AppSettings.getShowBrushPuck(this)) View.VISIBLE else View.GONE
        val puckLp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.START,
        ).apply {
            leftMargin = (132 * d).toInt()
            bottomMargin = (44 * d).toInt()
        }
        overlay.addHudWidget(brushPuck, puckLp, keepVisibleOnUiHide = false)

        // 3. Bottom-Left (or mirrored bottom-right) Corner Lagoon Marking Menu
        val mirrored = AppSettings.getLagoonMirrored(this)
        lagoonMenu = LagoonMenuView(
            context = this,
            onWedgeTap = { wedge -> handleLagoonWedge(wedge, flick = false) },
            onWedgeFlick = { wedge -> handleLagoonWedge(wedge, flick = true) },
        ).apply {
            this.mirrored = mirrored
        }
        val lagoonLp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or (if (mirrored) Gravity.END else Gravity.START),
        )
        overlay.addHudWidget(lagoonMenu, lagoonLp, keepVisibleOnUiHide = true)

        // 4. Quick Tools & Pinned Favorites Popover
        quickToolsPopover = QuickToolsPopoverView(
            context = this,
            onSelectPreset = { preset -> applyCatalogPreset(preset) },
            onOpenBrushStudio = { openBrushStudioForActive() },
            onOpenCustomizeHud = { openHudCustomize(HudSurface.TOP_PILL) },
            onConfigChanged = { updatedQuick ->
                applyHudConfig(hudConfig.copy(quickTools = updatedQuick), persist = true)
            },
        ).apply {
            updateData(hudConfig.quickTools, allAvailablePresets(), canvasView.viewModel.activePresetId)
        }
        overlay.addHudWidget(
            quickToolsPopover,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
            keepVisibleOnUiHide = false,
        )

        // 5. Custom Brush Studio Modal (opens centered on demand)
        brushStudioModal = BrushStudioModal(
            context = this,
            onSpecLiveChanged = { updatedSpec ->
                canvasView.viewModel.currentBrush = updatedSpec
                brushPanel.syncFrom(updatedSpec)
                updateSwatch()
                syncBrushPuck()
            },
            onSaveCustomPreset = { saved ->
                customPresets.removeAll { it.id == saved.id }
                customPresets.add(saved)
                AppSettings.putCustomBrushPresetsJson(this, BrushPreset.listToJson(customPresets))
                leftBrushPalette.customPresets = customPresets.toList()
                leftBrushPalette.activePresetId = saved.id
                canvasView.viewModel.activePresetId = saved.id
                canvasView.viewModel.activeBrushDisplayName = null
                recordPresetUsage(saved.id)
                updateStripStates()
            },
            onImportPreset = { imported ->
                customPresets.removeAll { it.id == imported.id }
                customPresets.add(imported)
                AppSettings.putCustomBrushPresetsJson(this, BrushPreset.listToJson(customPresets))
                leftBrushPalette.customPresets = customPresets.toList()
                applyCatalogPreset(imported)
            },
            onDismissRequested = { refreshToolbar() },
        )
        overlay.addHudWidget(
            brushStudioModal,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
            keepVisibleOnUiHide = false,
        )

        // 6. Full HUD Customization Modal
        hudCustomizeModal = HudCustomizeModal(
            context = this,
            initialConfig = hudConfig,
            onConfigUpdated = { updated -> applyHudConfig(updated, persist = true) },
            onDismissRequested = { refreshToolbar() },
        )
        overlay.addHudWidget(
            hudCustomizeModal,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
            keepVisibleOnUiHide = false,
        )

        // 7. Global Persistent Active-Mode Indicator Badge (stays visible when panels/dock collapse)
        activeModeBadge = object : androidx.appcompat.widget.AppCompatTextView(this) {
            override fun onHoverEvent(event: MotionEvent): Boolean = visibility == VISIBLE
        }.apply {
            textSize = 11.5f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            includeFontPadding = false
            gravity = Gravity.CENTER
            val hPad = (12 * d).toInt()
            val vPad = (6 * d).toInt()
            setPadding(hPad, vPad, hPad, vPad)
            GlassStyle.applySpatialElevation(this, GlassStyle.Z_DOCKED_HUD, cornerRadiusDp = 12f)
            background = StudioOverlayTokens.sculptedPillBackground(d, ornate = false, cornerDp = 12f)
            setTextColor(StudioOverlayTokens.TEXT_PRIMARY)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        }
        val modeBadgeLp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or (if (mirrored) Gravity.START else Gravity.END),
        ).apply {
            leftMargin = (12 * d).toInt()
            rightMargin = (12 * d).toInt()
            bottomMargin = (48 * d).toInt()
        }
        overlay.addHudWidget(activeModeBadge, modeBadgeLp, keepVisibleOnUiHide = false)
    }

    private fun allAvailablePresets(): List<BrushPreset> =
        BrushLibraryCatalog.builtInPresets + customPresets

    internal fun recordPresetUsage(presetId: String) {
        val nextQuick = hudConfig.quickTools.recordUsage(presetId)
        hudConfig = hudConfig.copy(quickTools = nextQuick).normalized()
        HudPreferencesStore.save(this, hudConfig)
        if (::quickToolsPopover.isInitialized) {
            quickToolsPopover.updateData(hudConfig.quickTools, allAvailablePresets(), canvasView.viewModel.activePresetId)
        }
    }

    internal fun toggleQuickToolsPopover(anchor: View? = stripChips["QuickTools"]) {
        if (!::quickToolsPopover.isInitialized) return
        if (quickToolsPopover.isOpen) {
            quickToolsPopover.close()
        } else {
            shellOf.values.forEach { it.dismissImmediately() }
            if (::leftBrushPalette.isInitialized && leftBrushPalette.drawerOpen) {
                leftBrushPalette.setDrawerOpen(false)
            }
            quickToolsPopover.updateData(hudConfig.quickTools, allAvailablePresets(), canvasView.viewModel.activePresetId)
            quickToolsPopover.openAnchored(anchor, overlay.width, overlay.height)
        }
        updateStripStates()
    }

    internal fun openHudCustomize(surface: HudSurface = HudSurface.TOP_PILL) {
        if (!::hudCustomizeModal.isInitialized) return
        shellOf.values.forEach { it.dismissImmediately() }
        if (::quickToolsPopover.isInitialized) quickToolsPopover.close()
        hudCustomizeModal.open(hudConfig, surface)
    }

    internal fun applyHudConfig(updated: HudConfig, persist: Boolean = true) {
        hudConfig = updated.normalized()
        if (persist) {
            HudPreferencesStore.save(this, hudConfig)
        }
        rebuildToolStrip()
        if (::leftBrushPalette.isInitialized) {
            leftBrushPalette.applyCustomization(hudConfig)
            leftBrushPalette.selectivelyHidden = toolbarVisibility.leftRailHidden
            overlay.setHudWidgetVisibility(leftBrushPalette, leftBrushPalette.desiredVisibility())
        }
        if (::leftRailRestoreTab.isInitialized) {
            val showRestore = toolbarVisibility.isLeftRailRestoreTabVisible && hudConfig.leftPaletteVisible
            overlay.setHudWidgetVisibility(leftRailRestoreTab, if (showRestore) View.VISIBLE else View.GONE)
        }
        if (::lagoonMenu.isInitialized) {
            val mirrored = AppSettings.getLagoonMirrored(this)
            lagoonMenu.mirrored = mirrored
            val lp = lagoonMenu.layoutParams as? FrameLayout.LayoutParams
            if (lp != null) {
                lp.gravity = Gravity.BOTTOM or (if (mirrored) Gravity.END else Gravity.START)
                lagoonMenu.layoutParams = lp
            }
            if (::activeModeBadge.isInitialized) {
                val badgeLp = activeModeBadge.layoutParams as? FrameLayout.LayoutParams
                if (badgeLp != null) {
                    badgeLp.gravity = Gravity.BOTTOM or (if (mirrored) Gravity.START else Gravity.END)
                    activeModeBadge.layoutParams = badgeLp
                }
            }
            lagoonMenu.visibleWedges = hudConfig.lagoonWedges
                .filter { it.placement == HudPlacement.HUD }
                .mapNotNull { item -> LagoonMenuView.Wedge.entries.firstOrNull { it.name == item.id } }
        }
        if (::brushPuck.isInitialized) {
            overlay.setHudWidgetVisibility(
                brushPuck,
                if (AppSettings.getShowBrushPuck(this)) View.VISIBLE else View.GONE,
            )
            brushPuck.applyCustomization(hudConfig, puckCenterActionLabel(hudConfig.puckCenterAction))
        }
        if (::quickToolsPopover.isInitialized) {
            quickToolsPopover.updateData(hudConfig.quickTools, allAvailablePresets(), canvasView.viewModel.activePresetId)
        }
        if (::overlay.isInitialized) {
            overlay.reclampHudWidgets()
        }
        repositionLeftRailRestoreTab()
        refreshToolbar()
    }

    private fun puckCenterActionLabel(action: PuckCenterAction): String = getString(
        when (action) {
            PuckCenterAction.TOGGLE_ERASER -> R.string.hud_puck_action_eraser
            PuckCenterAction.UNDO -> R.string.hud_puck_action_undo
            PuckCenterAction.REDO -> R.string.hud_puck_action_redo
            PuckCenterAction.QUICK_TOOLS -> R.string.hud_puck_action_quick_tools
            PuckCenterAction.COLOR_PICKER -> R.string.hud_puck_action_color
            PuckCenterAction.COLORLESS_BLENDER -> R.string.hud_puck_action_blender
        }
    )

    private fun dispatchPuckCenterAction() {
        when (hudConfig.puckCenterAction) {
            PuckCenterAction.TOGGLE_ERASER -> togglePuckEraser()
            PuckCenterAction.UNDO -> performUndoAction()
            PuckCenterAction.REDO -> performRedoAction()
            PuckCenterAction.QUICK_TOOLS -> toggleQuickToolsPopover(brushPuck)
            PuckCenterAction.COLOR_PICKER -> showColorPicker()
            PuckCenterAction.COLORLESS_BLENDER -> toggleColorlessBlenderMode()
        }
    }

    private fun toggleColorlessBlenderMode() {
        val next = !canvasView.viewModel.colorlessBlender
        if (::leftBrushPalette.isInitialized) {
            leftBrushPalette.colorlessBlenderActive = next
        }
        applyColorlessBlender(next)
    }

    private fun applyColorlessBlender(active: Boolean) {
        canvasView.viewModel.colorlessBlender = active
        if (active) {
            canvasView.tool = ZoomableCanvasView.Tool.SMUDGE
            canvasView.viewModel.smudgeStrength = 0.55f
            canvasView.viewModel.smudgeSoftness = 0.72f
            toast(getString(R.string.colorless_blender_on))
        } else {
            canvasView.tool = ZoomableCanvasView.Tool.DRAW
            toast(getString(R.string.colorless_blender_off))
        }
        updateStripStates()
    }

    private fun applyCatalogPreset(preset: BrushPreset) {
        val vm = canvasView.viewModel
        val preservedColor = vm.currentBrush.color
        val spec = if (preset.toolMode == PresetToolMode.ERASE) {
            preset.spec.copy(erase = true)
        } else {
            preset.spec.copy(color = preservedColor, erase = false)
        }
        vm.activePresetId = preset.id
        vm.activeBrushDisplayName = null
        leftBrushPalette.activePresetId = preset.id
        leftBrushPalette.colorlessBlenderActive = false
        vm.colorlessBlender = false

        when (preset.toolMode) {
            PresetToolMode.DRAW -> {
                lastNonEraserPreset = preset
                preEraserSpec = null
                vm.currentBrush = spec
                canvasView.tool = ZoomableCanvasView.Tool.DRAW
            }
            PresetToolMode.ERASE -> {
                vm.currentBrush = spec
                vm.eraserRadiusWorld = spec.baseWidthWorld
                canvasView.tool = ZoomableCanvasView.Tool.DRAW
            }
            PresetToolMode.SMUDGE, PresetToolMode.BLUR, PresetToolMode.SHARPEN -> {
                lastNonEraserPreset = preset
                vm.smudgeSizeScreen = spec.baseWidthWorld.coerceIn(10f, 160f)
                vm.smudgeStrength = spec.wetMix.coerceIn(0.15f, 0.95f)
                vm.smudgeSoftness = (1f - spec.hardness).coerceIn(0.05f, 1f)
                canvasView.tool = ZoomableCanvasView.Tool.SMUDGE
            }
        }
        recordPresetUsage(preset.id)
        brushPanel.syncFrom(vm.currentBrush)
        updateSwatch()
        syncBrushPuck()
        updateStripStates()
    }

    private fun togglePuckEraser() {
        val vm = canvasView.viewModel
        if (vm.eraseOnCurrentBrush) {
            preEraserSpec?.let { vm.currentBrush = it } ?: run { vm.eraseOnCurrentBrush = false }
            preEraserSpec = null
            canvasView.tool = ZoomableCanvasView.Tool.DRAW
            toast(getString(R.string.switched_back_to, lastNonEraserPreset.name))
        } else {
            preEraserSpec = vm.currentBrush
            val eraser = BrushLibraryCatalog.correspondingEraserFor(lastNonEraserPreset)
            vm.currentBrush = vm.currentBrush.copy(erase = true)
            vm.eraserRadiusWorld = eraser.spec.baseWidthWorld
            canvasView.tool = ZoomableCanvasView.Tool.DRAW
            toast(getString(R.string.switched_to_eraser, eraser.name))
        }
        syncBrushPuck()
        updateStripStates()
    }

    private fun syncBrushPuck() {
        if (!::brushPuck.isInitialized) return
        val vm = canvasView.viewModel
        brushPuck.brushSizePx = if (vm.eraseOnCurrentBrush) vm.eraserRadiusWorld else vm.currentBrush.baseWidthWorld
        brushPuck.brushOpacity = vm.currentBrush.opacity
        brushPuck.activeColor = vm.currentBrush.color
        brushPuck.isEraserToggled = vm.eraseOnCurrentBrush
    }

    private fun openBrushStudioForActive() {
        val active = BrushLibraryCatalog.byId(canvasView.viewModel.activePresetId, customPresets)
        openBrushStudio(active)
    }

    private fun openBrushStudio(preset: BrushPreset?) {
        shellOf.values.forEach { it.dismissImmediately() }
        brushStudioModal.openFor(preset, canvasView.viewModel.currentBrush)
    }

    private fun handleLagoonWedge(wedge: LagoonMenuView.Wedge, flick: Boolean) {
        when (wedge) {
            LagoonMenuView.Wedge.FILE_CANVAS -> {
                if (flick) {
                    manualSaveProject(promptIfNew = false)
                } else {
                    androidx.appcompat.app.AlertDialog.Builder(this)
                        .setTitle(R.string.lagoon_file_title)
                        .setItems(arrayOf(
                            getString(R.string.lagoon_file_new),
                            getString(R.string.lagoon_file_save),
                            getString(R.string.lagoon_file_export_view),
                            getString(R.string.lagoon_file_export_full),
                            getString(R.string.lagoon_file_export_video),
                            getString(R.string.lagoon_file_library),
                            getString(R.string.lagoon_file_settings),
                        )) { _, which ->
                            when (which) {
                                0 -> confirmClearLayer()
                                1 -> manualSaveProject(promptIfNew = true)
                                2 -> previewPng(entireDrawing = false)
                                3 -> previewPng(entireDrawing = true)
                                4 -> exportVideo()
                                5 -> startActivity(android.content.Intent(this, ProjectLibraryActivity::class.java))
                                6 -> startActivity(android.content.Intent(this, SettingsActivity::class.java))
                            }
                        }
                        .setNegativeButton(R.string.cancel_action, null)
                        .show()
                }
            }
            LagoonMenuView.Wedge.EDIT_TRANSFORM -> {
                if (flick) {
                    canvasView.viewModel.undo()
                    canvasView.requestSceneRepaint()
                    refreshToolbar()
                } else {
                    androidx.appcompat.app.AlertDialog.Builder(this)
                        .setTitle(R.string.lagoon_edit_title)
                        .setItems(arrayOf(
                            getString(R.string.dock_undo),
                            getString(R.string.dock_redo),
                            getString(R.string.lagoon_edit_selection_mode),
                            getString(R.string.lagoon_edit_transform),
                            getString(R.string.lagoon_edit_flip),
                            getString(R.string.lagoon_edit_rotate),
                            getString(R.string.lagoon_edit_clear),
                        )) { _, which ->
                            when (which) {
                                0 -> { canvasView.viewModel.undo(); canvasView.requestSceneRepaint(); refreshToolbar() }
                                1 -> { canvasView.viewModel.redo(); canvasView.requestSceneRepaint(); refreshToolbar() }
                                2 -> showSelectionModeDialog()
                                3 -> toggleSelect()
                                4 -> withSelection { it.flip(true) }
                                5 -> withSelection { it.rotate(15f) }
                                6 -> confirmClearLayer()
                            }
                        }
                        .setNegativeButton(R.string.cancel_action, null)
                        .show()
                }
            }
            LagoonMenuView.Wedge.BRUSH_COLOR -> {
                if (flick) {
                    openBrushStudioForActive()
                } else {
                    androidx.appcompat.app.AlertDialog.Builder(this)
                        .setTitle(R.string.lagoon_brush_title)
                        .setItems(arrayOf(
                            getString(R.string.lagoon_brush_toggle_drawer),
                            getString(R.string.lagoon_brush_open_studio),
                            getString(R.string.lagoon_brush_color_editor),
                            getString(R.string.dock_pick),
                            getString(R.string.lagoon_brush_toggle_puck),
                        )) { _, which ->
                            when (which) {
                                0 -> leftBrushPalette.toggleDrawer()
                                1 -> openBrushStudioForActive()
                                2 -> showColorPicker()
                                3 -> togglePick()
                                4 -> {
                                    brushPuck.visibility = View.VISIBLE
                                    brushPuck.mode = if (brushPuck.mode == BrushPuckView.PuckMode.BRUSH)
                                        BrushPuckView.PuckMode.COLOR else BrushPuckView.PuckMode.BRUSH
                                }
                            }
                        }
                        .setNegativeButton(R.string.cancel_action, null)
                        .show()
                }
            }
            LagoonMenuView.Wedge.TOOLS_GUIDES -> {
                if (flick) {
                    showSymmetryDialog()
                } else {
                    androidx.appcompat.app.AlertDialog.Builder(this)
                        .setTitle(R.string.lagoon_tools_title)
                        .setItems(arrayOf(
                            getString(R.string.lagoon_tools_guides),
                            getString(R.string.lagoon_tools_symmetry),
                            getString(R.string.lagoon_tools_predictive),
                            getString(R.string.lagoon_tools_fill),
                            getString(R.string.lagoon_tools_shapes),
                        )) { _, which ->
                            when (which) {
                                0 -> showGuidesDialog()
                                1 -> showSymmetryDialog()
                                2 -> showPredictiveStrokeDialog()
                                3 -> showFloodFillDialog()
                                4 -> toggleShapesTool()
                            }
                        }
                        .setNegativeButton(R.string.cancel_action, null)
                        .show()
                }
            }
            LagoonMenuView.Wedge.VIEW_NAV -> {
                if (flick) {
                    canvasView.resetZoom()
                    toast(getString(R.string.reset_zoom_toast))
                } else {
                    androidx.appcompat.app.AlertDialog.Builder(this)
                        .setTitle(R.string.lagoon_view_title)
                        .setItems(arrayOf(
                            getString(R.string.lagoon_view_reset),
                            getString(R.string.lagoon_view_fit),
                            getString(R.string.lagoon_view_toggle_ui),
                            getString(R.string.lagoon_view_zoom_in),
                            getString(R.string.lagoon_view_zoom_out),
                            getString(R.string.lagoon_view_pins),
                        )) { _, which ->
                            when (which) {
                                0 -> { canvasView.resetZoom(); toast(getString(R.string.reset_zoom_toast)) }
                                1 -> { canvasView.fitToScreen(); toast(getString(R.string.fitted_to_screen_toast)) }
                                2 -> toggleAllUiPalettes()
                                3 -> canvasView.zoomBy(2f)
                                4 -> canvasView.zoomBy(0.5f)
                                5 -> { togglePanel(pinsPanel); pinsPanel.refresh() }
                            }
                        }
                        .setNegativeButton(R.string.cancel_action, null)
                        .show()
                }
            }
            LagoonMenuView.Wedge.UI_TOGGLE -> toggleAllUiPalettes()
        }
    }

    internal fun applyEraserMode(mode: EraserMode, persist: Boolean = true) {
        canvasView.viewModel.eraserMode = mode
        if (persist) AppSettings.putEraserMode(this, mode)
        if (::brushPanel.isInitialized) brushPanel.syncEraserMode(mode)
        if (::leftBrushPalette.isInitialized) leftBrushPalette.eraserMode = mode
        updateStripStates()
    }

    /** Positions [leftRailRestoreTab] on the left edge without intersecting [dockPanel]. */
    internal fun repositionLeftRailRestoreTab() {
        if (!::leftRailRestoreTab.isInitialized || !::overlay.isInitialized) return
        val lp = leftRailRestoreTab.layoutParams as? FrameLayout.LayoutParams ?: return
        val d = resources.displayMetrics.density
        val tabW = (48 * d).toInt()
        val tabH = (48 * d).toInt()
        val margin = (8 * d).toInt()
        val gap = (8 * d).toInt()
        var candLeft = margin
        var candTop = (74 * d).toInt()
        val dockRect = Rect()
        if (overlay.dockBounds(dockRect)) {
            val hitX = candLeft < dockRect.right + gap && candLeft + tabW > dockRect.left - gap
            val hitY = candTop < dockRect.bottom + gap && candTop + tabH > dockRect.top - gap
            if (hitX && hitY) {
                val belowTop = dockRect.bottom + gap
                val bottomLimit = if (overlay.height > 0) overlay.height - (96 * d).toInt() else Int.MAX_VALUE
                if (belowTop + tabH <= bottomLimit) {
                    candLeft = margin
                    candTop = belowTop
                } else {
                    val maxRight = (overlay.width - tabW - margin).coerceAtLeast(margin)
                    candLeft = (dockRect.right + gap).coerceAtMost(maxRight)
                    candTop = maxOf((74 * d).toInt(), dockRect.top)
                }
            }
        }
        if (lp.leftMargin != candLeft || lp.topMargin != candTop || lp.gravity != (Gravity.TOP or Gravity.START)) {
            lp.gravity = Gravity.TOP or Gravity.START
            lp.leftMargin = candLeft
            lp.topMargin = candTop
            leftRailRestoreTab.layoutParams = lp
            leftRailRestoreTab.requestLayout()
        }
    }

    internal fun setLeftRailHidden(
        hidden: Boolean,
        persist: Boolean = true,
        animate: Boolean = true,
        showToast: Boolean = true,
    ) {
        toolbarVisibility.leftRailHidden = hidden
        if (persist) AppSettings.putLeftToolbarHidden(this, hidden)
        val gen = ++leftRailAnimGen
        val d = resources.displayMetrics.density
        if (::leftBrushPalette.isInitialized) {
            leftBrushPalette.animate().cancel()
            if (hidden) {
                leftBrushPalette.setDrawerOpen(false)
                if (animate && Springs.enabled() && leftBrushPalette.width > 0 && leftBrushPalette.visibility == View.VISIBLE) {
                    leftBrushPalette.animate()
                        .translationX(-72f * d)
                        .alpha(0f)
                        .setDuration(160L)
                        .withEndAction {
                            if (gen == leftRailAnimGen) {
                                leftBrushPalette.translationX = 0f
                                leftBrushPalette.alpha = 1f
                                leftBrushPalette.selectivelyHidden = true
                                overlay.setHudWidgetVisibility(leftBrushPalette, View.GONE)
                            }
                        }
                        .start()
                } else {
                    leftBrushPalette.translationX = 0f
                    leftBrushPalette.alpha = 1f
                    leftBrushPalette.selectivelyHidden = true
                    overlay.setHudWidgetVisibility(leftBrushPalette, View.GONE)
                }
            } else {
                leftBrushPalette.selectivelyHidden = false
                leftBrushPalette.translationX = 0f
                leftBrushPalette.alpha = 1f
                overlay.setHudWidgetVisibility(leftBrushPalette, leftBrushPalette.desiredVisibility())
                if (animate && Springs.enabled() && leftBrushPalette.visibility == View.VISIBLE) {
                    Springs.showPopFromAnchor(leftBrushPalette, -14f * d, 0f)
                }
            }
        }
        if (::leftRailRestoreTab.isInitialized) {
            leftRailRestoreTab.animate().cancel()
            val showRestore = toolbarVisibility.isLeftRailRestoreTabVisible && hudConfig.leftPaletteVisible
            overlay.setHudWidgetVisibility(leftRailRestoreTab, if (showRestore) View.VISIBLE else View.GONE)
            repositionLeftRailRestoreTab()
            if (showRestore) {
                leftRailRestoreTab.post { repositionLeftRailRestoreTab() }
                if (animate && Springs.enabled()) {
                    Springs.showPopFromAnchor(leftRailRestoreTab, -10f * d, 0f)
                }
            }
        }
        if (showToast) {
            toast(getString(if (hidden) R.string.left_rail_hidden_toast else R.string.left_rail_restored_toast))
        }
    }

    internal fun toggleAllUiPalettes() {
        val nextHidden = !overlay.allPalettesHidden
        toolbarVisibility.allToolsHidden = nextHidden
        overlay.setAllPalettesHidden(nextHidden)
        lagoonMenu.uiHiddenState = nextHidden
        if (!nextHidden) {
            if (::leftBrushPalette.isInitialized) {
                leftBrushPalette.selectivelyHidden = toolbarVisibility.leftRailHidden
                overlay.setHudWidgetVisibility(leftBrushPalette, leftBrushPalette.desiredVisibility())
            }
            if (::leftRailRestoreTab.isInitialized) {
                val showRestore = toolbarVisibility.isLeftRailRestoreTabVisible && hudConfig.leftPaletteVisible
                overlay.setHudWidgetVisibility(leftRailRestoreTab, if (showRestore) View.VISIBLE else View.GONE)
                repositionLeftRailRestoreTab()
            }
            if (::brushPuck.isInitialized) {
                brushPuck.visibility = if (AppSettings.getShowBrushPuck(this)) View.VISIBLE else View.GONE
            }
        }
        toast(getString(if (nextHidden) R.string.fullscreen_ui_toast else R.string.palettes_restored_toast))
    }

    private fun showFloodFillDialog() {
        val vm = canvasView.viewModel
        val initialTool = canvasView.tool
        val initialFillMode = vm.fillMode
        val initialTolerance = vm.fillTolerance
        var committed = false
        val revertFillDialog = {
            if (!committed) {
                vm.fillMode = initialFillMode
                vm.fillTolerance = initialTolerance
                canvasView.tool = initialTool
                updateStripStates()
            }
        }
        val d = resources.displayMetrics.density
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = (16 * d).toInt()
            setPadding(p, p, p, p)
        }
        val modes = DrawingViewModel.FillMode.entries
        val modeLabels = arrayOf(
            getString(R.string.fill_solid),
            getString(R.string.fill_linear),
            getString(R.string.fill_radial),
        )
        val modeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val modeBtns = ArrayList<android.widget.Button>()
        fun syncModeBtns() {
            modeBtns.forEachIndexed { idx, btn ->
                btn.background = StudioOverlayTokens.chipBackground(d, vm.fillMode == modes[idx], cornerDp = 8f)
                btn.setTextColor(if (vm.fillMode == modes[idx]) StudioOverlayTokens.ACCENT_AMBER else StudioOverlayTokens.TEXT_PRIMARY)
            }
        }
        modes.forEachIndexed { idx, m ->
            val b = android.widget.Button(this).apply {
                text = modeLabels[idx]
                textSize = 11f
                isAllCaps = false
                minimumHeight = (48 * d).toInt()
                setOnClickListener {
                    vm.fillMode = m
                    canvasView.tool = ZoomableCanvasView.Tool.FILL
                    syncModeBtns()
                    updateStripStates()
                }
            }
            modeBtns.add(b)
            modeRow.addView(b, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = (4 * d).toInt()
            })
        }
        syncModeBtns()
        container.addView(modeRow)

        val tolLabel = TextView(this).apply {
            text = getString(R.string.fill_tolerance, vm.fillTolerance)
            setPadding(0, (12 * d).toInt(), 0, (4 * d).toInt())
        }
        val tolSeek = android.widget.SeekBar(this).apply {
            max = 180
            minimumHeight = (48 * d).toInt()
            progress = vm.fillTolerance.coerceIn(0, 180)
            setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                    vm.fillTolerance = progress
                    tolLabel.text = getString(R.string.fill_tolerance, progress)
                }
                override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
                override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
            })
        }
        container.addView(tolLabel)
        container.addView(tolSeek)

        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.flood_fill_title)
            .setView(container)
            .setPositiveButton(R.string.use_fill_btn) { _, _ ->
                committed = true
                canvasView.tool = ZoomableCanvasView.Tool.FILL
                updateStripStates()
            }
            .setNeutralButton(R.string.exit_fill_btn) { _, _ ->
                committed = true
                canvasView.tool = ZoomableCanvasView.Tool.DRAW
                updateStripStates()
            }
            .setNegativeButton(R.string.cancel_action) { _, _ -> revertFillDialog() }
            .setOnCancelListener { revertFillDialog() }
            .show()
    }

    private fun showGuidesDialog() {
        val g = canvasView.viewModel.guideState
        val items = arrayOf(
            getString(R.string.guide_off),
            getString(R.string.guide_ruler),
            getString(R.string.guide_ellipse),
            getString(R.string.guide_french_curve),
            getString(R.string.guide_perspective),
            getString(R.string.guide_rotate),
            getString(R.string.guide_center),
        )
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(getString(R.string.guides_title_fmt, g.mode.displayName))
            .setItems(items) { _, which ->
                g.ensureInitialized(canvasView.width.toFloat(), canvasView.height.toFloat())
                when (which) {
                    0 -> g.mode = GuideMode.NONE
                    1 -> g.mode = GuideMode.STRAIGHT_RULER
                    2 -> g.mode = GuideMode.ELLIPSE_GUIDE
                    3 -> {
                        if (g.mode == GuideMode.FRENCH_CURVE) g.frenchCurveVariant = (g.frenchCurveVariant + 1) % 3
                        g.mode = GuideMode.FRENCH_CURVE
                    }
                    4 -> g.mode = GuideMode.PERSPECTIVE_GRID
                    5 -> g.rotateBy(15f)
                    6 -> {
                        g.centerX = canvasView.width * 0.5f
                        g.centerY = canvasView.height * 0.5f
                        g.perspectiveHorizonY = canvasView.height * 0.45f
                    }
                }
                canvasView.requestSceneRepaint()
                updateStripStates()
            }
            .setNegativeButton(R.string.cancel_action, null)
            .show()
    }

    private fun showSymmetryDialog() {
        val vm = canvasView.viewModel
        val labels = arrayOf(
            getString(R.string.sym_off),
            getString(R.string.sym_vertical),
            getString(R.string.sym_horizontal),
            getString(R.string.sym_four_way),
            getString(R.string.sym_radial_4),
            getString(R.string.sym_radial_6),
            getString(R.string.sym_radial_8),
            getString(R.string.sym_radial_12),
            getString(R.string.sym_radial_16),
        )
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.symmetry_title)
            .setItems(labels) { _, which ->
                when (which) {
                    0 -> vm.symmetry = DrawingViewModel.Symmetry.OFF
                    1 -> vm.symmetry = DrawingViewModel.Symmetry.VERTICAL
                    2 -> vm.symmetry = DrawingViewModel.Symmetry.HORIZONTAL
                    3 -> vm.symmetry = DrawingViewModel.Symmetry.FOUR_WAY
                    4 -> { vm.symmetry = DrawingViewModel.Symmetry.RADIAL; vm.radialSymmetryAxes = 4 }
                    5 -> { vm.symmetry = DrawingViewModel.Symmetry.RADIAL; vm.radialSymmetryAxes = 6 }
                    6 -> { vm.symmetry = DrawingViewModel.Symmetry.RADIAL; vm.radialSymmetryAxes = 8 }
                    7 -> { vm.symmetry = DrawingViewModel.Symmetry.RADIAL; vm.radialSymmetryAxes = 12 }
                    8 -> { vm.symmetry = DrawingViewModel.Symmetry.RADIAL; vm.radialSymmetryAxes = 16 }
                }
                getSharedPreferences("workspace_ui", MODE_PRIVATE).edit()
                    .putInt("symmetry", vm.symmetry.ordinal)
                    .putInt("radial_axes", vm.radialSymmetryAxes)
                    .apply()
                canvasView.requestSceneRepaint()
                updateStripStates()
            }
            .setNegativeButton(R.string.cancel_action, null)
            .show()
    }

    private fun showPredictiveStrokeDialog() {
        val vm = canvasView.viewModel
        val labels = arrayOf(
            getString(R.string.guide_off),
            getString(R.string.pred_l1),
            getString(R.string.pred_l2),
            getString(R.string.pred_l3),
            getString(R.string.pred_l4),
            getString(R.string.pred_l5),
        )
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(getString(R.string.predictive_title_fmt, vm.predictiveStrokeLevel))
            .setSingleChoiceItems(labels, vm.predictiveStrokeLevel) { dialog, which ->
                vm.predictiveStrokeLevel = which
                getSharedPreferences("workspace_ui", MODE_PRIVATE).edit()
                    .putInt("predictive_level", which)
                    .apply()
                updateStripStates()
                toast(if (which == 0) getString(R.string.predictive_off_toast) else getString(R.string.predictive_level_toast, which))
                dialog.dismiss()
            }
            .setNegativeButton(R.string.cancel_action, null)
            .show()
    }

    private fun showSelectionModeDialog() {
        val vm = canvasView.viewModel
        val modes = DrawingViewModel.SelectionMode.entries
        val labels = arrayOf(
            getString(R.string.sel_marquee),
            getString(R.string.sel_lasso),
            getString(R.string.sel_wand),
        )
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.selection_tool_title)
            .setSingleChoiceItems(labels, vm.selectionMode.ordinal) { dialog, which ->
                vm.selectionMode = modes[which]
                canvasView.tool = ZoomableCanvasView.Tool.SELECT
                updateStripStates()
                dialog.dismiss()
            }
            .setNegativeButton(R.string.cancel_action, null)
            .show()
    }

    private fun showAddTextDialog() {
        val input = android.widget.EditText(this).apply {
            hint = getString(R.string.add_text_hint)
            setSingleLine()
        }
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.add_text_title)
            .setView(input)
            .setPositiveButton(R.string.place_action) { _, _ ->
                val txt = input.text.toString().trim()
                if (txt.isEmpty()) return@setPositiveButton
                placeTextBitmapOnNewLayer(txt)
            }
            .setNegativeButton(R.string.cancel_action, null)
            .show()
    }

    private fun placeTextBitmapOnNewLayer(text: String) {
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = canvasView.viewModel.currentBrush.color
            textSize = 96f
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.SANS_SERIF, android.graphics.Typeface.BOLD)
        }
        val pad = 32f
        val fm = paint.fontMetrics
        val tw = (paint.measureText(text) + pad * 2f).toInt().coerceIn(64, 2048)
        val th = (fm.descent - fm.ascent + pad * 2f).toInt().coerceIn(64, 512)
        val bmp = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        c.drawText(text, pad, pad - fm.ascent, paint)
        val dir = File(filesDir, "imports").apply { mkdirs() }
        val file = File(dir, "text_${System.currentTimeMillis()}.png")
        runCatching {
            FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            canvasView.viewModel.importImageOnNewLayer("imports/${file.name}", tw.toFloat() / th.toFloat())
            canvasView.requestSceneRepaint()
            refreshToolbar()
            toast(getString(R.string.placed_text_toast))
        }.onFailure { toast(getString(R.string.could_not_place_text_toast, it.message ?: "")) }
        bmp.recycle()
    }

    /** Wraps a panel view in a draggable FloatingPanel shell (shellOf
     *  registration keeps togglePanel working for all six panels). */
    private fun panelShell(
        key: String,
        panel: View,
        gravity: Int,
        light: Boolean = false,
        snapshotter: BackdropSnapshotter,
    ): FloatingPanel {
        val shell = FloatingPanel(this, key, { p -> snapshotter.snapshot(p) }, light = light).apply {
            snapshotStatusProvider = { p -> snapshotter.snapshotWithStatus(p) }
        }
        if (light) shell.setContent(panel) else {
            val density = resources.displayMetrics.density
            val host = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            val title = when(key) {
                "LayersPanel" -> R.string.layer_studio
                "ShapesPanel" -> R.string.shape_studio
                "BlendPanel" -> R.string.blend_studio
                "ImagePanel" -> R.string.image_studio
                else -> R.string.pin_studio
            }
            host.addView(TextView(this).apply {
                setText(title);textSize=18f;setTextColor(GlassStyle.TEXT_PRIMARY)
                setPadding((12*density).toInt(),(12*density).toInt(),(12*density).toInt(),(12*density).toInt())
                background=StudioOverlayTokens.chipBackground(density, active = false, cornerDp = 12f)
                androidx.core.view.ViewCompat.setAccessibilityHeading(this,true)
            },LinearLayout.LayoutParams(-1,-2))
            val scroll = ScrollView(this).apply { addView(panel) }
            host.addView(scroll,LinearLayout.LayoutParams(-1,
                minOf((420*density).toInt(),(resources.displayMetrics.heightPixels*0.55f).toInt())))
            host.layoutParams=FrameLayout.LayoutParams(minOf((360*density).toInt(),resources.displayMetrics.widthPixels-(64*density).toInt()),-2)
            shell.setContent(host)
        }
        val closeDesc = when (key) {
            "BrushPanel" -> getString(R.string.close_brush_panel_a11y)
            "ShapesPanel" -> getString(R.string.close_shapes_panel_a11y)
            "BlendPanel" -> getString(R.string.close_blend_panel_a11y)
            "LayersPanel" -> getString(R.string.close_layers_panel_a11y)
            "ImagePanel" -> getString(R.string.close_image_panel_a11y)
            else -> getString(R.string.close_pins_panel_a11y)
        }
        shell.setCloseContentDescription(closeDesc)
        shell.onCloseRequested = when (key) {
            "ShapesPanel" -> { { cancelShapesPanel() } }
            "BlendPanel" -> { { cancelBlendPanel() } }
            "ImagePanel" -> {
                {
                    imagePanel.cancelPendingDrag()
                    shell.dismissImmediately()
                    refreshToolbar()
                }
            }
            else -> {
                {
                    shell.dismissImmediately()
                    refreshToolbar()
                }
            }
        }
        shellOf[panel] = shell
        overlay.addShell(shell, gravity,
            bottomInsetPx = if (gravity and Gravity.BOTTOM != 0) {
                (resources.displayMetrics.density * 14).toInt()
            } else 0)
        return shell
    }

    /**
     * One icon chip: 48dp touch target, 24dp line icon, amber underline
     * dot for the ACTIVE state. [desc] is the legacy text label, kept as
     * contentDescription so TalkBack and dump-based tests keep matching.
     */
    private fun stripChip(
        row: LinearLayout, iconRes: Int, desc: String, displayLabel: String, onClick: () -> Unit,
    ): ImageButton {
        val density = resources.displayMetrics.density
        val fontScale = resources.configuration.fontScale
        val compact = HudResponsivePolicy.isCompactFormFactor(
            resources.displayMetrics.widthPixels,
            resources.displayMetrics.heightPixels,
            density,
        )
        val chip = FrameLayout(this)
        val labelHeight = (16 * density * fontScale.coerceIn(0.85f, 2.2f)).toInt()
        val label = displayLabel
        val icon = ImageButton(this).apply {
            setImageResource(iconRes)
            contentDescription = label
            tooltipText = label
            GlassStyle.iconButton(this)
            Springs.attachPressFeedback(this)
            setPadding(0, 0, 0, labelHeight)
            setOnClickListener {
                onClick()
                val nudgeStyle = when (desc) {
                    "Undo", "Zoom out" -> Springs.NudgeStyle.SPIN_CCW
                    "Redo", "Rotate" -> Springs.NudgeStyle.SPIN_CW
                    "QuickTools", "Brush", "Pick" -> Springs.NudgeStyle.TILT
                    else -> Springs.NudgeStyle.PULSE
                }
                Springs.pulse(this)
                Springs.nudgeIcon(this, nudgeStyle)
                updateStripStates()
            }
            setOnLongClickListener {
                openHudCustomize(HudSurface.TOP_PILL)
                true
            }
        }
        val iconWell = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x96071A20.toInt())
                setStroke(maxOf(1, density.toInt()), 0x4D4EDCE6)
            }
            visibility = View.GONE
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val wellSize = (28 * density).toInt()
        chip.addView(iconWell, FrameLayout.LayoutParams(
            wellSize, wellSize,
            Gravity.TOP or Gravity.CENTER_HORIZONTAL,
        ).apply {
            topMargin = (3 * density).toInt()
        })
        chip.addView(icon, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        val shownLabel = when (desc) {
            getString(R.string.project_library) -> getString(R.string.studio_short)
            getString(R.string.more_tools) -> getString(R.string.more_short)
            else -> label
        }
        val labelTv = androidx.appcompat.widget.AppCompatTextView(this).apply {
            text = shownLabel
            maxLines = 1
            ellipsize = if (compact) android.text.TextUtils.TruncateAt.END else null
            textSize = 9.5f
            setTextColor(GlassStyle.TEXT_PRIMARY)
            gravity = Gravity.CENTER
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        chip.addView(labelTv, FrameLayout.LayoutParams(-1, labelHeight, Gravity.BOTTOM))
        val valBaseW = HudResponsivePolicy.computeChipWidthPx(density, fontScale)
        val chipW = if (!toolStripVertical && !compact) {
            val measuredTextW = kotlin.math.ceil(labelTv.paint.measureText(shownLabel) + 12f * density).toInt()
            maxOf(valBaseW, measuredTextW)
        } else {
            valBaseW
        }
        val dot = View(this).apply {
            background = GradientDrawable().apply {
                setColor(GlassStyle.ACCENT)
                cornerRadius = 2f * density
            }
            visibility = View.INVISIBLE
        }
        chip.addView(dot, FrameLayout.LayoutParams(
            (density * 4).toInt(), (density * 4).toInt(),
            Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = (density * 2).toInt()
        })
        row.addView(
            chip,
            LinearLayout.LayoutParams(
                chipW,
                HudResponsivePolicy.computeChipHeightPx(density, fontScale),
            ).apply {
                if (toolStripVertical && row.childCount > 0) {
                    topMargin = (2 * density).toInt()
                }
            },
        )
        stripChips[desc] = icon
        stripChipContainers[desc] = chip
        stripIconWells[desc] = iconWell
        stripLabels[desc] = labelTv
        stripDots[desc] = dot
        return icon
    }

    private fun isStripChipActive(
        desc: String,
        vm: DrawingViewModel,
        tool: ZoomableCanvasView.Tool,
        effective: ZoomableCanvasView.Tool,
        quickOpen: Boolean,
    ): Boolean = when (desc) {
        "QuickTools" -> quickOpen || (tool == ZoomableCanvasView.Tool.DRAW && !vm.eraseOnCurrentBrush)
        "Brush" -> tool == ZoomableCanvasView.Tool.DRAW && !vm.eraseOnCurrentBrush
        "Erase" -> effective == ZoomableCanvasView.Tool.ERASE
        "Pick" -> tool == ZoomableCanvasView.Tool.EYEDROPPER
        "Select" -> tool == ZoomableCanvasView.Tool.SELECT
        "Shapes" -> tool == ZoomableCanvasView.Tool.SHAPE
        "Blend" -> tool == ZoomableCanvasView.Tool.SMUDGE
        "Fill" -> tool == ZoomableCanvasView.Tool.FILL
        "Guides" -> vm.guideState.mode != GuideMode.NONE
        "Symmetry" -> vm.symmetry != DrawingViewModel.Symmetry.OFF
        "Predictive" -> vm.predictiveStrokeLevel > 0
        "Lazy" -> vm.lazyEnabled
        else -> false
    }

    /** Recomputes the strip visuals, active-tool highlight rings/fills, and
     *  the persistent global active-mode indicator badge. */
    private fun updateStripStates() {
        val vm = canvasView.viewModel
        val tool = canvasView.tool
        val effective = canvasView.effectiveTool
        val density = resources.displayMetrics.density
        if (stripChips.isNotEmpty()) {
            stripChips["Undo"]?.isEnabled = vm.document.canUndo
            stripChips["Redo"]?.isEnabled = vm.document.canRedo
            val quickOpen = ::quickToolsPopover.isInitialized && quickToolsPopover.isOpen
            val deleteVisible = tool == ZoomableCanvasView.Tool.SELECT
            val deleteVisChanged = stripLastDeleteVisible != deleteVisible
            stripLastDeleteVisible = deleteVisible
            for ((desc, icon) in stripChips) {
                val on = isStripChipActive(desc, vm, tool, effective, quickOpen)
                val enabled = icon.isEnabled
                val onChanged = stripLastActive[desc] != on
                val enabledChanged = stripLastEnabled[desc] != enabled
                if (desc == "Delete" && deleteVisChanged) {
                    (icon.parent as? View)?.visibility =
                        if (deleteVisible) View.VISIBLE else View.GONE
                }
                if (onChanged) {
                    stripLastActive[desc] = on
                    icon.isSelected = on
                    androidx.core.view.ViewCompat.setStateDescription(
                        icon,
                        if (on) getString(R.string.tool_selected) else null,
                    )
                    icon.setColorFilter(GlassStyle.ICON_CYAN)
                    stripIconWells[desc]?.visibility = if (on) View.VISIBLE else View.GONE
                    stripLabels[desc]?.setTextColor(if (on) GlassStyle.ACCENT else GlassStyle.TEXT_PRIMARY)
                    stripChipContainers[desc]?.let { container ->
                        container.background = if (on) {
                            stripActiveDrawables.getOrPut(desc) {
                                StudioOverlayTokens.chipBackground(density, active = true, cornerDp = 10f)
                            }
                        } else {
                            null
                        }
                        Springs.setRestTranslationZ(container, if (on) 2f * density else 0f)
                    }
                    stripDots[desc]?.visibility = if (on) View.VISIBLE else View.INVISIBLE
                } else if (icon.colorFilter == null) {
                    icon.setColorFilter(GlassStyle.ICON_CYAN)
                }
                if (enabledChanged) {
                    stripLastEnabled[desc] = enabled
                    icon.alpha = if (enabled) 1f else 0.40f
                }
            }
        }
        if (::leftBrushPalette.isInitialized) {
            leftBrushPalette.activeToolIsBrushMode =
                tool == ZoomableCanvasView.Tool.DRAW || effective == ZoomableCanvasView.Tool.ERASE
        }
        if (::activeModeBadge.isInitialized) {
            val modeText = activeModeLabel()
            val accented = effective != ZoomableCanvasView.Tool.DRAW || vm.predictiveStrokeLevel > 0
            val warningColor = effective != ZoomableCanvasView.Tool.DRAW
            if (modeText != lastModeBadgeText ||
                accented != lastModeBadgeAccented ||
                warningColor != lastModeBadgeWarningColor
            ) {
                lastModeBadgeText = modeText
                lastModeBadgeAccented = accented
                lastModeBadgeWarningColor = warningColor
                activeModeBadge.text = modeText
                activeModeBadge.contentDescription = getString(R.string.active_mode_a11y, modeText)
                activeModeBadge.background = if (accented || effective == ZoomableCanvasView.Tool.DRAW) {
                    StudioOverlayTokens.chipBackground(density, active = accented, cornerDp = 12f)
                } else {
                    StudioOverlayTokens.sculptedPillBackground(density, ornate = false, cornerDp = 12f)
                }
                activeModeBadge.setTextColor(
                    if (warningColor) StudioOverlayTokens.ACCENT_AMBER
                    else StudioOverlayTokens.TEXT_PRIMARY
                )
            }
        }
    }

    internal fun activeModeLabel(): String {
        val vm = canvasView.viewModel
        val activePreset = BrushLibraryCatalog.byId(vm.activePresetId, customPresets)
        return when (canvasView.effectiveTool) {
            ZoomableCanvasView.Tool.DRAW -> {
                val brushName = activePreset?.takeIf { it.toolMode == PresetToolMode.DRAW }?.name
                    ?: vm.activeBrushDisplayName?.takeIf { it.isNotBlank() }
                    ?: getString(R.string.mode_brush)
                if (vm.predictiveStrokeLevel > 0) {
                    getString(R.string.mode_tool_pred_fmt, brushName, vm.predictiveStrokeLevel)
                } else {
                    brushName
                }
            }
            ZoomableCanvasView.Tool.ERASE -> {
                val baseEraser = activePreset?.takeIf { it.toolMode == PresetToolMode.ERASE }?.name
                    ?: getString(R.string.mode_eraser)
                getString(
                    if (vm.eraserMode == EraserMode.MASK) R.string.mode_eraser_mask_fmt
                    else R.string.mode_eraser_slice_fmt,
                    baseEraser,
                )
            }
            ZoomableCanvasView.Tool.SHAPE -> getString(
                R.string.mode_shape_fmt,
                shapesPanel.shapeLabelOf(vm.armedShapeType),
            )
            ZoomableCanvasView.Tool.SELECT -> {
                val sub = when (vm.selectionMode) {
                    DrawingViewModel.SelectionMode.MARQUEE -> getString(R.string.sel_marquee_short)
                    DrawingViewModel.SelectionMode.LASSO -> getString(R.string.sel_lasso_short)
                    DrawingViewModel.SelectionMode.MAGIC_WAND -> getString(R.string.sel_wand_short)
                }
                getString(R.string.mode_select_fmt, sub)
            }
            ZoomableCanvasView.Tool.SMUDGE -> when {
                vm.colorlessBlender -> getString(R.string.mode_blend_colorless)
                activePreset != null && activePreset.toolMode in setOf(
                    PresetToolMode.SMUDGE,
                    PresetToolMode.BLUR,
                    PresetToolMode.SHARPEN,
                ) -> activePreset.name
                else -> getString(R.string.mode_blend)
            }
            ZoomableCanvasView.Tool.FILL -> {
                val sub = when (vm.fillMode) {
                    DrawingViewModel.FillMode.SOLID -> getString(R.string.fill_solid_short)
                    DrawingViewModel.FillMode.LINEAR_GRADIENT -> getString(R.string.fill_linear_short)
                    DrawingViewModel.FillMode.RADIAL_GRADIENT -> getString(R.string.fill_radial_short)
                }
                getString(R.string.mode_fill_fmt, sub)
            }
            ZoomableCanvasView.Tool.EYEDROPPER -> getString(R.string.mode_pick)
        }
    }

    /** v0.7.0: the eyedropper is a first-class strip tool again (pen tap
     *  samples + auto-returns to drawing — see ZoomableCanvasView). */
    private fun togglePick() {
        canvasView.tool =
            if (canvasView.tool == ZoomableCanvasView.Tool.EYEDROPPER)
                ZoomableCanvasView.Tool.DRAW
            else ZoomableCanvasView.Tool.EYEDROPPER
        toast(getString(
            if (canvasView.tool == ZoomableCanvasView.Tool.EYEDROPPER)
                R.string.eyedropper_on_toast
            else R.string.back_to_drawing_toast
        ))
    }

    private fun togglePanel(panel: View, anchor: View? = null) {
        val shell = shellOf[panel] ?: return
        if (panel === brushPanel) brushPanel.syncStabilizer(canvasView.viewModel.lazyEnabled, canvasView.viewModel.lazyBrush.radiusScreen,canvasView.viewModel.lazyBrush.mode)
        val wasOpen = shell.isShowing
        // Dismiss all other panel shells first (one panel at a time)
        for (s in listOf(brushPanel, layersPanel, pinsPanel, shapesPanel, blendPanel, imagePanel)) {
            val sh = shellOf[s]
            if (sh != null && sh != shell) {
                if (s === shapesPanel) shapesPanel.clearSnapshot()
                if (s === blendPanel) blendPanel.clearSnapshot()
                sh.dismiss()
            }
        }
        if (wasOpen) {
            shell.dismiss()
        } else {
            shell.show(anchor)
        }
    }

    /** P4.4: quick lazy-stabilizer toggle (mirrors the Brush panel control). */
    private fun saveDrawingAids() {
        val vm=canvasView.viewModel
        getSharedPreferences("workspace_ui",MODE_PRIVATE).edit()
            .putInt("stabilizer",if(vm.lazyEnabled) vm.lazyBrush.mode.ordinal+1 else 0)
            .putInt("stabilizer_mode",vm.lazyBrush.mode.ordinal)
            .putFloat("stabilizer_radius",vm.lazyBrush.radiusScreen).apply()
    }
    private fun showDrawingAids() {
        val vm=canvasView.viewModel
        androidx.appcompat.app.AlertDialog.Builder(this).setTitle(R.string.drawing_aids)
            .setItems(arrayOf(getString(R.string.symmetry),getString(R.string.stabilization))) { _,which ->
                if(which==0) {
                    val labels=resources.getStringArray(R.array.symmetry_modes)
                    androidx.appcompat.app.AlertDialog.Builder(this).setTitle(R.string.symmetry)
                        .setSingleChoiceItems(labels,vm.symmetry.ordinal) { dialog,index ->
                            vm.symmetry=com.example.zoomart.model.DrawingViewModel.Symmetry.values()[index]
                            getSharedPreferences("workspace_ui",MODE_PRIVATE).edit().putInt("symmetry",index).apply()
                            canvasView.invalidate();dialog.dismiss()
                        }.setNegativeButton(android.R.string.cancel,null).show()
                } else {
                    val labels=resources.getStringArray(R.array.stabilizer_modes)
                    androidx.appcompat.app.AlertDialog.Builder(this).setTitle(R.string.stabilization)
                        .setSingleChoiceItems(labels,if(vm.lazyEnabled) vm.lazyBrush.mode.ordinal+1 else 0) { dialog,index ->
                            vm.lazyEnabled=index>0
                            if(index>0) vm.lazyBrush.mode=com.example.zoomart.model.LazyBrush.Mode.values()[index-1]
                            if(vm.lazyBrush.radiusScreen<=0) vm.lazyBrush.radiusScreen=60f
                            saveDrawingAids()
                            brushPanel.syncStabilizer(vm.lazyEnabled,vm.lazyBrush.radiusScreen,vm.lazyBrush.mode)
                            refreshToolbar();dialog.dismiss()
                        }.setNegativeButton(android.R.string.cancel,null).show()
                }
            }
            .setNegativeButton(R.string.cancel_action, null)
            .show()
    }

    private fun toggleLazy() {
        val vm = canvasView.viewModel
        vm.lazyEnabled = !vm.lazyEnabled
        if(vm.lazyEnabled && vm.lazyBrush.radiusScreen<=0f) vm.lazyBrush.radiusScreen=60f
        saveDrawingAids()
        toast(getString(if (vm.lazyEnabled) R.string.lazy_on_toast else R.string.lazy_off_toast))
        refreshToolbar()
    }

    /** P4.4: CLEAR — empties the active layer behind a confirm dialog. */
    private fun confirmClearLayer() {
        val doc = canvasView.viewModel.document
        val layer = doc.activeLayer
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.clear_layer_title)
            .setMessage(getString(R.string.clear_layer_msg, layer.name))
            .setPositiveButton(R.string.clear_layer_btn) { _, _ ->
                if (doc.clearActiveLayer()) {
                    canvasView.requestSceneRepaint()
                    toast(getString(R.string.layer_cleared_toast))
                }
                refreshToolbar()
            }
            .setNegativeButton(R.string.cancel_action, null)
            .show()
    }

    /**
     * P3.1: the Shapes toolbar button toggles the SHAPE tool; the panel
     * opens alongside. Tapping it again returns to plain drawing.
     */
    private fun toggleShapesTool() {
        if (canvasView.tool == ZoomableCanvasView.Tool.SHAPE) {
            shapesPanel.clearSnapshot()
            canvasView.tool = ZoomableCanvasView.Tool.DRAW
            shellOf[shapesPanel]?.dismiss()
            toast(getString(R.string.back_to_drawing_toast))
        } else {
            val prevTool = canvasView.tool
            shapesPanel.captureSnapshot(prevTool)
            canvasView.tool = ZoomableCanvasView.Tool.SHAPE
            togglePanel(shapesPanel)
            shapesPanel.syncToggles()
            toast(getString(R.string.shapes_tool_toast,
                canvasView.viewModel.armedShapeType.name.lowercase()))
        }
        updateStripStates()
    }

    private fun cancelShapesPanel() {
        canvasView.cancelActiveGesture()
        val prevTool = shapesPanel.revertSnapshot() ?: ZoomableCanvasView.Tool.DRAW
        canvasView.tool = prevTool
        shellOf[shapesPanel]?.dismissImmediately()
        canvasView.requestSceneRepaint()
        refreshToolbar()
    }

    private fun cancelBlendPanel() {
        canvasView.cancelActiveGesture()
        val prevTool = blendPanel.revertSnapshot() ?: ZoomableCanvasView.Tool.DRAW
        canvasView.tool = prevTool
        shellOf[blendPanel]?.dismissImmediately()
        canvasView.requestSceneRepaint()
        refreshToolbar()
    }

    /** P3.3: the Blend toolbar button arms the smudge tool + its panel. */
    private fun toggleBlendTool() {
        if (canvasView.tool == ZoomableCanvasView.Tool.SMUDGE) {
            blendPanel.clearSnapshot()
            canvasView.tool = ZoomableCanvasView.Tool.DRAW
            shellOf[blendPanel]?.dismiss()
            toast(getString(R.string.back_to_drawing_toast))
        } else {
            val prevTool = canvasView.tool
            blendPanel.captureSnapshot(prevTool)
            canvasView.tool = ZoomableCanvasView.Tool.SMUDGE
            togglePanel(blendPanel)
            blendPanel.syncFromVm()
            toast(getString(R.string.blend_tool_toast))
        }
        updateStripStates()
    }

    private fun toggleSelect() {
        canvasView.tool =
            if (canvasView.tool == ZoomableCanvasView.Tool.SELECT) ZoomableCanvasView.Tool.DRAW
            else ZoomableCanvasView.Tool.SELECT
        if (canvasView.tool != ZoomableCanvasView.Tool.SELECT) {
            canvasView.viewModel.document.selection.clear()
        }
        toast(getString(
            if (canvasView.tool == ZoomableCanvasView.Tool.SELECT) R.string.select_tool_toast
            else R.string.back_to_drawing_toast
        ))
    }

    private fun withSelection(action: (com.example.zoomart.model.SelectionModel) -> Unit) {
        val sel = canvasView.viewModel.document.selection
        if (sel.isEmpty) {
            toast(getString(R.string.nothing_selected_toast))
            return
        }
        sel.beginTransform()
        action(sel)
        sel.endTransform()
        canvasView.requestSceneRepaint()
        refreshToolbar()
    }

    private fun showColorPicker() {
        // v0.7.0: circular color wheel replaces the HSV dialog — Cancel/Back reverts
        // uncommitted color changes while OK confirms the selected color.
        val initialColor = canvasView.viewModel.currentBrush.color
        var committed = false
        val revertColor = {
            if (!committed) {
                canvasView.viewModel.currentBrush =
                    canvasView.viewModel.currentBrush.copy(color = initialColor)
                brushPanel.syncFrom(canvasView.viewModel.currentBrush)
                updateSwatch()
            }
        }
        ColorWheelView(this).apply {
            color = initialColor
            onColorChanged { color ->
                canvasView.viewModel.currentBrush =
                    canvasView.viewModel.currentBrush.copy(color = color)
                brushPanel.syncFrom(canvasView.viewModel.currentBrush)
                updateSwatch()
            }
        }.let { wheel ->
            androidx.appcompat.app.AlertDialog.Builder(this@MainActivity)
                .setTitle(R.string.color_title)
                .setView(wheel)
                .setPositiveButton(R.string.ok_action) { _, _ -> committed = true }
                .setNegativeButton(R.string.cancel_action) { _, _ -> revertColor() }
                .setOnCancelListener { revertColor() }
                .show()
        }
    }

    private fun updateSwatch() {
        val activeColor = canvasView.viewModel.currentBrush.color
        if (::leftBrushPalette.isInitialized) {
            leftBrushPalette.setActiveColor(activeColor)
        }
    }

    // ----- image import (Infinite-Design-style: place images from Gallery) -----

    private fun launchImageImportSaf() {
        canvasView.cancelActiveGesture()
        flushPendingSnapshotNow()
        com.example.zoomart.model.SessionJournal.flush(250L)
        queueSessionSave()
        importLauncher.launch("image/*")
    }

    private fun importImage(uri: Uri) {
        toast(getString(R.string.importing_image_toast))
        Thread {
            var output: File? = null
            var bitmap: Bitmap? = null
            try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                check(bounds.outWidth > 0 && bounds.outHeight > 0) { "Unreadable image" }
                var sample = 1
                while (max(bounds.outWidth, bounds.outHeight) / sample > 2048) sample *= 2
                val decoded = contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
                } ?: error("Could not decode image")
                bitmap = decoded
                val orientation = runCatching {
                    contentResolver.openInputStream(uri)?.use {
                        android.media.ExifInterface(it).getAttributeInt(
                            android.media.ExifInterface.TAG_ORIENTATION, 1)
                    } ?: 1
                }.getOrDefault(1)
                val matrix = android.graphics.Matrix().apply {
                    when (orientation) {
                        2 -> setScale(-1f, 1f)
                        3 -> setRotate(180f)
                        4 -> setScale(1f, -1f)
                        5 -> { setRotate(90f); postScale(-1f, 1f) }
                        6 -> setRotate(90f)
                        7 -> { setRotate(270f); postScale(-1f, 1f) }
                        8 -> setRotate(270f)
                    }
                }
                val oriented = if (matrix.isIdentity) decoded else
                    Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
                if (oriented !== decoded) decoded.recycle()
                bitmap = oriented
                val dir = File(filesDir, "imports").apply { mkdirs() }
                val file = File.createTempFile("imp_", ".png", dir)
                output = file
                FileOutputStream(file).use { check(oriented.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                val aspect = oriented.width.toFloat() / oriented.height
                runOnUiThread {
                    if (isDestroyed || isFinishing) { file.delete(); return@runOnUiThread }
                    canvasView.viewModel.importImageOnNewLayer("imports/" + file.name, aspect)
                    canvasView.requestSceneRepaint()
                    refreshToolbar()
                    toast(getString(R.string.image_placed_toast))
                }
            } catch (t: Throwable) {
                output?.delete()
                Log.e(TAG, "Import failed", t)
                runOnUiThread { if (!isDestroyed) toast(getString(R.string.import_failed_toast, t.message ?: "")) }
            } finally { bitmap?.recycle() }
        }.start()
    }

    // ----- exports -----

    /** Capture on the UI thread using CoW geometry; workers never share mutable geometry or Paint with the screen. */
    private fun exportSnapshot(): ZoomableCanvasView = ZoomableCanvasView(this).also { copy ->
        copy.viewModel.restore(
            com.example.zoomart.model.SessionWriter.capture(
                canvasView.viewModel.document,
                canvasView.viewModel.camera,
            )
        )
        copy.layout(0, 0, canvasView.width.coerceAtLeast(1), canvasView.height.coerceAtLeast(1))
        copy.canvasRotationDegrees = canvasView.canvasRotationDegrees
    }

    private fun previewImage(bitmap: Bitmap) = android.widget.ImageView(this).apply {
        setImageBitmap(bitmap); adjustViewBounds=true; scaleType=android.widget.ImageView.ScaleType.FIT_CENTER
        maxHeight=(240*resources.displayMetrics.density).toInt()
        contentDescription=getString(R.string.artwork_preview)
    }

    private fun thumbnail(source: Bitmap): Bitmap {
        val factor=384f/maxOf(source.width,source.height)
        val scaled=Bitmap.createScaledBitmap(source,(source.width*factor).toInt().coerceAtLeast(1),(source.height*factor).toInt().coerceAtLeast(1),true)
        return if(scaled===source) source.copy(Bitmap.Config.ARGB_8888,false) else scaled
    }

    private fun previewPng(entireDrawing: Boolean) {
        if(exportRunning) return
        val snapshot=try { exportSnapshot() } catch(e: Exception) { toast(e.message ?: getString(R.string.could_not_prepare_preview));return }
        exportRunning=true
        Thread {
            val result=runCatching { if(entireDrawing) PngExporter.renderBitmap(snapshot,512) else PngExporter.renderViewport(snapshot,512) }
            runOnUiThread {
                exportRunning=false
                if(isDestroyed || isFinishing) { result.getOrNull()?.recycle();return@runOnUiThread }
                val image=result.getOrNull()
                if(image==null) { toast(getString(R.string.could_not_render_preview));return@runOnUiThread }
                androidx.appcompat.app.AlertDialog.Builder(this).setTitle(R.string.export_preview)
                    .setView(previewImage(image)).setNegativeButton(R.string.cancel_action,null)
                    .setPositiveButton(R.string.export_now) { _,_ -> exportPng(entireDrawing) }.show()
            }
        }.start()
    }

    private fun exportPng(entireDrawing: Boolean = false) {
        if (exportRunning) return
        val snapshot = try { exportSnapshot() } catch (e: Exception) {
            toast(getString(R.string.could_not_prepare_export, e.message ?: "")); return
        }
        exportRunning = true
        toast(getString(R.string.rendering_png_toast))
        Thread {
            try {
                val name = "zoomart_" + System.currentTimeMillis() + ".png"
                val bmp = if (entireDrawing) PngExporter.renderBitmap(snapshot) else PngExporter.renderViewport(snapshot)
                val preview=thumbnail(bmp)
                val where = try { MediaSaver.saveToGallery(this@MainActivity, bmp, name)
                    ?: run {
                        val dir = getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: File(filesDir, "exports")
                        dir.mkdirs()
                        val file = File(dir, name)
                        FileOutputStream(file).use {
                            bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
                        }
                        file.absolutePath
                    }
                } finally { bmp.recycle() }
                Log.i(TAG, "PNG saved: " + where)
                runOnUiThread { showExportResult(where, "image/png",preview) }
            } catch (t: Throwable) {
                Log.e(TAG, "PNG export failed", t)
                runOnUiThread { toast(getString(R.string.png_export_failed_toast, t.message ?: "")) }
            } finally {
                runOnUiThread { exportRunning = false }
            }
        }.start()
    }

    private fun exportVideo() {
        if (exportRunning) return
        val bookmarks = canvasView.viewModel.document.bookmarks.toList()
        if (bookmarks.isEmpty()) {
            toast(getString(R.string.add_pins_first_toast))
            return
        }
        val snapshot = try { exportSnapshot() } catch (e: Exception) {
            toast(getString(R.string.could_not_prepare_export, e.message ?: "")); return
        }
        exportRunning = true
        toast(getString(R.string.recording_tour_toast, bookmarks.size))
        Thread {
            try {
                val dir = getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: File(filesDir, "exports")
                dir.mkdirs()
                val file = File(dir, "zoomart_tour_" + System.currentTimeMillis() + ".mp4")
                ZoomVideoExporter.export(snapshot, bookmarks, file)
                val where = MediaSaver.saveVideoToGallery(this@MainActivity, file) ?: file.absolutePath
                Log.i(TAG, "Video saved: " + file.absolutePath)
                val preview=runCatching {
                    val retriever=android.media.MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(file.path)
                        retriever.getFrameAtTime(0)?.let { frame -> try { thumbnail(frame) } finally { frame.recycle() } }
                    } finally { retriever.release() }
                }.getOrNull()
                runOnUiThread { showExportResult(where, "video/mp4",preview) }
            } catch (t: Throwable) {
                Log.e(TAG, "Video export failed", t)
                runOnUiThread { toast(getString(R.string.video_export_failed_toast, t.message ?: "")) }
            } finally {
                runOnUiThread { exportRunning = false }
            }
        }.start()
    }

    // ----- session persistence -----

    private fun showExportResult(where: String, mime: String, preview: Bitmap? = null) {
        if (isFinishing || isDestroyed) { preview?.recycle();return }
        val gallery = where.startsWith("content:")
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(if (mime == "image/png") R.string.image_saved_title else R.string.video_saved_title)
            .setView(preview?.let { previewImage(it) })
            .setMessage(if (gallery) R.string.saved_gallery_msg else R.string.saved_device_msg)
            .setNegativeButton(R.string.done_action, null)
            .setPositiveButton(R.string.share_action) { _, _ ->
                val uri = if (gallery) Uri.parse(where) else
                    androidx.core.content.FileProvider.getUriForFile(this, "$packageName.exports", File(where))
                val share = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = mime
                    putExtra(android.content.Intent.EXTRA_STREAM, uri)
                    clipData = android.content.ClipData.newRawUri(getString(R.string.export_clip_label), uri)
                    addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(android.content.Intent.createChooser(share, getString(R.string.share_artwork)))
            }.show()
    }

    private fun attachDocumentJournalListener() {
        val doc = canvasView.viewModel.document
        val sf = sessionFile
        doc.onMutationCommitted = { event ->
            val vm = canvasView.viewModel
            when (event) {
                is com.example.zoomart.model.DrawingDocument.MutationEvent.StrokeGroupAdded ->
                    com.example.zoomart.model.SessionJournal.appendStrokeGroup(
                        sf, event.layerIndex, event.strokes, vm.camera, vm.document.levelTree)
                is com.example.zoomart.model.DrawingDocument.MutationEvent.ShapeAdded ->
                    com.example.zoomart.model.SessionJournal.appendShape(
                        sf, event.layerIndex, event.shape, vm.camera, vm.document.levelTree)
                is com.example.zoomart.model.DrawingDocument.MutationEvent.SmudgeAdded ->
                    com.example.zoomart.model.SessionJournal.appendSmudge(
                        sf, event.layerIndex, event.smudge, vm.camera, vm.document.levelTree)
                com.example.zoomart.model.DrawingDocument.MutationEvent.SnapshotNeeded ->
                    scheduleDebouncedJournalSnapshot()
            }
        }
    }

    private fun scheduleDebouncedJournalSnapshot() {
        snapshotPending = true
        mainHandler.removeCallbacks(pendingSnapshotRunnable)
        if (!::canvasView.isInitialized || !canvasView.isDrawing) {
            mainHandler.postDelayed(pendingSnapshotRunnable, SNAPSHOT_DEBOUNCE_MS)
        }
    }

    private fun flushJournalSnapshotNow() {
        if (!::canvasView.isInitialized) return
        val vm = canvasView.viewModel
        com.example.zoomart.model.SessionJournal.enqueueSnapshot(
            sessionFile,
            com.example.zoomart.model.SessionWriter.capture(vm.document, vm.camera),
        )
    }

    private fun flushPendingSnapshotNow() {
        mainHandler.removeCallbacks(pendingSnapshotRunnable)
        if (snapshotPending) {
            snapshotPending = false
            flushJournalSnapshotNow()
        }
    }

    private fun onCanvasDrawingActivityChanged(active: Boolean) {
        if (active) {
            mainHandler.removeCallbacks(pendingSnapshotRunnable)
            mainHandler.removeCallbacks(autosaveRunnable)
        } else {
            if (snapshotPending) {
                mainHandler.removeCallbacks(pendingSnapshotRunnable)
                mainHandler.postDelayed(pendingSnapshotRunnable, SNAPSHOT_DEBOUNCE_MS)
            }
            scheduleAutosave()
        }
    }

    private fun resolveActiveProjectFile(): File? {
        val path = AppSettings.getActiveProjectPath(this) ?: return null
        val file = File(path)
        return if (com.example.zoomart.model.ProjectLibrary(filesDir).isOwnedProjectFile(file)) {
            file
        } else {
            AppSettings.putActiveProjectPath(this, null)
            null
        }
    }

    internal fun saveCurrentProjectForTest(name: String): File {
        val snapshot = com.example.zoomart.model.SessionWriter.capture(
            canvasView.viewModel.document,
            canvasView.viewModel.camera,
        )
        val entry = com.example.zoomart.model.ProjectLibrary(filesDir).save(name, snapshot)
        AppSettings.putActiveProjectPath(this, entry.file.absolutePath)
        saveSession(quiet = true)
        return entry.file
    }

    private fun manualSaveProject(promptIfNew: Boolean) {
        if (resolveActiveProjectFile() != null) {
            saveSession(quiet = false)
            return
        }
        if (!promptIfNew) {
            try {
                saveCurrentProjectForTest(getString(R.string.untitled_project))
                toast(getString(R.string.session_saved_toast))
            } catch (t: Throwable) {
                Log.e(TAG, "Project save failed", t)
                toast(getString(R.string.save_failed_msg_toast, t.message ?: ""))
            }
            return
        }
        val input = android.widget.EditText(this).apply {
            setText(getString(R.string.untitled_project))
            isSingleLine = true
            selectAll()
            filters = arrayOf(android.text.InputFilter.LengthFilter(80))
        }
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.project_name)
            .setView(input)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.save_checkpoint) { _, _ ->
                try {
                    saveCurrentProjectForTest(input.text.toString())
                    toast(getString(R.string.session_saved_toast))
                } catch (t: Throwable) {
                    Log.e(TAG, "Project save failed", t)
                    toast(getString(R.string.save_failed_msg_toast, t.message ?: ""))
                }
            }
            .show()
    }

    private fun queueSessionSave() {
        if (!::canvasView.isInitialized) return
        flushPendingSnapshotNow()
        val checkpointSeq = com.example.zoomart.model.SessionJournal.currentSeq(sessionFile)
        val snapshot = com.example.zoomart.model.SessionWriter.capture(canvasView.viewModel.document, canvasView.viewModel.camera)
        val app = applicationContext
        com.example.zoomart.model.SessionWriter.enqueue(sessionFile, snapshot, checkpointSeq) { error ->
            if (error == null) AppSettings.noteSessionSaved(app)
            else { Log.e(TAG, "Background save failed", error)
                mainHandler.post { if (!isDestroyed) toast(getString(R.string.background_save_failed_toast)) }
            }
        }
        resolveActiveProjectFile()?.let { linkedProject ->
            com.example.zoomart.model.SessionWriter.enqueue(
                linkedProject,
                snapshot,
                checkpointSeq = 0L,
                useJournal = false,
            ) { error ->
                if (error != null) Log.e(TAG, "Linked project autosave failed", error)
            }
        }
    }

    private fun saveSession(quiet: Boolean): Boolean {
        return try {
            flushPendingSnapshotNow()
            val seq = com.example.zoomart.model.SessionJournal.currentSeq(sessionFile)
            val snapshot = com.example.zoomart.model.SessionWriter.capture(
                canvasView.viewModel.document, canvasView.viewModel.camera)
            com.example.zoomart.model.SessionWriter.write(sessionFile, snapshot, seq)
            resolveActiveProjectFile()?.let { linkedProject ->
                com.example.zoomart.model.SessionWriter.write(
                    linkedProject,
                    snapshot,
                    checkpointSeq = 0L,
                    useJournal = false,
                )
            }
            // v0.7.0: record that a session exists so the title page can offer Resume.
            AppSettings.noteSessionSaved(this)
            if (!quiet) toast(getString(R.string.session_saved_toast))
            true
        } catch (t: Throwable) {
            Log.e(TAG, "Session save failed", t)
            if (!quiet) toast(getString(R.string.save_failed_msg_toast, t.message ?: ""))
            false
        }
    }

    private fun loadSession() {
        com.example.zoomart.model.SessionWriter.latest(sessionFile)?.let {
            canvasView.viewModel.restore(it); canvasView.requestSceneRepaint(); return
        }
        val recovery = com.example.zoomart.model.SessionJournal.recover(sessionFile, crashFile)
        val recovered = recovery.session
        if (recovered != null) {
            canvasView.viewModel.restore(recovered)
            if (recovery.recoveredFromCrash) {
                if (saveSession(quiet = true)) AtomicFile(crashFile).delete()
                toast(getString(R.string.session_recovered_crash_toast))
            } else if (recovery.replayedJournalEntries > 0) {
                queueSessionSave()
                toast(getString(R.string.session_restored_toast))
            } else {
                toast(getString(R.string.session_restored_toast))
            }
            canvasView.requestSceneRepaint()
            return
        }
        if (recovery.unreadableBaseError != null) {
            val f = sessionFile
            runCatching {
                f.copyTo(File(filesDir, "unreadable_session_${System.currentTimeMillis()}.json"))
            }
            toast(getString(R.string.session_unreadable_toast))
        }
    }

    override fun onPause() {
        mainHandler.removeCallbacks(autosaveRunnable)
        canvasView.cancelActiveGesture()
        super.onPause()
        flushPendingSnapshotNow()
        com.example.zoomart.model.SessionJournal.flush(250L)
        queueSessionSave()
    }

    private fun scheduleAutosave() {
        mainHandler.removeCallbacks(autosaveRunnable)
        val interval = AppSettings.getAutosaveMs(this)
        if (interval > 0L) mainHandler.postDelayed(autosaveRunnable, interval)
    }

    override fun onResume() {
        super.onResume()
        val wantVertical = AppSettings.getDockOrientation(this) == 1
        if (wantVertical != toolStripVertical && ::backdropSnapshotter.isInitialized && ::overlay.isInitialized) {
            getSharedPreferences("zoomart_panels", MODE_PRIVATE).edit()
                .remove("Dock.x")
                .remove("Dock.y")
                .apply()
            createDockShell(backdropSnapshotter, replaceExisting = true)
            rebuildToolStrip()
            updateStripStates()
        }
        val latestHud = HudPreferencesStore.load(this)
        if (latestHud != hudConfig) {
            applyHudConfig(latestHud, persist = false)
        }
        overlay.autoHideEnabled = AppSettings.getAutoHide(this)
        canvasView.fingerDrawingEnabled = AppSettings.getFingerDrawing(this)
        if (::lagoonMenu.isInitialized) {
            val mirrored = AppSettings.getLagoonMirrored(this)
            lagoonMenu.mirrored = mirrored
            val lp = lagoonMenu.layoutParams as? FrameLayout.LayoutParams
            if (lp != null) {
                lp.gravity = Gravity.BOTTOM or (if (mirrored) Gravity.END else Gravity.START)
                lagoonMenu.layoutParams = lp
            }
            if (::activeModeBadge.isInitialized) {
                val badgeLp = activeModeBadge.layoutParams as? FrameLayout.LayoutParams
                if (badgeLp != null) {
                    badgeLp.gravity = Gravity.BOTTOM or (if (mirrored) Gravity.START else Gravity.END)
                    activeModeBadge.layoutParams = badgeLp
                }
            }
        }
        if (::brushPuck.isInitialized) {
            overlay.setHudWidgetVisibility(
                brushPuck,
                if (AppSettings.getShowBrushPuck(this)) View.VISIBLE else View.GONE,
            )
        }
        scheduleAutosave()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::canvasView.isInitialized) {
            canvasView.trimMemory(level)
        }
        BrushTextureCache.trimMemory(level)
    }

    override fun onLowMemory() {
        super.onLowMemory()
        if (::canvasView.isInitialized) {
            canvasView.trimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
        }
        BrushTextureCache.trimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
    }

    private fun handleDocumentLimitNotice(notice: DocumentLimits.LimitNotice) {
        if (!reportedLimits.add(notice.kind to notice.severity)) return
        val msg = when (notice.kind to notice.severity) {
            DocumentLimits.LimitKind.DEPTH to DocumentLimits.LimitSeverity.WARNING ->
                getString(R.string.limit_depth_warning, notice.current, notice.limit)
            DocumentLimits.LimitKind.DEPTH to DocumentLimits.LimitSeverity.REACHED ->
                getString(R.string.limit_depth_reached, notice.limit)
            DocumentLimits.LimitKind.LEVELS to DocumentLimits.LimitSeverity.WARNING ->
                getString(R.string.limit_levels_warning, notice.current, notice.limit)
            DocumentLimits.LimitKind.LEVELS to DocumentLimits.LimitSeverity.REACHED ->
                getString(R.string.limit_levels_reached, notice.limit)
            DocumentLimits.LimitKind.OBJECTS to DocumentLimits.LimitSeverity.WARNING ->
                getString(R.string.limit_objects_warning, notice.current, notice.limit)
            DocumentLimits.LimitKind.OBJECTS to DocumentLimits.LimitSeverity.REACHED ->
                getString(R.string.limit_objects_reached, notice.limit)
            DocumentLimits.LimitKind.POINTS to DocumentLimits.LimitSeverity.WARNING ->
                getString(R.string.limit_points_warning, notice.current, notice.limit)
            else ->
                getString(R.string.limit_points_reached, notice.limit)
        }
        toast(msg)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (!::canvasView.isInitialized) return
        val vm = canvasView.viewModel
        outState.putString(STATE_TOOL, canvasView.tool.name)
        outState.putString(STATE_ACTIVE_PRESET_ID, vm.activePresetId)
        outState.putString(STATE_ACTIVE_BRUSH_DISPLAY_NAME, vm.activeBrushDisplayName)
        outState.putString(
            STATE_BRUSH_SPEC_JSON,
            com.example.zoomart.model.BrushPresetCodec.toJson(
                BrushPreset(id = "__state__", name = "", category = BrushCategory.CUSTOM, spec = vm.currentBrush)
            ),
        )
        outState.putBoolean(STATE_ERASE_ON_BRUSH, vm.eraseOnCurrentBrush)
        outState.putFloat(STATE_ERASER_RADIUS, vm.eraserRadiusWorld)
        outState.putBoolean(STATE_COLORLESS_BLENDER, vm.colorlessBlender)
        outState.putString(STATE_ERASER_MODE, vm.eraserMode.name)
        outState.putBoolean(STATE_LEFT_RAIL_HIDDEN, toolbarVisibility.leftRailHidden)
        outState.putFloat(STATE_CANVAS_ROTATION, canvasView.canvasRotationDegrees)

        val openPanelName = when {
            ::brushPanel.isInitialized && shellOf[brushPanel]?.isShowing == true -> "brush"
            ::layersPanel.isInitialized && shellOf[layersPanel]?.isShowing == true -> "layers"
            ::pinsPanel.isInitialized && shellOf[pinsPanel]?.isShowing == true -> "pins"
            ::shapesPanel.isInitialized && shellOf[shapesPanel]?.isShowing == true -> "shapes"
            ::blendPanel.isInitialized && shellOf[blendPanel]?.isShowing == true -> "blend"
            ::imagePanel.isInitialized && shellOf[imagePanel]?.isShowing == true -> "image"
            else -> null
        }
        outState.putString(STATE_OPEN_PANEL, openPanelName)

        if (::overlay.isInitialized) {
            outState.putBoolean(STATE_PALETTES_HIDDEN, overlay.allPalettesHidden)
        }
        if (::leftBrushPalette.isInitialized) {
            outState.putBoolean(STATE_DRAWER_OPEN, leftBrushPalette.drawerOpen)
            outState.putString(STATE_DRAWER_CATEGORY, leftBrushPalette.activeCategory.name)
        }
        if (::brushPuck.isInitialized) {
            outState.putString(STATE_PUCK_MODE, brushPuck.mode.name)
            outState.putFloat(STATE_PUCK_TX, brushPuck.translationX)
            outState.putFloat(STATE_PUCK_TY, brushPuck.translationY)
        }
        if (::brushStudioModal.isInitialized) {
            outState.putBoolean(STATE_STUDIO_OPEN, brushStudioModal.isOpen)
            outState.putString(STATE_STUDIO_TAB, brushStudioModal.currentTab.name)
            outState.putString(STATE_STUDIO_EDITING_ID, brushStudioModal.currentEditingPresetId)
            outState.putString(
                STATE_STUDIO_SPEC_JSON,
                com.example.zoomart.model.BrushPresetCodec.toJson(
                    BrushPreset(
                        id = "__studio__",
                        name = "",
                        category = BrushCategory.CUSTOM,
                        spec = brushStudioModal.currentWorkingSpec,
                    )
                ),
            )
        }
        if (::quickToolsPopover.isInitialized) {
            outState.putBoolean(STATE_QUICK_TOOLS_OPEN, quickToolsPopover.isOpen)
        }
        if (::hudCustomizeModal.isInitialized) {
            outState.putBoolean(STATE_CUSTOMIZE_OPEN, hudCustomizeModal.isOpen)
            outState.putString(STATE_CUSTOMIZE_SURFACE, hudCustomizeModal.activeSurface.name)
        }
    }

    private fun restoreUiState(state: Bundle) {
        val vm = canvasView.viewModel
        state.getString(STATE_TOOL)?.let { name ->
            runCatching { ZoomableCanvasView.Tool.valueOf(name) }.getOrNull()?.let { canvasView.tool = it }
        }
        state.getString(STATE_ACTIVE_PRESET_ID)?.let { vm.activePresetId = it }
        vm.activeBrushDisplayName = state.getString(STATE_ACTIVE_BRUSH_DISPLAY_NAME)
        state.getString(STATE_BRUSH_SPEC_JSON)?.let { json ->
            BrushPreset.fromJson(json)?.spec?.let { vm.currentBrush = it }
        }
        if (state.containsKey(STATE_ERASE_ON_BRUSH)) {
            vm.eraseOnCurrentBrush = state.getBoolean(STATE_ERASE_ON_BRUSH, false)
        }
        if (state.containsKey(STATE_ERASER_RADIUS)) {
            vm.eraserRadiusWorld = state.getFloat(STATE_ERASER_RADIUS, vm.eraserRadiusWorld)
        }
        if (state.containsKey(STATE_COLORLESS_BLENDER)) {
            vm.colorlessBlender = state.getBoolean(STATE_COLORLESS_BLENDER, false)
        }
        state.getString(STATE_ERASER_MODE)?.let { raw ->
            EraserMode.entries.firstOrNull { it.name == raw }?.let { applyEraserMode(it, persist = false) }
        }
        if (state.containsKey(STATE_LEFT_RAIL_HIDDEN)) {
            setLeftRailHidden(state.getBoolean(STATE_LEFT_RAIL_HIDDEN, false), persist = false, animate = false, showToast = false)
        }
        if (state.containsKey(STATE_CANVAS_ROTATION)) {
            canvasView.canvasRotationDegrees = state.getFloat(STATE_CANVAS_ROTATION, 0f)
        }
        brushPanel.syncFrom(vm.currentBrush)
        updateSwatch()
        syncBrushPuck()
        if (::leftBrushPalette.isInitialized) {
            leftBrushPalette.activePresetId = vm.activePresetId
            leftBrushPalette.colorlessBlenderActive = vm.colorlessBlender
            state.getString(STATE_DRAWER_CATEGORY)?.let { name ->
                BrushCategory.entries.firstOrNull { it.name == name }?.let { leftBrushPalette.activeCategory = it }
            }
            leftBrushPalette.setDrawerOpen(state.getBoolean(STATE_DRAWER_OPEN, false))
        }
        if (::brushPuck.isInitialized) {
            val mode = state.getString(STATE_PUCK_MODE)
                ?.let { name -> BrushPuckView.PuckMode.entries.firstOrNull { it.name == name } }
                ?: BrushPuckView.PuckMode.BRUSH
            val tx = state.getFloat(STATE_PUCK_TX, brushPuck.translationX)
            val ty = state.getFloat(STATE_PUCK_TY, brushPuck.translationY)
            brushPuck.restorePuckState(mode, tx, ty)
        }
        val palettesHidden = state.getBoolean(STATE_PALETTES_HIDDEN, false)
        toolbarVisibility.allToolsHidden = palettesHidden
        overlay.setAllPalettesHidden(palettesHidden)
        if (!palettesHidden) {
            if (::leftBrushPalette.isInitialized) {
                leftBrushPalette.selectivelyHidden = toolbarVisibility.leftRailHidden
                overlay.setHudWidgetVisibility(leftBrushPalette, leftBrushPalette.desiredVisibility())
            }
            if (::leftRailRestoreTab.isInitialized) {
                val showRestore = toolbarVisibility.isLeftRailRestoreTabVisible && hudConfig.leftPaletteVisible
                overlay.setHudWidgetVisibility(leftRailRestoreTab, if (showRestore) View.VISIBLE else View.GONE)
                repositionLeftRailRestoreTab()
            }
        }
        if (::lagoonMenu.isInitialized) {
            lagoonMenu.uiHiddenState = palettesHidden
        }
        if (!palettesHidden) {
            val targetPanel = when (state.getString(STATE_OPEN_PANEL)) {
                "brush" -> brushPanel
                "layers" -> { layersPanel.refresh(); layersPanel }
                "pins" -> { pinsPanel.refresh(); pinsPanel }
                "shapes" -> { shapesPanel.syncToggles(); shapesPanel }
                "blend" -> { blendPanel.syncFromVm(); blendPanel }
                "image" -> { imagePanel.refresh(); imagePanel }
                else -> null
            }
            targetPanel?.let { shellOf[it]?.show() }
            if (::quickToolsPopover.isInitialized && state.getBoolean(STATE_QUICK_TOOLS_OPEN, false)) {
                overlay.post {
                    if (::quickToolsPopover.isInitialized && !quickToolsPopover.isOpen) {
                        toggleQuickToolsPopover(stripChips["QuickTools"])
                    }
                }
            }
            if (::hudCustomizeModal.isInitialized && state.getBoolean(STATE_CUSTOMIZE_OPEN, false)) {
                val surf = state.getString(STATE_CUSTOMIZE_SURFACE)
                    ?.let { name -> HudSurface.entries.firstOrNull { it.name == name } }
                    ?: HudSurface.TOP_PILL
                hudCustomizeModal.open(hudConfig, surf)
            }
        }
        if (::brushStudioModal.isInitialized && state.getBoolean(STATE_STUDIO_OPEN, false)) {
            val studioSpec = state.getString(STATE_STUDIO_SPEC_JSON)
                ?.let { BrushPreset.fromJson(it)?.spec }
                ?: vm.currentBrush
            val studioTab = state.getString(STATE_STUDIO_TAB)
                ?.let { name -> BrushStudioModal.Tab.entries.firstOrNull { it.name == name } }
                ?: BrushStudioModal.Tab.PROPERTIES
            brushStudioModal.restoreState(
                spec = studioSpec,
                editingPresetId = state.getString(STATE_STUDIO_EDITING_ID),
                tab = studioTab,
                customPresets = customPresets,
            )
        }
    }

    override fun onMultiWindowModeChanged(
        isInMultiWindowMode: Boolean,
        newConfig: android.content.res.Configuration,
    ) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        if (::canvasView.isInitialized) {
            canvasView.cancelActiveGesture()
        }
        if (::overlay.isInitialized) {
            overlay.reclampHudWidgets()
        }
        repositionLeftRailRestoreTab()
        refreshToolbar()
    }

    private fun hasOpenDismissableOverlay(): Boolean {
        if (::hudCustomizeModal.isInitialized && hudCustomizeModal.isOpen) return true
        if (::brushStudioModal.isInitialized && brushStudioModal.isOpen) return true
        if (::quickToolsPopover.isInitialized && quickToolsPopover.isOpen) return true
        if (::leftBrushPalette.isInitialized && leftBrushPalette.drawerOpen) return true
        return listOfNotNull(
            if (::shapesPanel.isInitialized) shellOf[shapesPanel] else null,
            if (::blendPanel.isInitialized) shellOf[blendPanel] else null,
            if (::imagePanel.isInitialized) shellOf[imagePanel] else null,
            if (::layersPanel.isInitialized) shellOf[layersPanel] else null,
            if (::pinsPanel.isInitialized) shellOf[pinsPanel] else null,
            if (::brushPanel.isInitialized) shellOf[brushPanel] else null,
        ).any { it.isShowing }
    }

    /** Dismisses the topmost open overlay cleanly via its safe-cancel path. */
    internal fun dismissTopOverlayIfOpen(): Boolean {
        if (::hudCustomizeModal.isInitialized && hudCustomizeModal.isOpen) {
            hudCustomizeModal.cancelAndClose()
            return true
        }
        if (::brushStudioModal.isInitialized && brushStudioModal.isOpen) {
            brushStudioModal.cancelAndClose()
            return true
        }
        if (::quickToolsPopover.isInitialized && quickToolsPopover.isOpen) {
            quickToolsPopover.close()
            return true
        }
        if (::leftBrushPalette.isInitialized && leftBrushPalette.drawerOpen) {
            leftBrushPalette.setDrawerOpen(false)
            return true
        }
        val orderedPanels = listOfNotNull(
            if (::shapesPanel.isInitialized) shellOf[shapesPanel] else null,
            if (::blendPanel.isInitialized) shellOf[blendPanel] else null,
            if (::imagePanel.isInitialized) shellOf[imagePanel] else null,
            if (::layersPanel.isInitialized) shellOf[layersPanel] else null,
            if (::pinsPanel.isInitialized) shellOf[pinsPanel] else null,
            if (::brushPanel.isInitialized) shellOf[brushPanel] else null,
        )
        val openShell = orderedPanels.firstOrNull { it.isShowing } ?: return false
        openShell.onCloseRequested?.invoke() ?: openShell.dismissImmediately()
        return true
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_ESCAPE && hasOpenDismissableOverlay()) {
            if (event.action == KeyEvent.ACTION_UP) {
                dismissTopOverlayIfOpen()
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(autosaveRunnable)
        mainHandler.removeCallbacks(pendingSnapshotRunnable)
        CrashGuard.uninstall(crashHandler)
        super.onDestroy()
    }

    // ----- misc -----

    private fun refreshToolbar() {
        updateStripStates()
        if (::layersPanel.isInitialized && shellOf[layersPanel]?.isShowing == true) layersPanel.refresh()
        if (::pinsPanel.isInitialized && shellOf[pinsPanel]?.isShowing == true) pinsPanel.refresh()
        if (::imagePanel.isInitialized && shellOf[imagePanel]?.isShowing == true) imagePanel.refresh()
    }

    private fun toast(msg: String?) {
        Toast.makeText(this, msg ?: "", Toast.LENGTH_SHORT).show()
    }

    private companion object {
        private const val SNAPSHOT_DEBOUNCE_MS = 500L
        private const val TAG = "ZoomArt"
        private const val STATE_TOOL = "state_tool"
        private const val STATE_ACTIVE_PRESET_ID = "state_active_preset_id"
        private const val STATE_ACTIVE_BRUSH_DISPLAY_NAME = "state_active_brush_display_name"
        private const val STATE_BRUSH_SPEC_JSON = "state_brush_spec_json"
        private const val STATE_ERASE_ON_BRUSH = "state_erase_on_brush"
        private const val STATE_ERASER_RADIUS = "state_eraser_radius"
        private const val STATE_COLORLESS_BLENDER = "state_colorless_blender"
        private const val STATE_ERASER_MODE = "state_eraser_mode"
        private const val STATE_LEFT_RAIL_HIDDEN = "state_left_rail_hidden"
        private const val STATE_OPEN_PANEL = "state_open_panel"
        private const val STATE_PALETTES_HIDDEN = "state_palettes_hidden"
        private const val STATE_DRAWER_OPEN = "state_drawer_open"
        private const val STATE_DRAWER_CATEGORY = "state_drawer_category"
        private const val STATE_PUCK_MODE = "state_puck_mode"
        private const val STATE_PUCK_TX = "state_puck_tx"
        private const val STATE_PUCK_TY = "state_puck_ty"
        private const val STATE_STUDIO_OPEN = "state_studio_open"
        private const val STATE_STUDIO_TAB = "state_studio_tab"
        private const val STATE_STUDIO_EDITING_ID = "state_studio_editing_id"
        private const val STATE_STUDIO_SPEC_JSON = "state_studio_spec_json"
        private const val STATE_CANVAS_ROTATION = "state_canvas_rotation"
        private const val STATE_QUICK_TOOLS_OPEN = "state_quick_tools_open"
        private const val STATE_CUSTOMIZE_OPEN = "state_customize_open"
        private const val STATE_CUSTOMIZE_SURFACE = "state_customize_surface"
    }
}
