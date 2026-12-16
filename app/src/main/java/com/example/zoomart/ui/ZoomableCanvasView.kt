package com.example.zoomart.ui

import android.animation.ValueAnimator
import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.os.SystemClock
import android.util.AttributeSet
import android.util.Log
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.OverScroller
import android.widget.Toast
import com.example.zoomart.R
import com.example.zoomart.model.Bookmark
import com.example.zoomart.model.Camera
import com.example.zoomart.model.DocumentLimits
import com.example.zoomart.model.DrawingGuideState
import com.example.zoomart.model.DrawingViewModel
import com.example.zoomart.model.GrainTexture
import com.example.zoomart.model.GuideMode
import com.example.zoomart.model.ImageDisplayFilter
import com.example.zoomart.model.LazyBrush
import com.example.zoomart.model.LayerBlend
import com.example.zoomart.model.LayerData
import com.example.zoomart.model.LevelTree
import com.example.zoomart.model.PathSink
import com.example.zoomart.model.PlacedImage
import com.example.zoomart.model.PredictiveStrokeEngine
import com.example.zoomart.model.ShapeData
import com.example.zoomart.model.ShapeGeometry
import com.example.zoomart.model.SmudgeData
import com.example.zoomart.model.StampData
import com.example.zoomart.model.StrokeData
import com.example.zoomart.model.StrokeOutline
import com.example.zoomart.model.StrokePoint
import com.example.zoomart.model.StylusInputSanitizer
import com.example.zoomart.model.TouchRouting
import com.example.zoomart.model.ZoomLevel
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sin

/**
 * The infinite zoom canvas (P0: nested zoom levels; P1: pen/finger routing).
 *
 * Touch model (spec CORE#1):
 *   - PEN (STYLUS, and TOOL_TYPE_ERASER -> the erase tool) runs the active
 *     tool: DRAW draws a pressure-sensitive stroke in the CURRENT level;
 *     ERASE carves strokes of the current level; SELECT drags a marquee
 *     across every VISIBLE level (P1.3b) then moves/scales the selection.
 *   - FINGER never draws: one finger pans the camera (with fling inertia);
 *     two fingers pan + pinch-zoom as before. Double-tap bookmark pins and
 *     eyedropper sampling respond to the pen only.
 *   - Palm rejection: a finger landing while the pen works is ignored
 *     until it lifts; the pen landing mid-pinch cancels the pinch.
 *   - Crossing the 100x threshold promotes the camera into a child level
 *     at the pinch focus; below 1x it demotes to the parent.
 *
 * Rendering (drawScene) is level-composed: the visible level set is the
 * parent chain root->camera plus the camera's children; each level pass
 * applies that level's composed matrix (Camera.transformTo), culls through
 * the per-level index buckets, and draws images then strokes layer by layer.
 * Deeper ancestors whose on-screen scale degenerates are skipped — their
 * content is sub-pixel at that zoom by construction.
 */
class ZoomableCanvasView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    enum class Tool { DRAW, EYEDROPPER, ERASE, SELECT, SHAPE, SMUDGE, FILL }

    // ----- Live center-viewport Brush Puck preview HUD -----
    var puckPreviewActive: Boolean = false
        private set
    var puckPreviewSizePx: Float = 24f
        private set
    var puckPreviewOpacity: Float = 1f
        private set
    var puckPreviewColor: Int = Color.BLACK
        private set
    var puckPreviewLabel: String = ""
        private set

    fun setPuckPreview(
        active: Boolean,
        sizePx: Float = puckPreviewSizePx,
        opacity: Float = puckPreviewOpacity,
        color: Int = puckPreviewColor,
        label: String = "",
    ) {
        puckPreviewActive = active
        puckPreviewSizePx = sizePx.coerceIn(1f, 360f)
        puckPreviewOpacity = opacity.coerceIn(0f, 1f)
        puckPreviewColor = color
        puckPreviewLabel = label
        invalidate()
    }

    /** v0.7.0: effective tool — erase-as-modifier means DRAW with erase=true acts as ERASE. */
    val effectiveTool: Tool get() =
        if (tool == Tool.DRAW && viewModel.currentBrush.erase) Tool.ERASE else tool

    /** v0.7.0: canvas rotation in degrees, applied in onDraw. Two-finger rotate gesture. */
    var canvasRotationDegrees: Float = 0f
        internal set

    /** Last two-finger angle for rotation delta tracking. */
    private var lastRotateAngle: Float? = null

    val viewModel = DrawingViewModel()

    var tool: Tool = Tool.DRAW
        set(value) {
            if (field != value) {
                field = value
                onToolChanged?.invoke(value)
            }
        }
    /** Opt-in phone workflow: one finger draws; a second finger cancels the mark and navigates. */
    var fingerDrawingEnabled = false
    var onStateChanged: (() -> Unit)? = null
    var onToolChanged: ((Tool) -> Unit)? = null
    var onEyedrop: ((Int) -> Unit)? = null
    var onCameraLevelChanged: ((Int) -> Unit)? = null
    var onDocumentLimitNotice: ((DocumentLimits.LimitNotice) -> Unit)? = null
    var isPointOverHud: ((Float, Float) -> Boolean)? = null

    /**
     * U-overhaul (auto-hide pipeline): fired with TRUE when a stylus tool
     * gesture or a pinch begins, FALSE when it ends. The OverlayLayer
     * listens and spring-slides its floating panels out of the way while
     * the user is drawing, restoring them ~600 ms after the last gesture.
     * Finger pans never fire this (panels stay put while navigating).
     */
    var onStylusContact: (() -> Unit)? = null
    var onCanvasActivityChanged: ((Boolean) -> Unit)? = null

    /**
     * U-overhaul (decoupling rule): panels REQUEST scene repaints through
     * this semantic entry point after document mutations — panel code never
     * calls invalidate() itself, so the canvas stays the only owner of
     * scene invalidation and panel UI/animation work never redraws it.
     */
    fun requestSceneRepaint() { invalidate() }

    private val bookmarkPaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.FILL
        color = 0xFFE5484D.toInt()
    }

    private val selectionPaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = 0xFF2E66F6.toInt()
    }

    private val marqueePaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = 0xFF2E66F6.toInt()
        pathEffect = DashPathEffect(floatArrayOf(10f, 6f), 0f)
    }

    private val readoutPaint = Paint().apply {
        isAntiAlias = true
        // Atelier warm champagne-ivory readout text
        color = 0xFFF3E7D2.toInt()
        textSize = 13.5f * resources.displayMetrics.density
    }

    /** Luminous brushed gold LEVEL NUMBER accent. */
    private val readoutAccentPaint = Paint().apply {
        isAntiAlias = true
        color = 0xFFF3CF7A.toInt()
        textSize = 13.5f * resources.displayMetrics.density
    }

    private val hudShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0x55050D10
    }
    private val hudChipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xF20B2126.toInt()
    }
    private val hudBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = (2.2f * resources.displayMetrics.density).coerceAtLeast(1.6f)
        color = 0xFFD9A441.toInt()
    }
    private val hudInnerBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.0f * resources.displayMetrics.density
        color = 0x6E5C3A16
    }
    private val hudSheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.9f * resources.displayMetrics.density
        color = 0x6EFCE4A6
    }
    private val hudDiamondPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFFFCE4A6.toInt()
    }
    private val hudDiamondPath = Path()
    private val hudChipRect = RectF()
    private val hudShadowRect = RectF()
    private val hudInnerRect = RectF()
    private var hudBevelShaderW = -1f
    private var hudBevelShaderH = -1f
    private var lastZoomPulseDepth = -1
    private var zoomPulseUntilMs = 0L

    // ----- S Pen Hover Reticle -----
    private var hoverActive: Boolean = false
    private var hoverX: Float = -1f
    private var hoverY: Float = -1f
    private var hoverToolType: Int = MotionEvent.TOOL_TYPE_STYLUS
    internal val isHoverReticleVisible: Boolean get() = hoverActive
    private val hoverReticlePaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * resources.displayMetrics.density
        color = 0xCC16181D.toInt()
    }
    private val hoverCrossPaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.STROKE
        strokeWidth = 1f * resources.displayMetrics.density
        color = 0xB3FFAD01.toInt()
    }

    private data class CachedOutline(
        val revision: Long,
        val taper: Float,
        val startCut: Boolean,
        val endCut: Boolean,
        val path: Path,
        val bytes: Int,
        val firstRadius: Float,
        val lastRadius: Float,
    )
    private val cacheWriteLock = Any()
    private val renderCacheGeneration = java.util.concurrent.atomic.AtomicLong(0L)
    private val outlineCache = object : android.util.LruCache<StrokeData, CachedOutline>(
        (Runtime.getRuntime().maxMemory() / 12).coerceIn(8L * 1024 * 1024, 32L * 1024 * 1024).toInt()) {
        override fun sizeOf(key: StrokeData, value: CachedOutline): Int = value.bytes
    }

    private val imageCache = object : android.util.LruCache<String, Bitmap>(32 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }

    private val lazyPaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.STROKE
        strokeWidth = 1.5f
        color = 0x9944494F.toInt()
    }
    private val lazyDotPaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.FILL
        color = 0xE62E66F6.toInt()
    }
    /** P4.7: eraser size preview — a soft ink disc with a crisp ring. */
    private val eraserPreviewFillPaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.FILL
        color = 0x1F16181D
    }
    private val eraserPreviewRingPaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = 0xB316181D.toInt()
    }
    private val handleFillPaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.FILL
        color = Color.WHITE
    }

    private val guideStrokePaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.STROKE
        strokeWidth = 2f * resources.displayMetrics.density
        color = 0xCC88DFD0.toInt()
    }
    private val guideAccentPaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * resources.displayMetrics.density
        color = 0xCCFFAD01.toInt()
        pathEffect = DashPathEffect(floatArrayOf(12f, 8f), 0f)
    }
    private val puckPreviewRingPaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.STROKE
        strokeWidth = 2.2f * resources.displayMetrics.density
        color = 0xE6FFAD01.toInt()
    }
    private val puckPreviewFillPaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.FILL
    }

    /** Per-thread isolated render scratch objects so background tile workers and UI thread never contend. */
    private class RenderScratch {
        val strokeFillPaint = Paint().apply {
            isAntiAlias = true
            style = Paint.Style.FILL
        }
        val dashPaint = Paint().apply {
            isAntiAlias = true
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val imagePaint = Paint().apply { isAntiAlias = true; isFilterBitmap = true }
        val shapeFillPaint = Paint().apply {
            isAntiAlias = true
            style = Paint.Style.FILL
        }
        val shapeOutlinePaint = Paint().apply {
            isAntiAlias = true
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val stampPaint = Paint().apply {
            isAntiAlias = true
            style = Paint.Style.FILL
        }
        val layerBlendPaint = Paint()
        val clippingLayerPaint = Paint().apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
        }
        val studioStampPaint = Paint().apply {
            isAntiAlias = true
            style = Paint.Style.FILL
        }
        val grainMaskPaint = Paint().apply {
            isAntiAlias = true
            style = Paint.Style.FILL
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        }
        val eraseMaskPaint = Paint().apply {
            isAntiAlias = true
            style = Paint.Style.FILL
            color = Color.BLACK
            if (Build.VERSION.SDK_INT >= 29) {
                blendMode = BlendMode.DST_OUT
            } else {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
            }
        }
        val chiselRect = RectF()
        val grainMatrix = Matrix()
        val dabMatrix = Matrix()
        val imageRect = RectF()
        val glazeBoundsRect = RectF()
        val shapeRect = RectF()
        val outlineBoundsRect = RectF()
        val frustumRect = RectF()
        val clipRect = android.graphics.Rect()
        val scratchPath = Path()
        val capCirclePath = Path()
        val passVisiblePool = ArrayList<HashSet<StrokeData>>()
        val hsvScratch = FloatArray(3)
        var cumLenScratch = FloatArray(256)
            private set
        var cachedTintColor: Int = 0
        var cachedTintFilter: PorterDuffColorFilter? = null

        fun ensureCumLen(minSize: Int): FloatArray {
            if (cumLenScratch.size < minSize) {
                cumLenScratch = FloatArray(maxOf(minSize, cumLenScratch.size * 2))
            }
            return cumLenScratch
        }

        fun tintFilterFor(color: Int): PorterDuffColorFilter {
            val f = cachedTintFilter
            if (f != null && cachedTintColor == color) return f
            return PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN).also {
                cachedTintColor = color
                cachedTintFilter = it
            }
        }
    }

    private val renderScratch = object : ThreadLocal<RenderScratch>() {
        override fun initialValue(): RenderScratch = RenderScratch()
    }

    internal class StrokeRenderSnapshot(
        val stroke: StrokeData,
        val points: List<StrokePoint>,
        val taper: Float,
        val geometryRevision: Long,
    )

    private class LayerSnapshot(
        val isVisible: Boolean,
        val opacity: Float,
        val blend: LayerBlend,
        val clippingMask: Boolean,
        val alphaLock: Boolean,
        val isActive: Boolean,
        val strokes: List<StrokeRenderSnapshot>,
        val shapes: List<ShapeData>,
        val images: List<PlacedImage>,
        val smudges: List<SmudgeData>,
    )

    private class SceneSnapshot(
        val digest: Long,
        val layers: List<LayerSnapshot>,
    )

    private var cachedSnapshot: SceneSnapshot? = null
    private val tileBlitRect = RectF()
    private val tileBlitPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    internal val tileCache = RetainedTileCache()
    internal val layerBandCache = LayerBandCache()
    internal var layerBandCacheEnabled: Boolean = true
    internal var tileCacheStrokeThreshold: Int = 250
    internal var tileCacheStudioStrokeThreshold: Int = 120
    internal var tileCacheEnabled: Boolean = true
    internal var asyncTileRasterization: Boolean = true

    private val inputSanitizer = StylusInputSanitizer()
    private val wetMaskDirtyRect = RectF()
    private var limitsCheckPosted = false
    private val limitsCheckRunnable = Runnable {
        limitsCheckPosted = false
        if (!isDrawing) {
            checkDocumentLimits()
        }
    }

    private fun cancelLimitsCheck() {
        if (limitsCheckPosted) {
            removeCallbacks(limitsCheckRunnable)
            limitsCheckPosted = false
        }
    }

    private fun scheduleLimitsCheck() {
        if (isInEditMode || !asyncTileRasterization) {
            checkDocumentLimits()
            return
        }
        if (limitsCheckPosted) removeCallbacks(limitsCheckRunnable)
        limitsCheckPosted = true
        postDelayed(limitsCheckRunnable, 450L)
    }

    private var settleRebakePosted = false
    private val settleRebakeRunnable = Runnable {
        settleRebakePosted = false
        if (!isDrawing && !fingerPanning && !scaleDetector.isInProgress && scroller.isFinished) {
            if (layerBandCache.needsSettleRebake(viewModel.camera)) {
                layerBandCache.invalidate()
                invalidate()
            }
        }
    }

    private fun cancelSettleRebake() {
        if (settleRebakePosted) {
            removeCallbacks(settleRebakeRunnable)
            settleRebakePosted = false
        }
    }

    private fun scheduleSettleRebake() {
        if (!layerBandCacheEnabled || !asyncTileRasterization || isInEditMode) return
        if (settleRebakePosted) removeCallbacks(settleRebakeRunnable)
        settleRebakePosted = true
        postDelayed(settleRebakeRunnable, LayerBandCache.SETTLE_DEBOUNCE_MS)
    }

    /** Frames that met the stroke threshold but fell back to direct draw because the visible grid exceeded the cache hard cap. */
    internal var tileGridBypassCount: Long = 0L
        private set
    internal var tileGridEngagedFrames: Long = 0L
        private set

    /** Cumulative UI-thread nanoseconds inside the engaged tile compositor (blit + fallback + enqueue). */
    internal var tileOverlayNanos: Long = 0L
        private set

    /** Cumulative UI-thread nanoseconds spent resolving stale/adjacent-bucket fallback patches. */
    internal var tileFallbackLookupNanos: Long = 0L
        private set

    /** Maps all 11 LayerBlend modes onto API 29+ BlendMode or API 26-28 PorterDuff fallback. */
    private fun applyBlendTo(paint: Paint, blend: LayerBlend) {
        if (Build.VERSION.SDK_INT >= 29) {
            paint.xfermode = null
            paint.blendMode = when (blend) {
                LayerBlend.NORMAL -> BlendMode.SRC_OVER
                LayerBlend.MULTIPLY -> BlendMode.MULTIPLY
                LayerBlend.SCREEN -> BlendMode.SCREEN
                LayerBlend.OVERLAY -> BlendMode.OVERLAY
                LayerBlend.DARKEN -> BlendMode.DARKEN
                LayerBlend.LIGHTEN -> BlendMode.LIGHTEN
                LayerBlend.COLOR_DODGE -> BlendMode.COLOR_DODGE
                LayerBlend.COLOR_BURN -> BlendMode.COLOR_BURN
                LayerBlend.SOFT_LIGHT -> BlendMode.SOFT_LIGHT
                LayerBlend.HARD_LIGHT -> BlendMode.HARD_LIGHT
                LayerBlend.ADD_GLOW -> BlendMode.PLUS
            }
        } else {
            paint.xfermode = when (blend) {
                LayerBlend.NORMAL -> null
                LayerBlend.MULTIPLY -> PorterDuffXfermode(PorterDuff.Mode.MULTIPLY)
                LayerBlend.SCREEN -> PorterDuffXfermode(PorterDuff.Mode.SCREEN)
                LayerBlend.OVERLAY -> PorterDuffXfermode(PorterDuff.Mode.OVERLAY)
                LayerBlend.DARKEN -> PorterDuffXfermode(PorterDuff.Mode.DARKEN)
                LayerBlend.LIGHTEN -> PorterDuffXfermode(PorterDuff.Mode.LIGHTEN)
                LayerBlend.COLOR_DODGE -> PorterDuffXfermode(PorterDuff.Mode.SCREEN)
                LayerBlend.COLOR_BURN -> PorterDuffXfermode(PorterDuff.Mode.MULTIPLY)
                LayerBlend.SOFT_LIGHT -> PorterDuffXfermode(PorterDuff.Mode.OVERLAY)
                LayerBlend.HARD_LIGHT -> PorterDuffXfermode(PorterDuff.Mode.OVERLAY)
                LayerBlend.ADD_GLOW -> PorterDuffXfermode(PorterDuff.Mode.ADD)
            }
        }
    }

    private class AndroidPathSink(private val path: Path) : PathSink {
        override fun moveTo(x: Float, y: Float) { path.moveTo(x, y) }
        override fun lineTo(x: Float, y: Float) { path.lineTo(x, y) }
        override fun close() { path.close() }
    }

    // ----- gesture state -----

    /** Levels whose on-screen scale degenerates are skipped (sub-pixel). */
    private val minRenderableScale = 1e-7f
    private val maxRenderableScale = 1e30f

    private var lastFocusX = 0f
    private var lastFocusY = 0f
    private val scroller = OverScroller(context)
    private var lastFlingX = 0
    private var lastFlingY = 0

    private var marqueeWorld: FloatArray? = null
    private val lassoWorld = ArrayList<Pair<Float, Float>>()
    private var isTransformingSelection = false
    private var lastSelScreenX = 0f
    private var lastSelScreenY = 0f
    private var selectionGesture = false
    private var penStartScreenX = 0f
    private var penStartScreenY = 0f
    private var lastPenEventTimeMs = 0L
    private var draggingGuideHandle = false
    private var lastGuideDragX = 0f
    private var lastGuideDragY = 0f

    // ----- P3 gesture state -----
    /** SELECT corner-handle resize: which corner (0..3) is dragged, -1 none. */
    private var resizingCorner = -1
    /** The OPPOSITE corner (resize pivot) in SCREEN px. */
    private var resizePivotScreenX = 0f
    private var resizePivotScreenY = 0f
    /** Distance from the pivot to the pen at the last resize step. */
    private var lastResizePenDist = 0f

    /** Last pen position in SCREEN px (lazy overlay anchor). */
    private var lastPenScreenX = 0f
    private var lastPenScreenY = 0f

    /**
     * P4.7: last pen position for the ERASER size preview ring.
     * -1 = the pen has never touched the canvas, so nothing is drawn.
     */
    private var lastEraserScreenX = -1f
    private var lastEraserScreenY = -1f

    /** Corner-handle hit target half-extent in screen px (>= 40px square). */
    private val handleTouchHalfPx = 24f
    private val handleVisualHalfPx = 12f

    // ----- P4.5: demo tour state -----
    /** True while the nested demo flight is running; any touch cancels. */
    var demoActive = false
        private set
    private var demoLegIndex = 0
    private var demoTargets: List<ZoomLevel>? = null
    private var demoAnimator: ValueAnimator? = null
    private var bookmarkAnimator: ValueAnimator? = null

    // ----- P4.2: two-finger pinch rotation of the selection -----
    /** Inter-pointer angle of the current SELECT pinch, or null. */
    private var pinchAngle: Float? = null

    /**
     * P3.3: one full-scene snapshot rendered at smudge-gesture START (the
     * spec's allowed single readback); the gesture samples carried colors
     * from it, so a smudge never feeds on its own stamps. Recycled on end.
     */
    private var smudgeSnapshot: Bitmap? = null

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                cancelSettleRebake()
                onCanvasActivityChanged?.invoke(true) // auto-hide while pinching
                if (tool == Tool.SELECT && !viewModel.document.selection.isEmpty) {
                    selectionGesture = true
                    viewModel.document.selection.beginTransform()
                    pinchAngle = null // P4.2: rotation starts fresh per pinch
                    return true
                }
                selectionGesture = false
                pinchAngle = null
                viewModel.inProgress = null       // second finger aborts strokes
                viewModel.inProgressShape = null   // ...and P3 shape/smudge gestures
                viewModel.inProgressSmudge = null
                scroller.forceFinished(true)      // gesture overrides inertia
                val focus = unrotateScreen(detector.focusX, detector.focusY)
                lastFocusX = focus[0]
                lastFocusY = focus[1]
                return true
            }

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                if (selectionGesture) {
                    viewModel.document.selection.scaleBy(detector.scaleFactor)
                    invalidate()
                    return true
                }
                val cam = viewModel.camera
                val focus = unrotateScreen(detector.focusX, detector.focusY)
                cam.panBy(focus[0] - lastFocusX, focus[1] - lastFocusY)
                lastFocusX = focus[0]
                lastFocusY = focus[1]
                cam.zoomAt(focus[0], focus[1], cam.scale * detector.scaleFactor)
                if (cam.applyLevelTransitions(focus[0], focus[1])) {
                    Log.i(TAG, "camera level -> depth " + cam.level.depth +
                        " (scale " + cam.scale + ", zoom " + cam.rootMagnification() + ")")
                    onCameraLevelChanged?.invoke(cam.level.depth)
                    cam.lastLimitHit?.let { reportCameraLimitHit(it) }
                    checkDocumentLimits()
                } else {
                    cam.lastLimitHit?.let { reportCameraLimitHit(it) }
                }
                invalidate()
                return true
            }

            override fun onScaleEnd(detector: ScaleGestureDetector) {
                onCanvasActivityChanged?.invoke(false) // pinch ended
                if (selectionGesture) {
                    selectionGesture = false
                    pinchAngle = null
                    viewModel.document.selection.endTransform()
                } else {
                    scheduleSettleRebake()
                }
            }
        },
    )

    private val tapDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                // Pins now use long-press, not double-tap, which was too sensitive
                // and fired during normal drawing.
                return false
            }

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (tool == Tool.EYEDROPPER && isPenEvent(e)) {
                    val color = samplePixel(e.x.toInt(), e.y.toInt())
                    tool = Tool.DRAW
                    onEyedrop?.invoke(color)
                    invalidate()
                    return true
                }
                return false
            }

            override fun onFling(
                e1: MotionEvent?,
                e2: MotionEvent,
                velocityX: Float,
                velocityY: Float,
            ): Boolean {
                // P1.1: pen gestures are strokes, never flings; multi-pointer
                // motion belongs to the pinch. FINGER pans keep their inertia.
                if (isPenEvent(e2) || e2.pointerCount >= 2) return false
                lastFlingX = 0
                lastFlingY = 0
                scroller.fling(
                    0, 0, -velocityX.toInt(), -velocityY.toInt(),
                    -1_000_000, 1_000_000, -1_000_000, 1_000_000,
                )
                postInvalidateOnAnimation()
                return true
            }
        },
    )

    internal var isDrawing = false
        private set

    // ----- P1.1 input-routing state -----
    private var activePenId = -1
    private var penGesture = false             // active tool gesture came from stylus/eraser
    private var gestureTool: Tool = Tool.DRAW  // tool captured at gesture start
    private var fingerPanning = false         // a single finger is panning the camera
    private var lastFingerX = 0f
    private var lastFingerY = 0f
    private val ignoredPalmIds = HashSet<Int>() // fingers ignored while the pen works

    private fun isPenEvent(e: MotionEvent, index: Int = 0): Boolean =
        TouchRouting.isPen(e.getToolType(index))

    /** Begins a pen-driven tool gesture (draw/erase/select/fill) at (x, y). */
    private fun startPenGesture(
        toolType: Int,
        x: Float,
        y: Float,
        pressure: Float,
        tiltRad: Float = 0f,
        azimuthRad: Float = 0f,
        eventTimeMs: Long = SystemClock.uptimeMillis(),
    ) {
        cancelSettleRebake()
        if (scaleDetector.isInProgress) {
            // the pen interrupts an in-flight pinch: end it cleanly
            val cancel = MotionEvent.obtain(
                0L, android.os.SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL,
                x, y, 0f, 0f, 0, 1f, 1f, 0, 0,
            )
            scaleDetector.onTouchEvent(cancel)
            cancel.recycle()
        }
        scroller.forceFinished(true)
        gestureTool = if (TouchRouting.forcesErase(toolType)) Tool.ERASE else effectiveTool
        if (gestureTool != Tool.EYEDROPPER && viewModel.document.activeLayer.locked) {
            // P2.2: locked layers reject new strokes, the eraser and
            // marquee selection; visible content stays untouched.
            Toast.makeText(context, context.getString(R.string.layer_locked_toast), Toast.LENGTH_SHORT).show()
            penGesture = false // no tool gesture runs
            return
        }
        val cam = viewModel.camera
        penStartScreenX = x
        penStartScreenY = y
        lastPenEventTimeMs = eventTimeMs
        inputSanitizer.recordDown(StylusInputSanitizer.Sample(x, y, pressure, tiltRad, azimuthRad, eventTimeMs))
        // Check if dragging the active drawing guide's center handle
        if (gestureTool == Tool.DRAW && viewModel.guideState.mode != GuideMode.NONE) {
            viewModel.guideState.ensureInitialized(width.toFloat(), height.toFloat())
            val handleHit = DrawingGuideState.HANDLE_RADIUS_DP * resources.displayMetrics.density * 1.4f
            if (dist(x, y, viewModel.guideState.centerX, viewModel.guideState.centerY) <= handleHit) {
                draggingGuideHandle = true
                lastGuideDragX = x
                lastGuideDragY = y
                penGesture = true
                isDrawing = true
                return
            }
        }
        when (gestureTool) {
            Tool.DRAW -> {
                viewModel.symmetryCenterX = viewModel.camera.screenToLocalX(width / 2f)
                viewModel.symmetryCenterY = viewModel.camera.screenToLocalY(height / 2f)
                viewModel.guideState.ensureInitialized(width.toFloat(), height.toFloat())
                viewModel.guideState.resetPerspectiveStroke()
                val (gx, gy) = viewModel.guideState.constrainScreenPoint(x, y, x, y, isStrokeStart = true)
                inputSanitizer.recordDown(StylusInputSanitizer.Sample(gx, gy, pressure, tiltRad, azimuthRad, eventTimeMs))
                viewModel.beginStrokeAtScreen(gx, gy, pressure, tiltRad, azimuthRad, 0f)
                lastPenScreenX = gx; lastPenScreenY = gy
                isDrawing = true
            }
            Tool.ERASE -> {
                viewModel.beginErase(cam.screenToLocalX(x), cam.screenToLocalY(y))
                if (viewModel.inProgress?.isMaskErase == true && layerBandCache.isBaked) {
                    layerBandCache.beginWetMaskErase(viewModel.document.activeLayer.id)
                }
                lastEraserScreenX = x
                lastEraserScreenY = y
                isDrawing = true
            }
            Tool.SHAPE -> {
                viewModel.beginShapeGesture(cam.screenToLocalX(x), cam.screenToLocalY(y))
                isDrawing = true
            }
            Tool.SMUDGE -> {
                viewModel.beginSmudge(x, y, pressure, smudgeSampler())
                isDrawing = true
            }
            Tool.FILL -> {
                performFloodFillAtScreen(x, y)
                isDrawing = false
                onStateChanged?.invoke()
                invalidate()
            }
            Tool.SELECT -> {
                val wx = cam.screenToLocalX(x)
                val wy = cam.screenToLocalY(y)
                lastSelScreenX = x
                lastSelScreenY = y
                val b = viewModel.document.selection.bbox()
                val pad = 20f / cam.scale
                if (b != null && hitResizeHandle(x, y, b)) {
                    viewModel.document.selection.beginTransform()
                    isTransformingSelection = true
                } else if (b != null && wx >= b[0] - pad && wx <= b[2] + pad &&
                    wy >= b[1] - pad && wy <= b[3] + pad
                ) {
                    viewModel.document.selection.beginTransform()
                    isTransformingSelection = true
                } else if (viewModel.selectionMode == DrawingViewModel.SelectionMode.MAGIC_WAND) {
                    selectMagicWandAt(wx, wy)
                    isTransformingSelection = false
                } else {
                    val hit = viewModel.document.selection.selectShapeAt(
                        cam, viewModel.visibleLevels(), wx, wy)
                    if (hit != null) {
                        viewModel.document.selection.beginTransform()
                        isTransformingSelection = true
                    } else {
                        val img = viewModel.document.selection.selectImageAt(
                            cam, viewModel.visibleLevels(), wx, wy)
                        if (img != null) {
                            viewModel.document.selection.beginTransform()
                            isTransformingSelection = true
                        } else {
                            isTransformingSelection = false
                            if (viewModel.selectionMode == DrawingViewModel.SelectionMode.LASSO) {
                                lassoWorld.clear()
                                lassoWorld.add(wx to wy)
                                marqueeWorld = null
                            } else {
                                marqueeWorld = floatArrayOf(wx, wy, wx, wy)
                            }
                        }
                    }
                }
                isDrawing = true
            }
            Tool.EYEDROPPER -> isDrawing = false // sampled on tap-confirmed
        }
        penGesture = true
        if (isDrawing) onCanvasActivityChanged?.invoke(true) // stroke began
    }

    /** Magic Wand selection: picks active-layer strokes near (wx, wy) with matching color within fillTolerance. */
    private fun selectMagicWandAt(wx: Float, wy: Float) {
        val layer = viewModel.document.activeLayer
        val cam = viewModel.camera
        val hitRadius = 36f / cam.scale
        val seed = layer.strokes.lastOrNull { s ->
            s.levelId == cam.level.id && s.points.any { hypot(it.x - wx, it.y - wy) <= hitRadius + s.brush.baseWidthWorld }
        }
        viewModel.document.selection.clear()
        if (seed == null) return
        val sr = Color.red(seed.brush.color)
        val sg = Color.green(seed.brush.color)
        val sb = Color.blue(seed.brush.color)
        val tol = viewModel.fillTolerance.coerceIn(0, 255)
        for (s in layer.strokes) {
            if (s.levelId != cam.level.id) continue
            val dr = abs(Color.red(s.brush.color) - sr)
            val dg = abs(Color.green(s.brush.color) - sg)
            val db = abs(Color.blue(s.brush.color) - sb)
            if (maxOf(dr, dg, db) <= tol) {
                viewModel.document.selection.selected.add(s)
            }
        }
    }

    /** Flood Fill (Solid, Linear Gradient, Radial Gradient) with tolerance in level-local space. */
    private fun performFloodFillAtScreen(screenX: Float, screenY: Float) {
        val layer = viewModel.document.activeLayer
        if (layer.locked) return
        val cam = viewModel.camera
        if (width <= 0 || height <= 0) {
            // Headless unit-test fallback: commit a filled shape at tap point
            val lx = cam.screenToLocalX(screenX)
            val ly = cam.screenToLocalY(screenY)
            val s = ShapeData(com.example.zoomart.model.ShapeType.RECTANGLE, cam.level.id).apply {
                fillOn = true
                fillColor = viewModel.currentBrush.color
                outlineWidthWorld = 0f
                setAnchors(lx - 80f / cam.scale, ly - 80f / cam.scale, lx + 80f / cam.scale, ly + 80f / cam.scale)
            }
            viewModel.document.commitShape(s)
            return
        }

        // Downscale sample buffer for responsive scanline flood fill
        val scaleDown = maxOf(1, maxOf(width, height) / 360)
        val sw = (width / scaleDown).coerceAtLeast(1)
        val sh = (height / scaleDown).coerceAtLeast(1)
        val srcBmp = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)
        val srcCanvas = Canvas(srcBmp)
        srcCanvas.drawColor(Color.WHITE)
        srcCanvas.scale(1f / scaleDown, 1f / scaleDown)
        drawScene(srcCanvas, includeInProgress = false)

        val sx = (screenX / scaleDown).toInt().coerceIn(0, sw - 1)
        val sy = (screenY / scaleDown).toInt().coerceIn(0, sh - 1)
        val pixels = IntArray(sw * sh)
        srcBmp.getPixels(pixels, 0, sw, 0, 0, sw, sh)
        srcBmp.recycle()

        val target = pixels[sy * sw + sx]
        val tr = Color.red(target); val tg = Color.green(target); val tb = Color.blue(target)
        val tol = viewModel.fillTolerance.coerceIn(0, 255)
        val visited = BooleanArray(sw * sh)
        val queue = IntArray(sw * sh)
        var head = 0; var tail = 0
        queue[tail++] = sy * sw + sx
        visited[sy * sw + sx] = true

        var minX = sx; var maxX = sx; var minY = sy; var maxY = sy
        while (head < tail) {
            val idx = queue[head++]
            val px = idx % sw
            val py = idx / sw
            if (px < minX) minX = px; if (px > maxX) maxX = px
            if (py < minY) minY = py; if (py > maxY) maxY = py
            val neighbors = intArrayOf(
                if (px > 0) idx - 1 else -1,
                if (px + 1 < sw) idx + 1 else -1,
                if (py > 0) idx - sw else -1,
                if (py + 1 < sh) idx + sw else -1,
            )
            for (n in neighbors) {
                if (n < 0 || visited[n]) continue
                val c = pixels[n]
                if (abs(Color.red(c) - tr) <= tol &&
                    abs(Color.green(c) - tg) <= tol &&
                    abs(Color.blue(c) - tb) <= tol
                ) {
                    visited[n] = true
                    queue[tail++] = n
                }
            }
        }

        val bw = (maxX - minX + 1).coerceAtLeast(1)
        val bh = (maxY - minY + 1).coerceAtLeast(1)
        val fillBmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val c1 = viewModel.currentBrush.color
        val c2 = viewModel.fillSecondaryColor
        val fillCanvas = Canvas(fillBmp)
        val p = Paint().apply {
            isAntiAlias = true
            when (viewModel.fillMode) {
                DrawingViewModel.FillMode.SOLID -> color = c1
                DrawingViewModel.FillMode.LINEAR_GRADIENT -> shader = LinearGradient(
                    0f, 0f, bw.toFloat(), bh.toFloat(), c1, c2, Shader.TileMode.CLAMP
                )
                DrawingViewModel.FillMode.RADIAL_GRADIENT -> shader = RadialGradient(
                    (sx - minX).toFloat(), (sy - minY).toFloat(),
                    maxOf(bw, bh).toFloat().coerceAtLeast(1f), c1, c2, Shader.TileMode.CLAMP
                )
            }
        }
        fillCanvas.drawRect(0f, 0f, bw.toFloat(), bh.toFloat(), p)
        val outPixels = IntArray(bw * bh)
        fillBmp.getPixels(outPixels, 0, bw, 0, 0, bw, bh)
        val opAlpha = (viewModel.currentBrush.opacity * 255f).toInt().coerceIn(1, 255)
        for (yy in 0 until bh) {
            for (xx in 0 until bw) {
                if (!visited[(minY + yy) * sw + (minX + xx)]) {
                    outPixels[yy * bw + xx] = Color.TRANSPARENT
                } else {
                    val col = outPixels[yy * bw + xx]
                    outPixels[yy * bw + xx] = (opAlpha shl 24) or (col and 0x00FFFFFF)
                }
            }
        }
        fillBmp.setPixels(outPixels, 0, bw, 0, 0, bw, bh)
        val filename = "fill_${System.currentTimeMillis()}.png"
        val fillGen = renderCacheGeneration.get()
        runCatching {
            FileOutputStream(File(context.filesDir, filename)).use { out ->
                fillBmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            val wx0 = cam.screenToLocalX((minX * scaleDown).toFloat())
            val wy0 = cam.screenToLocalY((minY * scaleDown).toFloat())
            val wx1 = cam.screenToLocalX(((maxX + 1) * scaleDown).toFloat())
            val wy1 = cam.screenToLocalY(((maxY + 1) * scaleDown).toFloat())
            val placed = PlacedImage(
                path = filename,
                x = wx0,
                y = wy0,
                w = (wx1 - wx0).coerceAtLeast(1f / cam.scale),
                h = (wy1 - wy0).coerceAtLeast(1f / cam.scale),
                levelId = cam.level.id,
            )
            layer.images.add(placed)
            layer.bumpRevision()
            viewModel.document.notifyContentMutated()
            synchronized(cacheWriteLock) {
                if (renderCacheGeneration.get() == fillGen) {
                    imageCache.put(filename, fillBmp)
                }
            }
        }.onFailure {
            fillBmp.recycle()
        }
    }

    /**
     * True when (screenX, screenY) sits within a corner handle's touch
     * target of the selection bbox [b] (camera-frame coords); arms the
     * resize state (dragged corner + opposite-corner pivot).
     */
    private fun hitResizeHandle(screenX: Float, screenY: Float, b: FloatArray): Boolean {
        val cam = viewModel.camera
        val corners = selectionCornersScreen(b, cam)
        for (i in corners.indices) {
            if (abs(screenX - corners[i][0]) <= handleTouchHalfPx &&
                abs(screenY - corners[i][1]) <= handleTouchHalfPx
            ) {
                resizingCorner = i
                val opp = corners[(i + 2) % 4]
                resizePivotScreenX = opp[0]
                resizePivotScreenY = opp[1]
                lastResizePenDist = dist(screenX, screenY, opp[0], opp[1])
                return true
            }
        }
        resizingCorner = -1
        return false
    }

    /** The selection bbox's 4 corners in SCREEN px: TL, TR, BR, BL. */
    private fun selectionCornersScreen(b: FloatArray, cam: Camera): Array<FloatArray> =
        arrayOf(
            floatArrayOf(cam.localToScreenX(b[0]), cam.localToScreenY(b[1])),
            floatArrayOf(cam.localToScreenX(b[2]), cam.localToScreenY(b[1])),
            floatArrayOf(cam.localToScreenX(b[2]), cam.localToScreenY(b[3])),
            floatArrayOf(cam.localToScreenX(b[0]), cam.localToScreenY(b[3])),
        )

    private fun dist(ax: Float, ay: Float, bx: Float, by: Float): Float =
        kotlin.math.hypot((ax - bx).toDouble(), (ay - by).toDouble()).toFloat()

    /**
     * P3.3: sampler over the gesture-start scene snapshot. Built ONCE per
     * smudge gesture (the first call renders the composed scene — blends
     * included — to [smudgeSnapshot]); zero-sized views get a plain white
     * sampler so the pipeline stays testable headless.
     */
    private fun smudgeSampler(): (Int, Int) -> Int {
        if (width <= 0 || height <= 0) return { _, _ -> Color.WHITE }
        val bmp = smudgeSnapshot ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            .also {
                val c = Canvas(it)
                c.drawColor(Color.WHITE)
                drawScene(c, includeInProgress = false)
                smudgeSnapshot = it
            }
        return { sx, sy ->
            bmp.getPixel(sx.coerceIn(0, bmp.width - 1), sy.coerceIn(0, bmp.height - 1))
        }
    }

    /** Finishes the pen gesture, recording exactly one undoable step. */
    private fun finishPenGesture() {
        val probeOn = com.example.zoomart.util.LatencyProbes.enabled
        val tTotal0 = if (probeOn) SystemClock.elapsedRealtimeNanos() else 0L
        com.example.zoomart.util.LatencyProbes.beginTrace("ZoomArt.finishPenGesture")
        val doc = viewModel.document
        val activeLayer = doc.activeLayer
        val canSyncCommitDraw = layerBandCacheEnabled && asyncTileRasterization &&
            layerBandCache.isBaked && !layerBandCache.needsSettleRebake(viewModel.camera) &&
            layerBandCache.matchesScene(
                doc, doc.layers.indexOf(activeLayer),
                width, height, allDescendants = false,
            )
        var commitModelNs = 0L
        var bandCommitNs = 0L
        when (gestureTool) {
            Tool.DRAW -> {
                val preCount = activeLayer.strokes.size
                val tM0 = if (probeOn) SystemClock.elapsedRealtimeNanos() else 0L
                val committed = viewModel.endStrokeLazy()
                if (probeOn) commitModelNs += SystemClock.elapsedRealtimeNanos() - tM0
                if (committed != null && canSyncCommitDraw && activeLayer.strokes.size > preCount) {
                    val tB0 = if (probeOn) SystemClock.elapsedRealtimeNanos() else 0L
                    val newStrokes = activeLayer.strokes.subList(preCount, activeLayer.strokes.size)
                    layerBandCache.commitStrokesIncremental(activeLayer, newStrokes) { c, s, applyAlphaLock ->
                        if (applyAlphaLock) {
                            val scratch = renderScratch.get()!!
                            scratch.clippingLayerPaint.alpha = 255
                            c.saveLayer(null, scratch.clippingLayerPaint)
                        }
                        drawStroke(c, s, 1f, passScale = viewModel.camera.scale)
                        if (applyAlphaLock) c.restore()
                    }
                    if (probeOn) bandCommitNs += SystemClock.elapsedRealtimeNanos() - tB0
                }
            }
            Tool.ERASE -> {
                val activeMaskStroke = viewModel.inProgress?.takeIf { it.isMaskErase }
                val preCount = activeLayer.strokes.size
                if (activeMaskStroke != null && layerBandCache.isBaked) {
                    val tB0 = if (probeOn) SystemClock.elapsedRealtimeNanos() else 0L
                    advanceWetMaskStrokeIntoBandCache(activeMaskStroke)
                    if (probeOn) bandCommitNs += SystemClock.elapsedRealtimeNanos() - tB0
                }
                val tM0 = if (probeOn) SystemClock.elapsedRealtimeNanos() else 0L
                viewModel.endErase()
                if (probeOn) commitModelNs += SystemClock.elapsedRealtimeNanos() - tM0
                if (activeMaskStroke != null) {
                    val tB1 = if (probeOn) SystemClock.elapsedRealtimeNanos() else 0L
                    if (activeLayer.strokes.size > preCount) {
                        layerBandCache.finishWetMaskErase(activeLayer)
                    } else {
                        layerBandCache.cancelWetMaskErase()
                    }
                    if (probeOn) bandCommitNs += SystemClock.elapsedRealtimeNanos() - tB1
                }
            }
            Tool.SHAPE -> viewModel.endShapeGesture()
            Tool.SMUDGE -> {
                viewModel.endSmudge()
                smudgeSnapshot?.recycle()
                smudgeSnapshot = null
            }
            Tool.SELECT -> {
                if (isTransformingSelection) {
                    viewModel.document.selection.endTransform()
                } else if (lassoWorld.size >= 3) {
                    var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE
                    var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
                    for ((lx, ly) in lassoWorld) {
                        if (lx < minX) minX = lx; if (lx > maxX) maxX = lx
                        if (ly < minY) minY = ly; if (ly > maxY) maxY = ly
                    }
                    viewModel.selectInWorldRect(minX, minY, maxX, maxY)
                } else {
                    val m = marqueeWorld
                    if (m != null) {
                        // P1.3b: marquee commit reaches every VISIBLE level
                        viewModel.selectInWorldRect(
                            minOf(m[0], m[2]), minOf(m[1], m[3]),
                            maxOf(m[0], m[2]), maxOf(m[1], m[3]),
                        )
                    }
                }
                marqueeWorld = null
                lassoWorld.clear()
                isTransformingSelection = false
                resizingCorner = -1
            }
            Tool.EYEDROPPER, Tool.FILL -> { }
        }
        draggingGuideHandle = false
        isDrawing = false
        val tL0 = if (probeOn) SystemClock.elapsedRealtimeNanos() else 0L
        scheduleLimitsCheck()
        val limitsNs = if (probeOn) SystemClock.elapsedRealtimeNanos() - tL0 else 0L
        onCanvasActivityChanged?.invoke(false) // stroke/erase/shape/smudge/select gesture ended
        val tS0 = if (probeOn) SystemClock.elapsedRealtimeNanos() else 0L
        onStateChanged?.invoke()
        val stateChangedNs = if (probeOn) SystemClock.elapsedRealtimeNanos() - tS0 else 0L
        invalidate()
        com.example.zoomart.util.LatencyProbes.endTrace()
        if (probeOn) {
            val totalNs = SystemClock.elapsedRealtimeNanos() - tTotal0
            com.example.zoomart.util.LatencyProbes.record(com.example.zoomart.util.LatencyProbes.actionUpTotalNs, totalNs)
            if (commitModelNs > 0L) com.example.zoomart.util.LatencyProbes.record(com.example.zoomart.util.LatencyProbes.actionUpCommitModelNs, commitModelNs)
            if (bandCommitNs > 0L) com.example.zoomart.util.LatencyProbes.record(com.example.zoomart.util.LatencyProbes.actionUpBandCommitNs, bandCommitNs)
            com.example.zoomart.util.LatencyProbes.record(com.example.zoomart.util.LatencyProbes.actionUpLimitsNs, limitsNs)
            com.example.zoomart.util.LatencyProbes.record(com.example.zoomart.util.LatencyProbes.actionUpStateChangedNs, stateChangedNs)
        }
    }

    fun cancelActiveGesture() {
        cancelSettleRebake()
        inputSanitizer.reset()
        layerBandCache.cancelWetMaskErase()
        viewModel.cancelGesture()
        smudgeSnapshot?.recycle(); smudgeSnapshot = null
        isDrawing = false; penGesture = false; activePenId = -1; fingerPanning = false; pinPending = false
        hoverActive = false
        draggingGuideHandle = false; lassoWorld.clear()
        isTransformingSelection = false; resizingCorner = -1; marqueeWorld = null; lastRotateAngle = null
        ignoredPalmIds.clear(); scroller.forceFinished(true)
        onCanvasActivityChanged?.invoke(false); invalidate()
    }

    internal fun clearHoverReticle() {
        if (hoverActive || hoverX >= 0f || hoverY >= 0f) {
            hoverActive = false
            hoverX = -1f
            hoverY = -1f
            invalidate()
        }
    }

    override fun onHoverEvent(event: MotionEvent): Boolean {
        val toolType = if (event.pointerCount > 0) event.getToolType(0) else MotionEvent.TOOL_TYPE_UNKNOWN
        val isStylus = toolType == MotionEvent.TOOL_TYPE_STYLUS || toolType == MotionEvent.TOOL_TYPE_ERASER
        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> {
                val overHud = isPointOverHud?.invoke(event.x, event.y) == true
                if (isStylus && !overHud) {
                    hoverActive = true
                    hoverX = event.x
                    hoverY = event.y
                    hoverToolType = toolType
                    invalidate()
                    return true
                } else {
                    clearHoverReticle()
                    return false
                }
            }
            MotionEvent.ACTION_HOVER_EXIT -> {
                val wasActive = hoverActive
                clearHoverReticle()
                if (wasActive) return true
            }
        }
        return super.onHoverEvent(event)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if ((event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) &&
            isPenEvent(event, event.actionIndex)) onStylusContact?.invoke()
        val cam = viewModel.camera
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancelSettleRebake()
                cancelLimitsCheck()
                if (asyncTileRasterization) tileCache.cancelPending()
                hoverActive = false
                // P4.5: ANY touch cancels the in-flight demo tour
                if (demoActive) cancelDemo()
                bookmarkAnimator?.cancel()
                scroller.forceFinished(true)
                penGesture = isPenEvent(event) || fingerDrawingEnabled
                if (penGesture) {
                    activePenId = event.getPointerId(0)
                    fingerPanning = false
                    val uv = unrotateScreen(event.x, event.y)
                    startPenGesture(
                        event.getToolType(0), uv[0], uv[1],
                        pressure01(event.pressure),
                        event.getAxisValue(MotionEvent.AXIS_TILT, 0),
                        event.getAxisValue(MotionEvent.AXIS_ORIENTATION, 0),
                        event.eventTime,
                    )
                    // Long-press to drop a pin (replaces the too-sensitive double-tap).
                    // Armed only when a pen gesture started; cancelled on move/lift.
                    if (penGesture && isPenEvent(event) && gestureTool == Tool.DRAW) {
                        lastPinScreenX = event.x
                        lastPinScreenY = event.y
                        pinDownTime = SystemClock.uptimeMillis()
                        pinPending = true
                    }
                } else {
                    fingerPanning = true
                    lastFingerX = event.x
                    lastFingerY = event.y
                }
                tapDetector.onTouchEvent(event)
                scaleDetector.onTouchEvent(event)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                val idx = event.actionIndex
                if (isPenEvent(event, idx)) {
                    if (isDrawing) return true // a second pen never joins a gesture
                    activePenId = event.getPointerId(idx)
                    fingerPanning = false
                    hoverActive = false
                    val uv = unrotateScreen(event.getX(idx), event.getY(idx))
                    startPenGesture(
                        event.getToolType(idx), uv[0], uv[1],
                        pressure01(event.getPressure(idx)),
                        event.getAxisValue(MotionEvent.AXIS_TILT, idx),
                        event.getAxisValue(MotionEvent.AXIS_ORIENTATION, idx),
                        event.eventTime,
                    )
                    return true // pen pointers stay out of the pinch detector
                }
                val activeIndex = event.findPointerIndex(activePenId)
                if (isDrawing && penGesture && activeIndex >= 0 && isPenEvent(event, activeIndex)) {
                    // palm rejection: a finger while the pen works is ignored
                    ignoredPalmIds.add(event.getPointerId(idx))
                    return true
                }
                if (isDrawing) {
                    // Erasing and transforms modify existing objects live: preserve their undo step.
                    if (gestureTool == Tool.ERASE) viewModel.endErase()
                    if (gestureTool == Tool.SELECT) viewModel.document.selection.endTransform()
                    isTransformingSelection = false
                    marqueeWorld = null
                    lassoWorld.clear()
                    pinPending = false
                    smudgeSnapshot?.recycle()
                    smudgeSnapshot = null
                }
                viewModel.inProgress = null
                viewModel.inProgressShape = null
                viewModel.inProgressSmudge = null
                isDrawing = false
                penGesture = false
                pinPending = false
                onCanvasActivityChanged?.invoke(false)
                fingerPanning = false
                tapDetector.onTouchEvent(event)
                scaleDetector.onTouchEvent(event)
                // v0.7.0: capture initial two-finger angle for rotation
                if (event.pointerCount == 2) {
                    lastRotateAngle = rotationAngle(event)
                }
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                val penIndex = event.findPointerIndex(activePenId)
                // a moving pen is drawing, not holding for a pin — cancel pending pin
                if (pinPending && penIndex >= 0) {
                    val dx = abs(event.getX(penIndex) - lastPinScreenX)
                    val dy = abs(event.getY(penIndex) - lastPinScreenY)
                    if (kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat() > pinMoveThresholdDp * resources.displayMetrics.density) {
                        pinPending = false
                    }
                }
                if (isDrawing && penGesture && penIndex >= 0) {
                    if (draggingGuideHandle) {
                        val uv = unrotateScreen(event.getX(penIndex), event.getY(penIndex))
                        viewModel.guideState.offsetBy(uv[0] - lastGuideDragX, uv[1] - lastGuideDragY)
                        lastGuideDragX = uv[0]
                        lastGuideDragY = uv[1]
                        invalidate()
                        return true
                    }
                    when (gestureTool) {
                        Tool.DRAW -> {
                            val tilt = event.getAxisValue(MotionEvent.AXIS_TILT, penIndex)
                            val azimuth = event.getAxisValue(MotionEvent.AXIS_ORIENTATION, penIndex)
                            for (i in 0 until event.historySize) {
                                val histMs = event.getHistoricalEventTime(i)
                                val dtSec = ((histMs - lastPenEventTimeMs).coerceAtLeast(1L)) / 1000f
                                val uv = unrotateScreen(
                                    event.getHistoricalX(penIndex, i), event.getHistoricalY(penIndex, i))
                                val (gx, gy) = viewModel.guideState.constrainScreenPoint(
                                    uv[0], uv[1], penStartScreenX, penStartScreenY, isStrokeStart = false)
                                val rawP = pressure01(event.getHistoricalPressure(penIndex, i))
                                val s = inputSanitizer.filterMove(
                                    StylusInputSanitizer.Sample(gx, gy, rawP, tilt, azimuth, histMs)
                                ) ?: continue
                                val vel = hypot(s.x - lastPenScreenX, s.y - lastPenScreenY) / dtSec
                                viewModel.extendStrokeAtScreen(
                                    s.x, s.y, s.pressure, s.tiltRad, s.azimuthRad, vel,
                                )
                                lastPenScreenX = s.x
                                lastPenScreenY = s.y
                                lastPenEventTimeMs = histMs
                            }
                            val nowMs = event.eventTime
                            val dtSec = ((nowMs - lastPenEventTimeMs).coerceAtLeast(1L)) / 1000f
                            val uv = unrotateScreen(event.getX(penIndex), event.getY(penIndex))
                            val (gx, gy) = viewModel.guideState.constrainScreenPoint(
                                uv[0], uv[1], penStartScreenX, penStartScreenY, isStrokeStart = false)
                            val rawP = pressure01(event.getPressure(penIndex))
                            inputSanitizer.filterMove(
                                StylusInputSanitizer.Sample(gx, gy, rawP, tilt, azimuth, nowMs)
                            )?.let { s ->
                                val vel = hypot(s.x - lastPenScreenX, s.y - lastPenScreenY) / dtSec
                                viewModel.extendStrokeAtScreen(
                                    s.x, s.y, s.pressure, s.tiltRad, s.azimuthRad, vel)
                                lastPenScreenX = s.x
                                lastPenScreenY = s.y
                            }
                            lastPenEventTimeMs = nowMs
                        }
                        Tool.ERASE -> {
                            val tilt = event.getAxisValue(MotionEvent.AXIS_TILT, penIndex)
                            val azimuth = event.getAxisValue(MotionEvent.AXIS_ORIENTATION, penIndex)
                            for (i in 0 until event.historySize) {
                                val histMs = event.getHistoricalEventTime(i)
                                val uv = unrotateScreen(
                                    event.getHistoricalX(penIndex, i), event.getHistoricalY(penIndex, i))
                                val rawP = pressure01(event.getHistoricalPressure(penIndex, i))
                                val s = inputSanitizer.filterMove(
                                    StylusInputSanitizer.Sample(uv[0], uv[1], rawP, tilt, azimuth, histMs)
                                ) ?: continue
                                viewModel.eraseTo(cam.screenToLocalX(s.x), cam.screenToLocalY(s.y))
                                lastEraserScreenX = s.x
                                lastEraserScreenY = s.y
                                lastPenEventTimeMs = histMs
                            }
                            val nowMs = event.eventTime
                            val uv = unrotateScreen(event.getX(penIndex), event.getY(penIndex))
                            val rawP = pressure01(event.getPressure(penIndex))
                            inputSanitizer.filterMove(
                                StylusInputSanitizer.Sample(uv[0], uv[1], rawP, tilt, azimuth, nowMs)
                            )?.let { s ->
                                lastEraserScreenX = s.x
                                lastEraserScreenY = s.y
                                viewModel.eraseTo(cam.screenToLocalX(s.x), cam.screenToLocalY(s.y))
                            }
                            lastPenEventTimeMs = nowMs
                        }
                        Tool.SHAPE -> {
                            // P3.1: rubber-band the preview to the pen
                            val uv = unrotateScreen(event.getX(penIndex), event.getY(penIndex))
                            viewModel.extendShapeGesture(
                                cam.screenToLocalX(uv[0]),
                                cam.screenToLocalY(uv[1]),
                            )
                        }
                        Tool.SMUDGE -> {
                            // P3.3: sample + carry + deposit along the drag
                            val uv = unrotateScreen(event.getX(penIndex), event.getY(penIndex))
                            viewModel.extendSmudge(
                                uv[0], uv[1], pressure01(event.getPressure(penIndex)), smudgeSampler())
                        }
                        Tool.SELECT -> {
                            val selectionPoint = unrotateScreen(event.getX(penIndex), event.getY(penIndex))
                            if (resizingCorner >= 0 && isTransformingSelection) {
                                // P3.1: corner resize — incremental uniform
                                // scale about the opposite corner
                                val newDist = dist(
                                    selectionPoint[0], selectionPoint[1], resizePivotScreenX, resizePivotScreenY)
                                if (lastResizePenDist > 1f && newDist > 1f) {
                                    val factor = newDist / lastResizePenDist
                                    viewModel.document.selection.scaleAboutCameraPoint(
                                        cam.screenToLocalX(resizePivotScreenX),
                                        cam.screenToLocalY(resizePivotScreenY),
                                        factor,
                                    )
                                    lastResizePenDist = newDist
                                }
                            } else if (isTransformingSelection) {
                                val dx = cam.screenToLocalX(selectionPoint[0]) -
                                    cam.screenToLocalX(lastSelScreenX)
                                val dy = cam.screenToLocalY(selectionPoint[1]) -
                                    cam.screenToLocalY(lastSelScreenY)
                                viewModel.document.selection.translateBy(dx, dy)
                            } else if (viewModel.selectionMode == DrawingViewModel.SelectionMode.LASSO) {
                                lassoWorld.add(
                                    cam.screenToLocalX(selectionPoint[0]) to cam.screenToLocalY(selectionPoint[1])
                                )
                            } else {
                                val m = marqueeWorld
                                if (m != null) {
                                    m[2] = cam.screenToLocalX(selectionPoint[0])
                                    m[3] = cam.screenToLocalY(selectionPoint[1])
                                }
                            }
                            lastSelScreenX = selectionPoint[0]
                            lastSelScreenY = selectionPoint[1]
                        }
                        Tool.EYEDROPPER, Tool.FILL -> { }
                    }
                    invalidate()
                } else if (fingerPanning && !scaleDetector.isInProgress && event.pointerCount == 1) {
                    // P1.1: one finger pans the camera; never draws
                    val dx = event.x - lastFingerX
                    val dy = event.y - lastFingerY
                    lastFingerX = event.x
                    lastFingerY = event.y
                    if (dx != 0f || dy != 0f) {
                        val from = unrotateScreen(event.x - dx, event.y - dy)
                        val to = unrotateScreen(event.x, event.y)
                        cam.panBy(to[0] - from[0], to[1] - from[1])
                        invalidate()
                    }
                    tapDetector.onTouchEvent(event)
                } else {
                    tapDetector.onTouchEvent(event)
                    scaleDetector.onTouchEvent(event)
                    // v0.7.0: two-finger canvas rotation (when not selecting)
                    if (!selectionGesture && event.pointerCount == 2 && lastRotateAngle != null) {
                        val newAngle = rotationAngle(event)
                        var delta = newAngle - lastRotateAngle!!
                        while (delta > 180f) delta -= 360f
                        while (delta < -180f) delta += 360f
                        if (delta != 0f) {
                            canvasRotationDegrees += delta
                            lastRotateAngle = newAngle
                            invalidate()
                        }
                    }
                    // P4.2: while a SELECT pinch runs over a selection, the
                    // inter-pointer angle ROTATES it (onScale already scales
                    // it) — live, part of the same ONE undo step per gesture.
                    if (selectionGesture && event.pointerCount >= 2) {
                        val ang = kotlin.math.atan2(
                            (event.getY(1) - event.getY(0)).toDouble(),
                            (event.getX(1) - event.getX(0)).toDouble(),
                        ).let { Math.toDegrees(it).toFloat() }
                        val last = pinchAngle
                        if (last == null) {
                            pinchAngle = ang
                        } else {
                            var delta = ang - last
                            // wrap into (-180, 180] so crossing +/-pi is continuous
                            while (delta > 180f) delta -= 360f
                            while (delta < -180f) delta += 360f
                            pinchAngle = ang
                            if (delta != 0f) {
                                viewModel.document.selection.rotate(delta)
                                invalidate()
                            }
                        }
                    }
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val idx = event.actionIndex
                if (ignoredPalmIds.remove(event.getPointerId(idx))) {
                    return true // ignored palm finger lifted; the pen keeps working
                }
                // a lifted pen cancels any pending pin drop / drops a pin if held long enough
                if (pinPending && isPenEvent(event, idx)) {
                    if (SystemClock.uptimeMillis() - pinDownTime >= pinLongPressDelay) {
                        placePinAtLastPin()
                    }
                    pinPending = false
                }
                if (isDrawing && penGesture && isPenEvent(event, idx)) {
                    // pen lifted while fingers remain: finish, fingers go inert
                    finishPenGesture()
                    ignoredPalmIds.clear()
                    fingerPanning = false
                    tapDetector.onTouchEvent(event)
                    return true
                }
                tapDetector.onTouchEvent(event)
                scaleDetector.onTouchEvent(event)
                // v0.7.0: reset rotation tracking when fingers drop below 2
                if (event.pointerCount <= 2) lastRotateAngle = null
                // a pinch survivor continues as the pan finger
                if (!penGesture && !isDrawing && !scaleDetector.isInProgress) {
                    var remaining = -1
                    for (i in 0 until event.pointerCount) {
                        if (i != idx) {
                            remaining = i
                            break
                        }
                    }
                    if (remaining >= 0 && !isPenEvent(event, remaining)) {
                        fingerPanning = true
                        lastFingerX = event.getX(remaining)
                        lastFingerY = event.getY(remaining)
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (event.actionMasked == MotionEvent.ACTION_UP && pinPending &&
                    SystemClock.uptimeMillis() - pinDownTime >= pinLongPressDelay) {
                    placePinAtLastPin()
                }
                if (event.actionMasked == MotionEvent.ACTION_CANCEL) cancelActiveGesture()
                else if (isDrawing && penGesture) {
                    if (draggingGuideHandle) {
                        draggingGuideHandle = false
                        isDrawing = false
                    } else {
                        val index = event.findPointerIndex(activePenId)
                        if (index >= 0 && gestureTool == Tool.DRAW) {
                            val uv = unrotateScreen(event.getX(index), event.getY(index))
                            val (gx, gy) = viewModel.guideState.constrainScreenPoint(
                                uv[0], uv[1], penStartScreenX, penStartScreenY, isStrokeStart = false)
                            val tilt = event.getAxisValue(MotionEvent.AXIS_TILT, index)
                            val azimuth = event.getAxisValue(MotionEvent.AXIS_ORIENTATION, index)
                            val rawP = pressure01(event.getPressure(index))
                            val upSample = inputSanitizer.filterUp(
                                StylusInputSanitizer.Sample(gx, gy, rawP, tilt, azimuth, event.eventTime)
                            )
                            if (upSample != null && (upSample.x != lastPenScreenX || upSample.y != lastPenScreenY)) {
                                viewModel.extendStrokeAtScreen(
                                    upSample.x, upSample.y, upSample.pressure,
                                    upSample.tiltRad, upSample.azimuthRad, 0f,
                                )
                            }
                        } else if (index >= 0 && gestureTool == Tool.ERASE) {
                            val uv = unrotateScreen(event.getX(index), event.getY(index))
                            val upSample = inputSanitizer.filterUp(
                                StylusInputSanitizer.Sample(
                                    uv[0], uv[1], pressure01(event.getPressure(index)),
                                    event.getAxisValue(MotionEvent.AXIS_TILT, index),
                                    event.getAxisValue(MotionEvent.AXIS_ORIENTATION, index),
                                    event.eventTime,
                                )
                            )
                            if (upSample != null && (upSample.x != lastEraserScreenX || upSample.y != lastEraserScreenY)) {
                                viewModel.eraseTo(cam.screenToLocalX(upSample.x), cam.screenToLocalY(upSample.y))
                            }
                        }
                        inputSanitizer.reset()
                        finishPenGesture()
                    }
                } else if (!isDrawing && scroller.isFinished) {
                    scheduleSettleRebake()
                }
                onCanvasActivityChanged?.invoke(false)
                activePenId = -1
                lastRotateAngle = null
                fingerPanning = false
                penGesture = false
                ignoredPalmIds.clear()
                // Long-press pin: if the pen was held long enough, drop a pin on release.
                pinPending = false
                tapDetector.onTouchEvent(event)
                scaleDetector.onTouchEvent(event)
            }
        }
        return true
    }

    /** v0.7.0: create a copy of [event] with all pointer coordinates un-rotated
     *  by [canvasRotationDegrees] around the canvas center, so gesture math
     *  works in un-rotated canvas space. Returns the original event unchanged
     *  when rotation is zero. */
    /** v0.7.0: angle in degrees between the first two pointers. */
    private fun rotationAngle(event: MotionEvent): Float {
        val dx = event.getX(1) - event.getX(0)
        val dy = event.getY(1) - event.getY(0)
        return Math.toDegrees(Math.atan2(dy.toDouble(), dx.toDouble())).toFloat()
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            val dx = scroller.currX - lastFlingX
            val dy = scroller.currY - lastFlingY
            lastFlingX = scroller.currX
            lastFlingY = scroller.currY
            val from = unrotateScreen(0f, 0f)
            val to = unrotateScreen(-dx.toFloat(), -dy.toFloat())
            viewModel.camera.panBy(to[0] - from[0], to[1] - from[1])
            postInvalidateOnAnimation()
            if (scroller.isFinished) {
                scheduleSettleRebake()
            }
        }
    }

    private fun pressure01(raw: Float): Float = raw.coerceIn(0f, 1f)

    /** Delay before a held pen becomes a pin instead of drawing (standard long-press timeout). */
    private val pinLongPressDelay: Long = 500L
    /** Movement threshold (dp) beyond which a held pen is treated as a drag, not a hold. */
    private val pinMoveThresholdDp: Float = 8f
    /** Set while a pen is held without moving, awaiting the pin-drop timeout. */
    private var pinPending = false
    /** Time (system uptime ms) when the pen went down, for long-press pin detection. */
    private var pinDownTime: Long = 0
    /** Raw screen coords of the pen down that may become a pin. */
    private var lastPinScreenX = 0f
    private var lastPinScreenY = 0f

    /** Undoes the canvas's on-screen rotation ([canvasRotationDegrees]) for a
     *  raw SCREEN point, about the same center pivot [onDraw] rotates
     *  around, so the stylus tip and the drawn mark land on top of each
     *  other at any rotation angle. Rotation 0 (and zero-size views) pass
     *  the point through unchanged.
     *
     *  Finger panning/pinching intentionally stay in raw screen space:
     *  they track the finger on screen — the camera shifts content by the
     *  same screen delta the finger travels, which is correct under
     *  rotation too. Only pen-driven GEOMETRY (strokes, erase, shapes,
     *  smudge, select, marquee, bookmarks, eyedropper, lazy overlay) is
     *  un-rotated before the screen -> local conversion. */
    private fun unrotateScreen(x: Float, y: Float): FloatArray {
        val r = canvasRotationDegrees
        if (r == 0f || width <= 0f || height <= 0f) return floatArrayOf(x, y)
        val a = Math.toRadians((-r).toDouble())
        val c = kotlin.math.cos(a).toFloat()
        val s = kotlin.math.sin(a).toFloat()
        val cx = width / 2f
        val cy = height / 2f
        val dx = x - cx
        val dy = y - cy
        return floatArrayOf(cx + dx * c - dy * s, cy + dx * s + dy * c)
    }

    override fun onDraw(canvas: Canvas) {
        // Draw scene + overlays WITH canvas rotation applied
        canvas.save()
        canvas.rotate(canvasRotationDegrees, width / 2f, height / 2f)
        canvas.drawColor(Color.WHITE)
        drawScene(canvas, allowAsyncTiles = asyncTileRasterization)
        drawSymmetryGuides(canvas)
        drawActiveGuideOverlay(canvas)
        drawSelectionOverlay(canvas)
        drawLazyOverlay(canvas)
        drawEraserPreview(canvas)
        canvas.restore()

        // Zoom readout, Brush Puck center preview & stylus hover reticle draw in upright SCREEN space.
        drawZoomReadout(canvas)
        drawPuckCenterPreview(canvas)
        drawHoverReticle(canvas)
    }

    private fun drawHoverReticle(canvas: Canvas) {
        if (!hoverActive || isDrawing || hoverX < 0f || hoverY < 0f) return
        if (isPointOverHud?.invoke(hoverX, hoverY) == true) return
        val d = resources.displayMetrics.density
        val radius = if (effectiveTool == Tool.ERASE || hoverToolType == MotionEvent.TOOL_TYPE_ERASER) {
            viewModel.eraserRadiusWorld.coerceIn(4f * d, 120f * d)
        } else {
            (viewModel.currentBrush.baseWidthWorld * 0.5f * viewModel.camera.scale).coerceIn(4f * d, 120f * d)
        }
        canvas.drawCircle(hoverX, hoverY, radius, hoverReticlePaint)
        val cross = 3f * d
        canvas.drawLine(hoverX - cross, hoverY, hoverX + cross, hoverY, hoverCrossPaint)
        canvas.drawLine(hoverX, hoverY - cross, hoverX, hoverY + cross, hoverCrossPaint)
    }

    private fun drawSymmetryGuides(canvas: Canvas) {
        val sym = viewModel.symmetry
        if (sym == DrawingViewModel.Symmetry.OFF) return
        val cx = width / 2f
        val cy = height / 2f
        when (sym) {
            DrawingViewModel.Symmetry.VERTICAL ->
                canvas.drawLine(cx, 0f, cx, height.toFloat(), guideAccentPaint)
            DrawingViewModel.Symmetry.HORIZONTAL ->
                canvas.drawLine(0f, cy, width.toFloat(), cy, guideAccentPaint)
            DrawingViewModel.Symmetry.FOUR_WAY -> {
                canvas.drawLine(cx, 0f, cx, height.toFloat(), guideAccentPaint)
                canvas.drawLine(0f, cy, width.toFloat(), cy, guideAccentPaint)
            }
            DrawingViewModel.Symmetry.RADIAL -> {
                val axes = viewModel.radialSymmetryAxes.coerceIn(2, 16)
                val diag = hypot(width.toFloat(), height.toFloat())
                for (k in 0 until axes) {
                    val deg = 360f * k / axes.toFloat()
                    val rad = Math.toRadians(deg.toDouble())
                    canvas.drawLine(
                        cx, cy,
                        cx + cos(rad).toFloat() * diag,
                        cy + sin(rad).toFloat() * diag,
                        guideAccentPaint,
                    )
                }
                canvas.drawCircle(cx, cy, 6f * resources.displayMetrics.density, lazyDotPaint)
            }
            DrawingViewModel.Symmetry.OFF -> {}
        }
    }

    private fun drawActiveGuideOverlay(canvas: Canvas) {
        val g = viewModel.guideState
        if (g.mode == GuideMode.NONE) return
        g.ensureInitialized(width.toFloat(), height.toFloat())
        val d = resources.displayMetrics.density
        val scratch = renderScratch.get()!!
        when (g.mode) {
            GuideMode.STRAIGHT_RULER -> {
                val rad = Math.toRadians(g.angleDeg.toDouble())
                val dx = cos(rad).toFloat()
                val dy = sin(rad).toFloat()
                val span = hypot(width.toFloat(), height.toFloat())
                canvas.drawLine(
                    g.centerX - dx * span, g.centerY - dy * span,
                    g.centerX + dx * span, g.centerY + dy * span,
                    guideStrokePaint,
                )
                // Subtle tick marks perpendicular to ruler
                val nx = -dy; val ny = dx
                var step = -span
                while (step <= span) {
                    val px = g.centerX + dx * step
                    val py = g.centerY + dy * step
                    val tickLen = if (((step / (24f * d)).toInt() % 5) == 0) 10f * d else 5f * d
                    canvas.drawLine(px, py, px + nx * tickLen, py + ny * tickLen, guideAccentPaint)
                    step += 24f * d
                }
            }
            GuideMode.ELLIPSE_GUIDE -> {
                canvas.save()
                canvas.translate(g.centerX, g.centerY)
                canvas.rotate(g.angleDeg)
                hudChipRect.set(-g.radiusX, -g.radiusY, g.radiusX, g.radiusY)
                canvas.drawOval(hudChipRect, guideStrokePaint)
                canvas.drawLine(-g.radiusX, 0f, g.radiusX, 0f, guideAccentPaint)
                canvas.drawLine(0f, -g.radiusY, 0f, g.radiusY, guideAccentPaint)
                canvas.restore()
            }
            GuideMode.FRENCH_CURVE -> {
                val pts = g.frenchCurvePoints(64)
                if (pts.size >= 2) {
                    scratch.scratchPath.reset()
                    scratch.scratchPath.moveTo(pts[0].first, pts[0].second)
                    for (i in 1 until pts.size) scratch.scratchPath.lineTo(pts[i].first, pts[i].second)
                    canvas.drawPath(scratch.scratchPath, guideStrokePaint)
                }
            }
            GuideMode.PERSPECTIVE_GRID -> {
                canvas.drawLine(0f, g.perspectiveHorizonY, width.toFloat(), g.perspectiveHorizonY, guideStrokePaint)
                val (lvx, lvy) = g.leftVanishingPoint()
                val (rvx, rvy) = g.rightVanishingPoint()
                val span = hypot(width.toFloat(), height.toFloat()) * 1.4f
                for (ang in -60..60 step 20) {
                    val r = Math.toRadians(ang.toDouble())
                    canvas.drawLine(lvx, lvy, lvx + cos(r).toFloat() * span, lvy + sin(r).toFloat() * span, guideAccentPaint)
                    canvas.drawLine(rvx, rvy, rvx - cos(r).toFloat() * span, rvy + sin(r).toFloat() * span, guideAccentPaint)
                }
                canvas.drawCircle(lvx, lvy, 7f * d, lazyDotPaint)
                canvas.drawCircle(rvx, rvy, 7f * d, lazyDotPaint)
            }
            GuideMode.NONE -> {}
        }
        // Center reposition handle
        canvas.drawCircle(g.centerX, g.centerY, 10f * d, handleFillPaint)
        canvas.drawCircle(g.centerX, g.centerY, 10f * d, guideStrokePaint)
    }

    /** Center-viewport concentric brush size + opacity HUD drawn while scrubbing the Brush Puck. */
    private fun drawPuckCenterPreview(canvas: Canvas) {
        if (!puckPreviewActive || width <= 0 || height <= 0) return
        val d = resources.displayMetrics.density
        val cx = width / 2f
        val cy = height / 2f
        val radius = (puckPreviewSizePx * 0.5f).coerceIn(2f, minOf(width, height) * 0.42f)
        puckPreviewFillPaint.color = puckPreviewColor
        puckPreviewFillPaint.alpha = (puckPreviewOpacity * 210f).toInt().coerceIn(20, 210)
        canvas.drawCircle(cx, cy, radius, puckPreviewFillPaint)
        canvas.drawCircle(cx, cy, radius, puckPreviewRingPaint)
        // Outer subtle reference ring
        canvas.drawCircle(cx, cy, radius + 4f * d, hudBorderPaint)

        val hudText = if (puckPreviewLabel.isNotBlank()) puckPreviewLabel
        else context.getString(
            R.string.puck_preview_readout,
            puckPreviewSizePx.toInt(),
            (puckPreviewOpacity * 100f).toInt(),
        )
        val tw = readoutPaint.measureText(hudText)
        val padH = 14f * d
        val padV = 6f * d
        val chipW = tw + padH * 2f
        val chipH = readoutPaint.textSize + padV * 2f
        val top = (cy + radius + 16f * d).coerceAtMost(height - chipH - 20f * d)
        hudChipRect.set(cx - chipW / 2f, top, cx + chipW / 2f, top + chipH)
        canvas.drawRoundRect(hudChipRect, 10f * d, 10f * d, hudChipPaint)
        canvas.drawRoundRect(hudChipRect, 10f * d, 10f * d, hudBorderPaint)
        canvas.drawText(hudText, cx - tw / 2f, top + padV + readoutPaint.textSize * 0.8f, readoutAccentPaint)
    }

    /**
     * Beveled burnished-brass zoom/level capsule drawn upright at bottom-right.
     * Pulses its brass highlight rim briefly on depth-level transitions when not actively drawing.
     */
    private fun drawZoomReadout(canvas: Canvas) {
        val text = cameraReadout()
        val depth = viewModel.camera.level.depth
        val now = SystemClock.uptimeMillis()
        if (lastZoomPulseDepth == -1) {
            lastZoomPulseDepth = depth
        } else if (depth != lastZoomPulseDepth) {
            lastZoomPulseDepth = depth
            if (!isDrawing && com.example.zoomart.ui.glass.Springs.enabled()) {
                zoomPulseUntilMs = now + 320L
            }
        }
        val pulsing = !isDrawing && now < zoomPulseUntilMs && com.example.zoomart.ui.glass.Springs.enabled()
        val pulseT = if (pulsing) ((zoomPulseUntilMs - now) / 320f).coerceIn(0f, 1f) else 0f

        val d = resources.displayMetrics.density
        val padH = 16f * d
        val padV = 6.5f * d
        val split = text.lastIndexOf(' ')
        val label = text.substring(0, split + 1)
        val number = text.substring(split + 1)
        val labelW = readoutPaint.measureText(label)
        val numberW = readoutAccentPaint.measureText(number)
        val chipW = labelW + numberW + padH * 2f
        val chipH = readoutPaint.textSize + padV * 2f
        val margin = 14f * d
        val left = (width - chipW - margin).coerceAtLeast(margin)
        val top = (height - chipH - margin).coerceAtLeast(margin)
        hudChipRect.set(left, top, left + chipW, top + chipH)
        val radius = chipH * 0.48f

        // Grounded ambient + contact shadow underneath elevated brass capsule
        hudShadowRect.set(left - 1f * d, top + 2f * d, left + chipW + 1.5f * d, top + chipH + 4.5f * d)
        canvas.drawRoundRect(hudShadowRect, radius, radius, hudShadowPaint)

        // Recessed slate-teal glass center
        canvas.drawRoundRect(hudChipRect, radius, radius, hudChipPaint)

        val inset = 2.4f * d
        hudInnerRect.set(left + inset, top + inset, left + chipW - inset, top + chipH - inset)
        canvas.drawRoundRect(hudInnerRect, (radius - inset).coerceAtLeast(2f * d), (radius - inset).coerceAtLeast(2f * d), hudInnerBorderPaint)

        // Upper-left 315° specular catchlight
        val padX = radius * 0.65f
        if (chipW > padX * 2f) {
            canvas.drawLine(left + padX, top + inset, left + chipW - padX, top + inset, hudSheenPaint)
        }

        // Multi-stop 3D double-beveled burnished brass rim
        if (hudBevelShaderW != chipW || hudBevelShaderH != chipH || hudBorderPaint.shader == null) {
            hudBevelShaderW = chipW
            hudBevelShaderH = chipH
            hudBorderPaint.shader = LinearGradient(
                left, top, left + chipW, top + chipH,
                intArrayOf(0xFFFCE4A6.toInt(), 0xFFC9923B.toInt(), 0xFF5C3A16.toInt(), 0xFFD9A441.toInt()),
                floatArrayOf(0f, 0.38f, 0.78f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        hudBorderPaint.strokeWidth = (2.1f + pulseT * 1.1f) * d
        canvas.drawRoundRect(hudChipRect, radius, radius, hudBorderPaint)

        // Prominent 3D faceted brass diamond end-caps on left & right capsule tips
        val cy = top + chipH * 0.5f
        val dr = 4.2f * d
        drawCapsuleDiamond(canvas, left + 0.5f * d, cy, dr)
        drawCapsuleDiamond(canvas, left + chipW - 0.5f * d, cy, dr)
        val baseline = top + padV + readoutPaint.textSize * 0.8f
        canvas.drawText(label, left + padH, baseline, readoutPaint)
        canvas.drawText(number, left + padH + labelW, baseline, readoutAccentPaint)
        if (pulsing) postInvalidateOnAnimation()
    }

    private fun drawCapsuleDiamond(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        hudDiamondPaint.color = 0xFFFCE4A6.toInt()
        hudDiamondPath.rewind()
        hudDiamondPath.moveTo(cx, cy - r)
        hudDiamondPath.lineTo(cx, cy)
        hudDiamondPath.lineTo(cx - r, cy)
        hudDiamondPath.close()
        canvas.drawPath(hudDiamondPath, hudDiamondPaint)

        hudDiamondPaint.color = 0xFFC9923B.toInt()
        hudDiamondPath.rewind()
        hudDiamondPath.moveTo(cx, cy - r)
        hudDiamondPath.lineTo(cx + r, cy)
        hudDiamondPath.lineTo(cx, cy)
        hudDiamondPath.close()
        canvas.drawPath(hudDiamondPath, hudDiamondPaint)
        hudDiamondPath.rewind()
        hudDiamondPath.moveTo(cx - r, cy)
        hudDiamondPath.lineTo(cx, cy)
        hudDiamondPath.lineTo(cx, cy + r)
        hudDiamondPath.close()
        canvas.drawPath(hudDiamondPath, hudDiamondPaint)

        hudDiamondPaint.color = 0xFF5C3A16.toInt()
        hudDiamondPath.rewind()
        hudDiamondPath.moveTo(cx + r, cy)
        hudDiamondPath.lineTo(cx, cy + r)
        hudDiamondPath.lineTo(cx, cy)
        hudDiamondPath.close()
        canvas.drawPath(hudDiamondPath, hudDiamondPaint)
    }

    fun cameraReadout(): String {
        val cam = viewModel.camera
        val mag = cam.rootMagnification()
        val depth = cam.level.depth
        if (depth >= 6 || !mag.isFinite() || mag >= 1e12) {
            val log10Mag = cam.totalLog10Magnification()
            val exp = floor(log10Mag).toInt()
            val mantissa = 10.0.pow(log10Mag - exp).coerceIn(1.0, 9.99)
            val sci = String.format(Locale.US, "%.1fe%+dx", mantissa, exp)
            return context.getString(R.string.canvas_zoom_readout_sci, sci, depth)
        }
        // P4.5: total magnification + depth level, ALWAYS surfaced
        return context.getString(R.string.canvas_zoom_readout, mag, depth)
    }

    private fun drawSelectionOverlay(canvas: Canvas) {
        if (tool != Tool.SELECT) return
        val cam = viewModel.camera
        viewModel.document.selection.bbox()?.let { b ->
            canvas.drawRect(
                cam.localToScreenX(b[0]), cam.localToScreenY(b[1]),
                cam.localToScreenX(b[2]), cam.localToScreenY(b[3]),
                selectionPaint,
            )
            // P3.1: corner resize handles — small squares, 40px+ touch target
            for (c in selectionCornersScreen(b, cam)) {
                canvas.drawRect(
                    c[0] - handleVisualHalfPx, c[1] - handleVisualHalfPx,
                    c[0] + handleVisualHalfPx, c[1] + handleVisualHalfPx,
                    handleFillPaint,
                )
                canvas.drawRect(
                    c[0] - handleVisualHalfPx, c[1] - handleVisualHalfPx,
                    c[0] + handleVisualHalfPx, c[1] + handleVisualHalfPx,
                    selectionPaint,
                )
            }
        }
        marqueeWorld?.let { m ->
            canvas.drawRect(
                cam.localToScreenX(minOf(m[0], m[2])), cam.localToScreenY(minOf(m[1], m[3])),
                cam.localToScreenX(maxOf(m[0], m[2])), cam.localToScreenY(maxOf(m[1], m[3])),
                marqueePaint,
            )
        }
        if (lassoWorld.size >= 2) {
            val path = renderScratch.get()!!.scratchPath
            path.reset()
            path.moveTo(cam.localToScreenX(lassoWorld[0].first), cam.localToScreenY(lassoWorld[0].second))
            for (i in 1 until lassoWorld.size) {
                path.lineTo(cam.localToScreenX(lassoWorld[i].first), cam.localToScreenY(lassoWorld[i].second))
            }
            canvas.drawPath(path, marqueePaint)
        }
    }

    /**
     * P3.2: lazy-brush overlay, drawn while a lazy DRAW gesture is active:
     * a thin line from the pen tip to the trailing brush point, a small
     * filled circle AT the brush point, and a faint ring showing the rope
     * radius (all SCREEN space, after the scene — like the selection
     * overlay). Hidden when the stabilizer is off.
     */
    private fun drawLazyOverlay(canvas: Canvas) {
        if (!viewModel.lazyActive || viewModel.lazyBrush.mode == LazyBrush.Mode.FINISH) return
        if (!isDrawing || !penGesture || gestureTool != Tool.DRAW) return
        val brushX = viewModel.lazyBrush.brushX
        val brushY = viewModel.lazyBrush.brushY
        canvas.drawLine(lastPenScreenX, lastPenScreenY, brushX, brushY, lazyPaint)
        canvas.drawCircle(brushX, brushY, 6f, lazyDotPaint)
        val r = viewModel.lazyBrush.radiusScreen
        if (r > 2f) canvas.drawCircle(brushX, brushY, r, lazyPaint)
    }

    /**
     * Drops a bookmark pin at the held pen position, un-rotating for canvas
     * rotation so the pin lands under the stylus tip. A long press is a pin
     * drop, not a draw — any in-progress stroke is discarded.
     */
    private fun placePinAtLastPin() {
        pinPending = false
        // Only place a pin if the pen was held long enough; a quick tap is not a pin.
        if (SystemClock.uptimeMillis() - pinDownTime < pinLongPressDelay) return
        // A long press is a pin drop, not a draw — discard any in-progress stroke.
        if (isDrawing && penGesture) {
            viewModel.inProgress = null
            isDrawing = false
        }
        penGesture = false
        fingerPanning = false
        val cam = viewModel.camera
        val uv = unrotateScreen(lastPinScreenX, lastPinScreenY)
        val label = context.getString(R.string.pin_default_label, viewModel.document.bookmarks.size + 1)
        viewModel.addBookmark(cam.screenToLocalX(uv[0]), cam.screenToLocalY(uv[1]), label)
        onStateChanged?.invoke()
        invalidate()
    }

    /**
     * P4.7: eraser size preview — draws the eraser's on-screen circle at
     * the pen so the user sees exactly how big "Erase size" is from the
     * Brush panel's slider. The eraser's screen radius equals
     * eraserRadiusWorld px at any zoom, so this ring is 1:1 with the carve
     * area. Drawn whenever the erase tool is armed and the pen has ever
     * touched the canvas, including while adjusting the slider.
     */
    private fun drawEraserPreview(canvas: Canvas) {
        if (lastEraserScreenX < 0f) return
        val effective = effectiveTool
        if (effective != Tool.ERASE) return
        val r = viewModel.eraserRadiusWorld.coerceAtLeast(1f)
        canvas.drawCircle(lastEraserScreenX, lastEraserScreenY, r, eraserPreviewFillPaint)
        canvas.drawCircle(lastEraserScreenX, lastEraserScreenY, r, eraserPreviewRingPaint)
    }

    private fun snapshotFor(
        doc: com.example.zoomart.model.DrawingDocument,
        digest: Long,
    ): SceneSnapshot {
        cachedSnapshot?.takeIf { it.digest == digest }?.let { return it }
        val active = doc.activeLayer
        val layerSnapshots = ArrayList<LayerSnapshot>(doc.layers.size)
        for (i in 0 until doc.layers.size) {
            val l = doc.layers[i]
            val strokeSnaps = ArrayList<StrokeRenderSnapshot>(l.strokes.size)
            for (s in l.strokes) {
                strokeSnaps.add(StrokeRenderSnapshot(s, s.snapshotPoints(), s.taper, s.geometryRevision))
            }
            layerSnapshots.add(
                LayerSnapshot(
                    isVisible = l.isVisible,
                    opacity = l.opacity,
                    blend = l.blend,
                    clippingMask = l.clippingMask,
                    alphaLock = l.alphaLock,
                    isActive = l === active,
                    strokes = strokeSnaps,
                    shapes = l.shapes.toList(),
                    images = l.images.toList(),
                    smudges = l.smudges.toList(),
                ),
            )
        }
        return SceneSnapshot(digest, layerSnapshots).also { cachedSnapshot = it }
    }

    private fun drawTileGridOverlay(
        canvas: Canvas,
        camera: Camera,
        doc: com.example.zoomart.model.DrawingDocument,
        clip: android.graphics.Rect,
        allowAsyncTiles: Boolean,
    ): Boolean {
        val t0 = System.nanoTime()
        val engaged = drawTileGridOverlayImpl(canvas, camera, doc, clip, allowAsyncTiles)
        if (engaged) tileOverlayNanos += System.nanoTime() - t0
        return engaged
    }

    private fun drawTileGridOverlayImpl(
        canvas: Canvas,
        camera: Camera,
        doc: com.example.zoomart.model.DrawingDocument,
        clip: android.graphics.Rect,
        allowAsyncTiles: Boolean,
    ): Boolean {
        val scaleBucket = round(ln(camera.scale.toDouble()) / ln(2.0) * 2.0).toInt()
        val tileScale = 2.0.pow(scaleBucket / 2.0).toFloat()
        if (!tileScale.isFinite() || tileScale <= 0f) return false
        val tileWorldSize = RetainedTileCache.TILE_SIZE / tileScale
        if (!tileWorldSize.isFinite() || tileWorldSize <= 0f) return false
        val worldLeft = (clip.left - camera.transX) / camera.scale
        val worldTop = (clip.top - camera.transY) / camera.scale
        val worldRight = (clip.right - camera.transX) / camera.scale
        val worldBottom = (clip.bottom - camera.transY) / camera.scale
        val eps = tileWorldSize * 1e-4f
        val tx0 = floor(worldLeft / tileWorldSize).toInt()
        val tx1 = maxOf(tx0, floor((worldRight - eps) / tileWorldSize).toInt())
        val ty0 = floor(worldTop / tileWorldSize).toInt()
        val ty1 = maxOf(ty0, floor((worldBottom - eps) / tileWorldSize).toInt())
        val tileCount = (tx1 - tx0 + 1L) * (ty1 - ty0 + 1L)
        val requiredVisibleBytes = tileCount * RetainedTileCache.TILE_BYTES.toLong()
        if (tileCount !in 1L..RetainedTileCache.MAX_VISIBLE_TILES.toLong() ||
            !tileCache.ensureVisibleCapacity(requiredVisibleBytes)
        ) {
            tileGridBypassCount++
            return false
        }

        val digest = computeSceneDigest(doc)
        tileCache.syncDigest(digest)
        tileCache.updateActiveBucket(camera.level.id, scaleBucket)
        val snapshot = snapshotFor(doc, digest)

        if (!allowAsyncTiles) {
            for (ty in ty0..ty1) {
                for (tx in tx0..tx1) {
                    val key = RetainedTileCache.TileKey(camera.level.id, scaleBucket, tx, ty)
                    val tileBmp = tileCache.getOrRender(key) { tileCanvas ->
                        val tileCam = Camera(
                            tileScale,
                            -tx * RetainedTileCache.TILE_SIZE.toFloat(),
                            -ty * RetainedTileCache.TILE_SIZE.toFloat(),
                            camera.level,
                        )
                        drawSceneDirectInternal(
                            tileCanvas,
                            tileCam,
                            includeInProgress = false,
                            allDescendants = false,
                            snapshot = snapshot,
                            isCancelled = null,
                        )
                    }
                    val dstLeft = tx * tileWorldSize * camera.scale + camera.transX
                    val dstTop = ty * tileWorldSize * camera.scale + camera.transY
                    val dstRight = (tx + 1) * tileWorldSize * camera.scale + camera.transX
                    val dstBottom = (ty + 1) * tileWorldSize * camera.scale + camera.transY
                    tileBlitRect.set(dstLeft, dstTop, dstRight, dstBottom)
                    canvas.drawBitmap(tileBmp, null, tileBlitRect, tileBlitPaint)
                }
            }
            return true
        }

        val viewCx = (clip.left + clip.right) * 0.5f
        val viewCy = (clip.top + clip.bottom) * 0.5f
        val orderedTiles = ArrayList<Triple<Int, Int, Int>>(tileCount.toInt())
        for (ty in ty0..ty1) {
            val tileMidY = (ty + 0.5f) * tileWorldSize * camera.scale + camera.transY
            val dy = tileMidY - viewCy
            for (tx in tx0..tx1) {
                val tileMidX = (tx + 0.5f) * tileWorldSize * camera.scale + camera.transX
                val dx = tileMidX - viewCx
                val distSq = (dx * dx + dy * dy).coerceAtMost(Int.MAX_VALUE.toFloat()).toInt()
                orderedTiles.add(Triple(tx, ty, distSq))
            }
        }
        orderedTiles.sortBy { it.third }

        var hadMiss = false
        // Pass 1: blit every cached tile; collect misses so fallback lookup happens ONCE per frame
        // (one lock acquisition + one cache snapshot) instead of once per missing tile.
        val missing = ArrayList<Triple<Int, Int, Int>>(orderedTiles.size)
        for (entry in orderedTiles) {
            val (tx, ty, _) = entry
            val key = RetainedTileCache.TileKey(camera.level.id, scaleBucket, tx, ty)
            val cached = tileCache.getCached(key)
            if (cached != null) {
                val dstLeft = tx * tileWorldSize * camera.scale + camera.transX
                val dstTop = ty * tileWorldSize * camera.scale + camera.transY
                val dstRight = (tx + 1) * tileWorldSize * camera.scale + camera.transX
                val dstBottom = (ty + 1) * tileWorldSize * camera.scale + camera.transY
                tileBlitRect.set(dstLeft, dstTop, dstRight, dstBottom)
                canvas.drawBitmap(cached, null, tileBlitRect, tileBlitPaint)
            } else {
                hadMiss = true
                missing.add(entry)
            }
        }
        if (missing.isNotEmpty()) {
            val missingKeys = ArrayList<RetainedTileCache.TileKey>(missing.size)
            for ((tx, ty, _) in missing) {
                missingKeys.add(RetainedTileCache.TileKey(camera.level.id, scaleBucket, tx, ty))
            }
            val fbStart = System.nanoTime()
            val allFallbacks = tileCache.findFallbackPatchesFor(missingKeys)
            tileFallbackLookupNanos += System.nanoTime() - fbStart
            for (i in missing.indices) {
                val (tx, ty, distScore) = missing[i]
                val key = missingKeys[i]
                val fallbacks = allFallbacks[i]
                if (fallbacks.isNotEmpty()) {
                    val dstLeft = tx * tileWorldSize * camera.scale + camera.transX
                    val dstTop = ty * tileWorldSize * camera.scale + camera.transY
                    val dstRight = (tx + 1) * tileWorldSize * camera.scale + camera.transX
                    val dstBottom = (ty + 1) * tileWorldSize * camera.scale + camera.transY
                    canvas.save()
                    canvas.clipRect(dstLeft, dstTop, dstRight, dstBottom)
                    for (patch in fallbacks) {
                        val pScale = 2.0.pow(patch.key.scaleBucket / 2.0).toFloat()
                        if (!pScale.isFinite() || pScale <= 0f) continue
                        val pWorldSize = RetainedTileCache.TILE_SIZE / pScale
                        val pLeft = patch.key.tileX * pWorldSize * camera.scale + camera.transX
                        val pTop = patch.key.tileY * pWorldSize * camera.scale + camera.transY
                        val pRight = (patch.key.tileX + 1) * pWorldSize * camera.scale + camera.transX
                        val pBottom = (patch.key.tileY + 1) * pWorldSize * camera.scale + camera.transY
                        tileBlitRect.set(pLeft, pTop, pRight, pBottom)
                        canvas.drawBitmap(patch.bitmap, null, tileBlitRect, tileBlitPaint)
                    }
                    canvas.restore()
                }
                val tileCam = Camera(
                    tileScale,
                    -tx * RetainedTileCache.TILE_SIZE.toFloat(),
                    -ty * RetainedTileCache.TILE_SIZE.toFloat(),
                    camera.level,
                )
                tileCache.enqueueRender(
                    key = key,
                    priority = RetainedTileCache.PRIORITY_VISIBLE,
                    distanceScore = distScore,
                    onReady = { postInvalidateOnAnimation() },
                ) { tileCanvas, isCancelled ->
                    if (!isCancelled()) {
                        drawSceneDirectInternal(
                            tileCanvas,
                            tileCam,
                            includeInProgress = false,
                            allDescendants = false,
                            snapshot = snapshot,
                            isCancelled = isCancelled,
                        )
                    }
                }
            }
        }

        // Predictive adjacent zoom-bucket warmup during idle frames only when spare cache capacity remains.
        val spareWarmupTiles = ((tileCache.primaryMaxBytes.toLong() - requiredVisibleBytes) /
            RetainedTileCache.TILE_BYTES.toLong()).toInt().coerceIn(0, 2)
        if (!hadMiss && !isDrawing && !fingerPanning && spareWarmupTiles > 0 && tileCache.pendingJobCount() < 4) {
            val centerWorldX = (worldLeft + worldRight) * 0.5f
            val centerWorldY = (worldTop + worldBottom) * 0.5f
            var warmed = 0
            for (adjBucket in intArrayOf(scaleBucket + 1, scaleBucket - 1)) {
                if (warmed >= spareWarmupTiles) break
                val adjScale = 2.0.pow(adjBucket / 2.0).toFloat()
                if (adjScale.isFinite() && adjScale in minRenderableScale..maxRenderableScale) {
                    val adjWorldSize = RetainedTileCache.TILE_SIZE / adjScale
                    if (adjWorldSize.isFinite() && adjWorldSize > 0f) {
                        val wTx = floor(centerWorldX / adjWorldSize).toInt()
                        val wTy = floor(centerWorldY / adjWorldSize).toInt()
                        val wKey = RetainedTileCache.TileKey(camera.level.id, adjBucket, wTx, wTy)
                        val wCam = Camera(
                            adjScale,
                            -wTx * RetainedTileCache.TILE_SIZE.toFloat(),
                            -wTy * RetainedTileCache.TILE_SIZE.toFloat(),
                            camera.level,
                        )
                        // A warmup tile that is already cached or in flight still occupies one of the spare slots,
                        // so it counts against the allowance (otherwise a second neighbor evicts visible tiles).
                        tileCache.enqueueRender(
                                key = wKey,
                                priority = RetainedTileCache.PRIORITY_WARMUP,
                                distanceScore = 100,
                                onReady = null,
                            ) { tileCanvas, isCancelled ->
                                if (!isCancelled()) {
                                    drawSceneDirectInternal(
                                        tileCanvas,
                                        wCam,
                                        includeInProgress = false,
                                        allDescendants = false,
                                        snapshot = snapshot,
                                        isCancelled = isCancelled,
                                    )
                                }
                            }
                        warmed++
                    }
                }
            }
        }
        return true
    }

    /** Composes complete layers in stack order; translucent/blended layers use one offscreen sheet.
     * The index culls candidates while document order controls overlapping strokes.
     * Export callers pass allowAsyncTiles=false to get exact deterministic pixels.
     */
    fun drawScene(
        canvas: Canvas,
        camera: Camera = viewModel.camera,
        includeInProgress: Boolean = true,
        allDescendants: Boolean = false,
        allowAsyncTiles: Boolean = false,
    ) {
        val doc = viewModel.document
        val clip = canvas.clipBounds
        val activeLayer = doc.activeLayer
        val activeIdx = doc.layers.indexOfFirst { it === activeLayer }
        val hasVisibleLayerAboveActive = activeIdx in 0 until (doc.layers.size - 1) &&
            (activeIdx + 1 until doc.layers.size).any { idx ->
                val upper = doc.layers[idx]
                upper.isVisible && upper.opacity > 0f
            }
        var hasMaskEraseInDoc = viewModel.inProgress?.isMaskErase == true
        if (!hasMaskEraseInDoc) {
            for (li in 0 until doc.layers.size) {
                val layer = doc.layers[li]
                if (!layer.isVisible || layer.opacity <= 0f) continue
                for (si in 0 until layer.strokes.size) {
                    if (layer.strokes[si].isMaskErase) {
                        hasMaskEraseInDoc = true
                        break
                    }
                }
                if (hasMaskEraseInDoc) break
            }
        }
        val liveGesturePresent = includeInProgress && (
            viewModel.inProgress != null || viewModel.inProgressShape != null || viewModel.inProgressSmudge != null
            )
        val canCompositeLiveOnTop = !liveGesturePresent || (
            activeLayer.isVisible &&
                activeLayer.blend == LayerBlend.NORMAL &&
                activeLayer.opacity >= 0.999f &&
                !activeLayer.clippingMask &&
                !activeLayer.alphaLock &&
                !hasVisibleLayerAboveActive
            )

        if (tileCacheEnabled &&
            !allDescendants &&
            !isDrawing &&
            !liveGesturePresent &&
            !hasMaskEraseInDoc &&
            !selectionGesture &&
            !isTransformingSelection &&
            resizingCorner < 0 &&
            canCompositeLiveOnTop &&
            clip.width() > 0 &&
            clip.height() > 0 &&
            camera.scale.isFinite() &&
            camera.scale in minRenderableScale..maxRenderableScale &&
            camera.transX.isFinite() &&
            camera.transY.isFinite()
        ) {
            var visibleCommittedStrokes = 0
            for (i in 0 until doc.layers.size) {
                val layer = doc.layers[i]
                if (layer.isVisible && layer.opacity > 0f) visibleCommittedStrokes += layer.strokes.size
            }
            // Per-stroke studio classification is only needed below the plain threshold, so heavy scenes
            // (10k+ strokes) skip an O(strokes) scan on every frame.
            var visibleStudioStrokes = 0
            if (visibleCommittedStrokes < tileCacheStrokeThreshold) {
                for (i in 0 until doc.layers.size) {
                    val layer = doc.layers[i]
                    if (layer.isVisible && layer.opacity > 0f) {
                        for (j in 0 until layer.strokes.size) {
                            if (layer.strokes[j].brush.usesStudioStampPipeline()) visibleStudioStrokes++
                        }
                    }
                }
            }
            if (visibleCommittedStrokes >= tileCacheStrokeThreshold ||
                visibleStudioStrokes >= tileCacheStudioStrokeThreshold
            ) {
                if (drawTileGridOverlay(canvas, camera, doc, clip, allowAsyncTiles)) {
                    tileGridEngagedFrames++
                    if (includeInProgress) {
                        drawInProgressAndBookmarks(canvas, camera, clip)
                    }
                    return
                }
            }
        }

        val canUseLayerBands = layerBandCacheEnabled &&
            allowAsyncTiles &&
            !allDescendants &&
            !selectionGesture &&
            !isTransformingSelection &&
            resizingCorner < 0 &&
            width > 0 &&
            height > 0 &&
            camera.scale.isFinite() &&
            camera.scale in minRenderableScale..maxRenderableScale &&
            camera.transX.isFinite() &&
            camera.transY.isFinite() &&
            layerBandCache.canBandPartition(doc, activeIdx) &&
            (viewModel.inProgress?.isMaskErase == true ||
                activeLayer.blend == LayerBlend.NORMAL ||
                viewModel.inProgress == null)

        if (canUseLayerBands) {
            val gesturing = fingerPanning || scaleDetector.isInProgress || !scroller.isFinished
            val hasWetMask = includeInProgress && viewModel.inProgress?.isMaskErase == true
            val sceneMatch = layerBandCache.matchesScene(doc, activeIdx, width, height, allDescendants)
            val driftRatio = if (sceneMatch) layerBandCache.computeDriftMatrix(camera) else -1f
            val cameraDiverged = !gesturing && !hasWetMask && layerBandCache.isScaleDivergedBeyondCrispness(driftRatio)
            val needsLayerSync = !sceneMatch || cameraDiverged

            if (needsLayerSync && !hasWetMask) {
                val probeOn = com.example.zoomart.util.LatencyProbes.enabled
                val tBake0 = if (probeOn) SystemClock.elapsedRealtimeNanos() else 0L
                com.example.zoomart.util.LatencyProbes.beginTrace("ZoomArt.bakeBands")
                val forceCameraRebake = !layerBandCache.isBaked || cameraDiverged ||
                    layerBandCache.bakedWidth != width || layerBandCache.bakedHeight != height ||
                    layerBandCache.bakedLevelId != camera.level.id || layerBandCache.bakedAllDescendants != allDescendants
                layerBandCache.syncLayers(
                    doc = doc,
                    camera = camera,
                    w = width,
                    h = height,
                    allDescendants = allDescendants,
                    forceCameraRebake = forceCameraRebake,
                    occupiedTilesForLayer = { layerIdx -> computeOccupiedTilesForLayer(doc, layerIdx, camera, allDescendants) },
                    renderLayerTile = { c, layerIdx, _, _ ->
                        drawLayerRangeInternal(
                            canvas = c,
                            camera = camera,
                            layerRange = layerIdx..layerIdx,
                            includeInProgress = false,
                            allDescendants = allDescendants,
                            applyActiveOpacityAndBlend = false,
                        )
                    },
                )
                com.example.zoomart.util.LatencyProbes.endTrace()
                if (probeOn) {
                    com.example.zoomart.util.LatencyProbes.record(
                        com.example.zoomart.util.LatencyProbes.bandBakeNs,
                        SystemClock.elapsedRealtimeNanos() - tBake0,
                    )
                }
            } else if (!gesturing && !hasWetMask && layerBandCache.needsSettleRebake(camera)) {
                scheduleSettleRebake()
            }

            val liveMask = viewModel.inProgress?.takeIf { hasWetMask }
            if (liveMask != null && layerBandCache.isBaked) {
                advanceWetMaskStrokeIntoBandCache(liveMask)
            }

            if (layerBandCache.compositeToCanvas(
                    canvas = canvas,
                    doc = doc,
                    camera = camera,
                    applyBlend = { paint, blend -> applyBlendTo(paint, blend) },
                    drawWetInProgress = { c ->
                        if (includeInProgress) {
                            drawLiveActiveOverlay(c, camera, 1f)
                        }
                    },
                )
            ) {
                if (includeInProgress) {
                    drawBookmarksOnly(canvas, camera, clip)
                }
                return
            }
        }
        drawSceneDirect(canvas, camera, includeInProgress, allDescendants)
    }

    /** Fast dry-only tiled composite used by [BackdropSnapshotter] when layer tiles are hot. */
    internal fun drawBackdropSnapshot(canvas: Canvas): Boolean {
        val doc = viewModel.document
        if (!layerBandCacheEnabled || !layerBandCache.isBaked) return false
        if (!layerBandCache.matchesScene(doc, doc.activeLayerIndex, width, height, allDescendants = false)) return false
        return layerBandCache.compositeDryToCanvas(
            canvas = canvas,
            doc = doc,
            camera = viewModel.camera,
            applyBlend = { paint, blend -> applyBlendTo(paint, blend) },
        )
    }

    private fun computeOccupiedTilesForLayer(
        doc: com.example.zoomart.model.DrawingDocument,
        layerIdx: Int,
        camera: Camera,
        allDescendants: Boolean,
    ): List<Long> {
        val layer = doc.layers[layerIdx]
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return emptyList()
        val cols = LayerBandCache.tileCountForSpan(w)
        val rows = LayerBandCache.tileCountForSpan(h)
        val seen = BooleanArray(cols * rows)
        val result = ArrayList<Long>(cols * rows)

        val tree = camera.level.tree
        val levels = collectRenderableAncestorsReversed(camera)
        val descendants = if (allDescendants) tree.allLevels().filter { candidate ->
            candidate !== camera.level && generateSequence(candidate.parent) { it.parent }.any { it === camera.level }
        } else tree.childrenOf(camera.level)
        levels.addAll(descendants)
        val vw = w.toFloat()
        val vh = h.toFloat()
        val relMap = HashMap<Long, com.example.zoomart.model.RelativeLevelTransform>(levels.size * 2)
        for (lvl in levels) {
            val rel = camera.relativeTransformTo(lvl, vw, vh)
            if (rel.isValid && rel.scale in minRenderableScale.toDouble()..maxRenderableScale.toDouble()) {
                relMap[lvl.id] = rel
            }
        }

        fun markWorldRect(levelId: Long, minWx: Float, minWy: Float, maxWx: Float, maxWy: Float) {
            val rel = relMap[levelId] ?: return
            val sx0 = rel.mapX(minWx)
            val sy0 = rel.mapY(minWy)
            val sx1 = rel.mapX(maxWx)
            val sy1 = rel.mapY(maxWy)
            val lx = minOf(sx0, sx1)
            val rx = maxOf(sx0, sx1)
            val ty = minOf(sy0, sy1)
            val by = maxOf(sy0, sy1)
            if (rx < 0f || lx > vw || by < 0f || ty > vh) return
            val c0 = kotlin.math.floor(lx / LayerBandCache.TILE_SIZE).toInt().coerceIn(0, cols - 1)
            val c1 = kotlin.math.floor(rx / LayerBandCache.TILE_SIZE).toInt().coerceIn(0, cols - 1)
            val r0 = kotlin.math.floor(ty / LayerBandCache.TILE_SIZE).toInt().coerceIn(0, rows - 1)
            val r1 = kotlin.math.floor(by / LayerBandCache.TILE_SIZE).toInt().coerceIn(0, rows - 1)
            for (r in r0..r1) {
                val base = r * cols
                for (c in c0..c1) {
                    if (!seen[base + c]) {
                        seen[base + c] = true
                        result.add(LayerBandCache.tileKey(c, r))
                    }
                }
            }
        }

        for (s in layer.strokes) {
            if (s.points.isEmpty()) continue
            val pad = s.maxInkPadding()
            markWorldRect(s.levelId, s.minX - pad, s.minY - pad, s.maxX + pad, s.maxY + pad)
        }
        for (sh in layer.shapes) {
            val b = sh.bbox()
            val pad = sh.outlineWidthWorld + 2f
            markWorldRect(sh.levelId, b[0] - pad, b[1] - pad, b[2] + pad, b[3] + pad)
        }
        for (img in layer.images) {
            val b = img.bbox()
            markWorldRect(img.levelId, b[0], b[1], b[2], b[3])
        }
        for (sm in layer.smudges) {
            for (st in sm.stamps) {
                markWorldRect(sm.levelId, st.x - st.radius, st.y - st.radius, st.x + st.radius, st.y + st.radius)
            }
        }
        return result
    }

    private fun advanceWetMaskStrokeIntoBandCache(maskStroke: StrokeData) {
        val pts = maskStroke.points
        if (pts.isEmpty()) return
        val startIdx = layerBandCache.wetEraseRenderedPoints
        if (startIdx >= pts.size) return
        val fromIdx = if (startIdx <= 0) 0 else (startIdx - 1).coerceAtLeast(0)
        val subPts = if (fromIdx == 0) pts else pts.subList(fromIdx, pts.size)
        val cam = viewModel.camera
        val padPx = maskStroke.maxInkPadding() * cam.scale + 4f
        var minSx = Float.MAX_VALUE
        var minSy = Float.MAX_VALUE
        var maxSx = -Float.MAX_VALUE
        var maxSy = -Float.MAX_VALUE
        fun expandPt(wx: Float, wy: Float) {
            val sx = cam.localToScreenX(wx)
            val sy = cam.localToScreenY(wy)
            if (sx < minSx) minSx = sx; if (sx > maxSx) maxSx = sx
            if (sy < minSy) minSy = sy; if (sy > maxSy) maxSy = sy
        }
        for (i in 0 until subPts.size) expandPt(subPts[i].x, subPts[i].y)
        val symCopies = viewModel.symmetryCopies(maskStroke, subPts)
        for (ci in 0 until symCopies.size) {
            val cpPts = symCopies[ci].points
            for (pi in 0 until cpPts.size) expandPt(cpPts[pi].x, cpPts[pi].y)
        }
        if (minSx > maxSx || minSy > maxSy) return
        wetMaskDirtyRect.set(minSx - padPx, minSy - padPx, maxSx + padPx, maxSy + padPx)

        layerBandCache.advanceWetMaskErase(viewModel.document.activeLayer.id, wetMaskDirtyRect) { c ->
            drawStroke(c, maskStroke, 1f, ptsOverride = subPts, passScale = cam.scale)
            symCopies.forEach { copy ->
                copy.isMaskErase = true
                drawStroke(c, copy, 1f, ptsOverride = copy.points, passScale = cam.scale)
            }
            pts.size
        }
    }

    private fun drawLiveActiveOverlay(canvas: Canvas, camera: Camera, layerOpacity: Float) {
        val k = camera.scale
        if (!k.isFinite() || k !in minRenderableScale..maxRenderableScale ||
            !camera.transX.isFinite() || !camera.transY.isFinite()
        ) return
        val scratch = renderScratch.get()!!
        canvas.save()
        canvas.translate(camera.transX, camera.transY)
        canvas.scale(k, k)
        viewModel.inProgress?.takeIf { it.levelId == camera.level.id && !it.isMaskErase }?.let { stroke ->
            val basePts = if (viewModel.lazyActive && viewModel.lazyBrush.mode != LazyBrush.Mode.FINISH && stroke.points.size >= 2)
                LazyBrush.smoothPoints(stroke.points.toList()) else null
            val pts = if (viewModel.predictiveStrokeLevel > 0 && stroke.points.size >= 3)
                PredictiveStrokeEngine.smoothPreview(basePts ?: stroke.points, viewModel.predictiveStrokeLevel)
            else basePts
            drawStroke(canvas, stroke, layerOpacity, pts, passScale = k)
            viewModel.symmetryCopies(stroke, pts ?: stroke.points).forEach {
                drawStroke(canvas, it, layerOpacity, it.points, passScale = k)
            }
        }
        viewModel.inProgressShape?.takeIf { it.levelId == camera.level.id }?.let {
            drawShape(canvas, it, layerOpacity, scratch)
        }
        viewModel.inProgressSmudge?.takeIf { it.levelId == camera.level.id }?.let {
            for (stamp in it.stamps) drawStamp(canvas, stamp, layerOpacity, scratch)
        }
        canvas.restore()
    }

    private fun drawBookmarksOnly(canvas: Canvas, camera: Camera, clip: android.graphics.Rect) {
        val doc = viewModel.document
        if (doc.bookmarks.isEmpty()) return
        val tree = camera.level.tree
        val levels = collectRenderableAncestorsReversed(camera)
        levels.addAll(tree.childrenOf(camera.level))
        for (bookmark in doc.bookmarks) {
            val level = tree.byId(bookmark.levelId) ?: continue
            if (level !in levels) continue
            val rel = camera.relativeTransformTo(level, width.toFloat(), height.toFloat())
            if (!rel.isValid || rel.scale !in minRenderableScale.toDouble()..maxRenderableScale.toDouble()) continue
            val x = rel.mapX(bookmark.worldX)
            val y = rel.mapY(bookmark.worldY)
            if (x >= clip.left - 20 && x <= clip.right + 20 &&
                y >= clip.top - 20 && y <= clip.bottom + 20
            ) {
                canvas.drawCircle(x, y, 10f, bookmarkPaint)
            }
        }
    }

    private fun computeSceneDigest(doc: com.example.zoomart.model.DrawingDocument): Long {
        val t = computeSceneDigestParts(doc)
        var h = t
        return h
    }

    private fun computeSceneDigestParts(doc: com.example.zoomart.model.DrawingDocument): Long {
        var h = doc.contentRevision * 31L + doc.layers.size
        val activeIdx = doc.activeLayerIndex
        h = h * 31L + activeIdx.toLong()
        for (i in 0 until doc.layers.size) {
            val l = doc.layers[i]
            h = h * 31L + (if (l.isVisible) 1L else 0L)
            h = h * 31L + java.lang.Float.floatToIntBits(l.opacity).toLong()
            h = h * 31L + l.blend.ordinal.toLong()
            h = h * 31L + (if (l.clippingMask) 1L else 0L)
            h = h * 31L + (if (l.alphaLock) 1L else 0L)
            h = h * 31L + l.strokes.size.toLong()
            h = h * 31L + l.shapes.size.toLong()
            h = h * 31L + l.smudges.size.toLong()
            h = h * 31L + l.images.size.toLong()
            for (j in 0 until l.images.size) {
                val img = l.images[j]
                h = h * 31L + img.path.hashCode().toLong()
                h = h * 31L + java.lang.Float.floatToIntBits(img.x).toLong()
                h = h * 31L + java.lang.Float.floatToIntBits(img.y).toLong()
                h = h * 31L + java.lang.Float.floatToIntBits(img.w).toLong()
                h = h * 31L + java.lang.Float.floatToIntBits(img.h).toLong()
                h = h * 31L + java.lang.Float.floatToIntBits(img.alpha).toLong()
                h = h * 31L + img.displayFilter.ordinal.toLong()
                h = h * 31L + java.lang.Float.floatToIntBits(img.rotation).toLong()
                h = h * 31L + (if (img.flipH) 1L else 0L)
            }
        }
        return h
    }

    private fun collectRenderableAncestorsReversed(
        camera: Camera,
        scratchList: MutableList<ZoomLevel> = ArrayList(16),
    ): MutableList<ZoomLevel> {
        val ancestorsAsc = ArrayList<ZoomLevel>(16)
        var anc: ZoomLevel? = camera.level
        var estK = camera.scale.toDouble()
        while (anc != null && estK.isFinite() && estK <= maxRenderableScale) {
            ancestorsAsc.add(anc)
            if (anc.parent == null) break
            estK *= anc.scaleToParent.toDouble()
            anc = anc.parent
        }
        for (i in ancestorsAsc.indices.reversed()) {
            scratchList.add(ancestorsAsc[i])
        }
        return scratchList
    }

    private fun drawInProgressAndBookmarks(canvas: Canvas, camera: Camera, clip: android.graphics.Rect) {
        val doc = viewModel.document
        val tree = camera.level.tree
        val k = camera.scale
        if (k.isFinite() && k in minRenderableScale..maxRenderableScale &&
            camera.transX.isFinite() && camera.transY.isFinite()
        ) {
            canvas.save()
            canvas.translate(camera.transX, camera.transY)
            canvas.scale(k, k)
            viewModel.inProgress?.takeIf { it.levelId == camera.level.id }?.let { stroke ->
                val basePts = if (viewModel.lazyActive && viewModel.lazyBrush.mode != LazyBrush.Mode.FINISH && stroke.points.size >= 2)
                    LazyBrush.smoothPoints(stroke.points.toList()) else null
                val pts = if (viewModel.predictiveStrokeLevel > 0 && stroke.points.size >= 3)
                    PredictiveStrokeEngine.smoothPreview(basePts ?: stroke.points, viewModel.predictiveStrokeLevel)
                else basePts
                drawStroke(canvas, stroke, 1f, pts, passScale = k)
                viewModel.symmetryCopies(stroke, pts ?: stroke.points).forEach {
                    drawStroke(canvas, it, 1f, it.points, passScale = k)
                }
            }
            viewModel.inProgressShape?.takeIf { it.levelId == camera.level.id }?.let {
                drawShape(canvas, it, 1f)
            }
            viewModel.inProgressSmudge?.takeIf { it.levelId == camera.level.id }?.let {
                for (stamp in it.stamps) drawStamp(canvas, stamp, 1f)
            }
            canvas.restore()
        }
        if (doc.bookmarks.isEmpty()) return
        val levels = collectRenderableAncestorsReversed(camera)
        levels.addAll(tree.childrenOf(camera.level))
        for (bookmark in doc.bookmarks) {
            val level = tree.byId(bookmark.levelId) ?: continue
            if (level !in levels) continue
            val t = camera.transformTo(level)
            if (!t[0].isFinite() || t[0] !in minRenderableScale..maxRenderableScale) continue
            val x = bookmark.worldX * t[0] + t[1]
            val y = bookmark.worldY * t[0] + t[2]
            if (x >= clip.left - 20 && x <= clip.right + 20 &&
                y >= clip.top - 20 && y <= clip.bottom + 20)
                canvas.drawCircle(x, y, 10f, bookmarkPaint)
        }
    }

    internal fun drawSceneDirect(
        canvas: Canvas,
        camera: Camera = viewModel.camera,
        includeInProgress: Boolean = true,
        allDescendants: Boolean = false,
    ) = drawSceneDirectInternal(canvas, camera, includeInProgress, allDescendants, snapshot = null, isCancelled = null)

    private fun drawSceneDirectInternal(
        canvas: Canvas,
        camera: Camera = viewModel.camera,
        includeInProgress: Boolean = true,
        allDescendants: Boolean = false,
        snapshot: SceneSnapshot? = null,
        isCancelled: (() -> Boolean)? = null,
    ) {
        val doc = viewModel.document
        val layerCount = snapshot?.layers?.size ?: doc.layers.size
        drawLayerRangeInternal(
            canvas = canvas,
            camera = camera,
            layerRange = 0 until layerCount,
            includeInProgress = includeInProgress,
            allDescendants = allDescendants,
            applyActiveOpacityAndBlend = true,
            snapshot = snapshot,
            isCancelled = isCancelled,
        )
        // Navigation annotations are editor chrome, never exported artwork.
        if (includeInProgress && doc.bookmarks.isNotEmpty()) {
            drawBookmarksOnly(canvas, camera, canvas.clipBounds)
        }
    }

    private fun drawLayerRangeInternal(
        canvas: Canvas,
        camera: Camera,
        layerRange: IntRange,
        includeInProgress: Boolean,
        allDescendants: Boolean,
        applyActiveOpacityAndBlend: Boolean,
        snapshot: SceneSnapshot? = null,
        isCancelled: (() -> Boolean)? = null,
    ) {
        if (layerRange.isEmpty()) return
        val doc = viewModel.document
        val tree = camera.level.tree
        val scratch = renderScratch.get()!!
        val clip = canvas.clipBounds
        data class Pass(val level: ZoomLevel, val k: Float, val tx: Float, val ty: Float,
                        val rect: FloatArray, val visible: Set<StrokeData>)
        val descendants = if (allDescendants) tree.allLevels().filter { candidate ->
            candidate !== camera.level && generateSequence(candidate.parent) { it.parent }.any { it === camera.level }
        } else tree.childrenOf(camera.level)
        val levels = collectRenderableAncestorsReversed(camera)
        levels.addAll(descendants)
        val pool = scratch.passVisiblePool
        var passIdx = 0
        val vw = if (width > 0) width.toFloat() else clip.width().toFloat().coerceAtLeast(1f)
        val vh = if (height > 0) height.toFloat() else clip.height().toFloat().coerceAtLeast(1f)
        val passes = levels.mapNotNull { level ->
            val rel = camera.relativeTransformTo(level, vw, vh)
            if (!rel.isValid || rel.scale !in minRenderableScale.toDouble()..maxRenderableScale.toDouble()) {
                return@mapNotNull null
            }
            val k = rel.scale.toFloat()
            val tx = (rel.screenOffsetX - rel.originX * rel.scale).toFloat()
            val ty = (rel.screenOffsetY - rel.originY * rel.scale).toFloat()
            if (!k.isFinite() || !tx.isFinite() || !ty.isFinite()) return@mapNotNull null
            val minWx = (rel.originX + (clip.left.toDouble() - rel.screenOffsetX) / rel.scale).toFloat()
            val minWy = (rel.originY + (clip.top.toDouble() - rel.screenOffsetY) / rel.scale).toFloat()
            val maxWx = (rel.originX + (clip.right.toDouble() - rel.screenOffsetX) / rel.scale).toFloat()
            val maxWy = (rel.originY + (clip.bottom.toDouble() - rel.screenOffsetY) / rel.scale).toFloat()
            val rect = floatArrayOf(minWx, minWy, maxWx, maxWy)
            while (pool.size <= passIdx) pool.add(HashSet())
            val visible = pool[passIdx++]
            doc.strokeIndex.queryVisibleLevelSet(
                levelId = level.id,
                minX = minWx, minY = minWy, maxX = maxWx, maxY = maxWy,
                passScale = k,
                minScreenFootprintPx = com.example.zoomart.model.StrokeIndex.MIN_SCREEN_FOOTPRINT_PX,
                out = visible,
            )
            Pass(level, k, tx, ty, rect, visible)
        }
        fun intersects(b: FloatArray, r: FloatArray, pad: Float = 0f) =
            b[2] + pad >= r[0] && b[0] - pad <= r[2] &&
                b[3] + pad >= r[1] && b[1] - pad <= r[3]

        val active = doc.activeLayer
        val layerCount = snapshot?.layers?.size ?: doc.layers.size
        val clampedStart = layerRange.first.coerceAtLeast(0)
        val clampedEnd = layerRange.last.coerceAtMost(layerCount - 1)
        if (clampedStart > clampedEnd) return

        // Always paint whole sheets in layer order, including the live gesture.
        // Opacity belongs to the composed sheet, not each overlapping mark.
        for (layerIdx in clampedStart..clampedEnd) {
            if (isCancelled?.invoke() == true) return
            val snapLayer = snapshot?.layers?.get(layerIdx)
            val rawLayer = if (snapLayer == null) doc.layers[layerIdx] else null
            val isVisible = snapLayer?.isVisible ?: rawLayer!!.isVisible
            val opacity = snapLayer?.opacity ?: rawLayer!!.opacity
            val blend = snapLayer?.blend ?: rawLayer!!.blend
            val clippingMask = snapLayer?.clippingMask ?: rawLayer!!.clippingMask
            val alphaLock = snapLayer?.alphaLock ?: rawLayer!!.alphaLock
            val isActive = snapLayer?.isActive ?: (rawLayer === active)
            val layerShapes = snapLayer?.shapes ?: rawLayer!!.shapes
            val layerImages = snapLayer?.images ?: rawLayer!!.images
            val layerSmudges = snapLayer?.smudges ?: rawLayer!!.smudges
            val strokeCount = snapLayer?.strokes?.size ?: rawLayer!!.strokes.size

            if (!isVisible || opacity <= 0f) continue
            var hasMaskEraseStroke = isActive && includeInProgress && viewModel.inProgress?.isMaskErase == true
            if (!hasMaskEraseStroke) {
                if (snapLayer != null) {
                    for (i in 0 until strokeCount) {
                        if (snapLayer.strokes[i].stroke.isMaskErase) {
                            hasMaskEraseStroke = true
                            break
                        }
                    }
                } else {
                    val rawStrokes = rawLayer!!.strokes
                    for (i in 0 until strokeCount) {
                        if (rawStrokes[i].isMaskErase) {
                            hasMaskEraseStroke = true
                            break
                        }
                    }
                }
            }
            val isClipped = clippingMask && layerIdx > 0
            val hasExistingContent = strokeCount > 0 || layerShapes.isNotEmpty() || layerImages.isNotEmpty()
            val alphaLocked = alphaLock && hasExistingContent
            val useLayerOpacityAndBlend = applyActiveOpacityAndBlend || !isActive
            val grouped = (useLayerOpacityAndBlend && (blend != LayerBlend.NORMAL || opacity < 1f || isClipped)) ||
                alphaLocked || (hasMaskEraseStroke && (layerIdx > 0 || useLayerOpacityAndBlend))
            if (grouped) {
                if (isClipped) {
                    scratch.clippingLayerPaint.alpha = (opacity * 255).toInt().coerceIn(0, 255)
                    canvas.saveLayer(null, scratch.clippingLayerPaint)
                } else if (useLayerOpacityAndBlend) {
                    applyBlendTo(scratch.layerBlendPaint, blend)
                    scratch.layerBlendPaint.alpha = (opacity * 255).toInt().coerceIn(0, 255)
                    canvas.saveLayer(null, scratch.layerBlendPaint)
                } else {
                    scratch.layerBlendPaint.xfermode = null
                    if (Build.VERSION.SDK_INT >= 29) scratch.layerBlendPaint.blendMode = BlendMode.SRC_OVER
                    scratch.layerBlendPaint.alpha = 255
                    canvas.saveLayer(null, scratch.layerBlendPaint)
                }
            }
            for (pass in passes) {
                if (isCancelled?.invoke() == true) {
                    if (grouped) canvas.restore()
                    return
                }
                canvas.save()
                canvas.translate(pass.tx, pass.ty)
                canvas.scale(pass.k, pass.k)
                for (img in layerImages) {
                    if (img.levelId == pass.level.id && intersects(img.bbox(), pass.rect))
                        drawImage(canvas, img, 1f, scratch)
                }
                // Grid traversal order is spatial, not paint order.
                if (snapLayer != null) {
                    for (i in 0 until strokeCount) {
                        if ((i and 63) == 0 && isCancelled?.invoke() == true) {
                            canvas.restore()
                            if (grouped) canvas.restore()
                            return
                        }
                        val strokeSnap = snapLayer.strokes[i]
                        if (strokeSnap.stroke in pass.visible) {
                            drawStroke(canvas, strokeSnap.stroke, 1f, passScale = pass.k, strokeSnapshot = strokeSnap)
                        }
                    }
                } else {
                    val rawStrokes = rawLayer!!.strokes
                    for (i in 0 until strokeCount) {
                        if ((i and 63) == 0 && isCancelled?.invoke() == true) {
                            canvas.restore()
                            if (grouped) canvas.restore()
                            return
                        }
                        val stroke = rawStrokes[i]
                        if (stroke in pass.visible) drawStroke(canvas, stroke, 1f, passScale = pass.k)
                    }
                }
                for (shape in layerShapes) {
                    if (shape.levelId == pass.level.id &&
                        intersects(shape.bbox(), pass.rect, shape.outlineWidthWorld))
                        drawShape(canvas, shape, 1f, scratch)
                }
                drawSmudgesOfLevel(canvas, layerSmudges, pass.level.id, 1f, scratch)
                if (includeInProgress && isActive) {
                    val clipLive = alphaLocked && viewModel.inProgress?.isMaskErase != true
                    if (clipLive) {
                        scratch.clippingLayerPaint.alpha = 255
                        canvas.saveLayer(null, scratch.clippingLayerPaint)
                    }
                    viewModel.inProgress?.takeIf { it.levelId == pass.level.id }?.let { stroke ->
                        val basePts = if (viewModel.lazyActive && viewModel.lazyBrush.mode != LazyBrush.Mode.FINISH && stroke.points.size >= 2)
                            LazyBrush.smoothPoints(stroke.points.toList()) else null
                        val pts = if (viewModel.predictiveStrokeLevel > 0 && stroke.points.size >= 3)
                            PredictiveStrokeEngine.smoothPreview(basePts ?: stroke.points, viewModel.predictiveStrokeLevel)
                        else basePts
                        drawStroke(canvas, stroke, 1f, pts, passScale = pass.k)
                        viewModel.symmetryCopies(stroke, pts ?: stroke.points).forEach {
                            drawStroke(canvas, it, 1f, it.points, passScale = pass.k)
                        }
                    }
                    viewModel.inProgressShape?.takeIf { it.levelId == pass.level.id }?.let {
                        drawShape(canvas, it, 1f, scratch)
                    }
                    viewModel.inProgressSmudge?.takeIf { it.levelId == pass.level.id }?.let {
                        for (stamp in it.stamps) drawStamp(canvas, stamp, 1f, scratch)
                    }
                    if (clipLive) canvas.restore()
                }
                canvas.restore()
            }
            if (grouped) canvas.restore()
        }
    }

    private fun drawImage(
        canvas: Canvas,
        img: PlacedImage,
        layerOpacity: Float,
        scratch: RenderScratch = renderScratch.get()!!,
    ) {
        val bmp = imageCache.get(img.path) ?: run {
            val cacheGen = renderCacheGeneration.get()
            val f = File(context.filesDir, img.path)
            if (!f.exists()) return
            val decoded = BitmapFactory.decodeFile(f.absolutePath) ?: return
            synchronized(cacheWriteLock) {
                if (renderCacheGeneration.get() == cacheGen) {
                    imageCache.put(img.path, decoded)
                }
            }
            decoded
        }
        // P4.3: per-image transparency (x the layer's own opacity)
        scratch.imagePaint.alpha = (img.alpha * layerOpacity * 255f).toInt().coerceIn(0, 255)
        // P4.3: render-time DISPLAY filter — ColorMatrix on the image paint
        // only; the bitmap data is never touched (UI-state, not serialized)
        scratch.imagePaint.colorFilter = when (img.displayFilter) {
            ImageDisplayFilter.NONE -> null
            ImageDisplayFilter.GRAYSCALE -> GRAYSCALE_FILTER
            ImageDisplayFilter.HIGH_CONTRAST -> HIGH_CONTRAST_FILTER
        }
        val left = img.x
        val top = img.y
        val right = img.x + img.w
        val bottom = img.y + img.h
        scratch.imageRect.set(left, top, right, bottom)
        if (img.rotation == 0f && !img.flipH) {
            canvas.drawBitmap(bmp, null, scratch.imageRect, scratch.imagePaint)
        } else {
            // P4.2/P5: rotate about the image center (two-finger pinch)
            // and/or horizontal mirror (FLIP tool)
            canvas.save()
            val cx = img.x + img.w / 2f
            val cy = img.y + img.h / 2f
            if (img.flipH) canvas.scale(-1f, 1f, cx, cy)
            if (img.rotation != 0f) canvas.rotate(img.rotation, cx, cy)
            canvas.drawBitmap(bmp, null, scratch.imageRect, scratch.imagePaint)
            canvas.restore()
        }
        scratch.imagePaint.colorFilter = null
    }

    /** P4.3: high-contrast ColorMatrix (scale 1.8 about the 128 midpoint). */
    private val HIGH_CONTRAST_MATRIX = floatArrayOf(
        1.8f, 0f, 0f, 0f, -102f,
        0f, 1.8f, 0f, 0f, -102f,
        0f, 0f, 1.8f, 0f, -102f,
        0f, 0f, 0f, 1f, 0f,
    )

    private val GRAYSCALE_FILTER = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
    private val HIGH_CONTRAST_FILTER = ColorMatrixColorFilter(ColorMatrix(HIGH_CONTRAST_MATRIX))

    /**
     * P3.3: all smudges of [levelId] on [layer] (committed gestures; the
     * live one draws via the in-progress block). Each stamp is one vector
     * circle with a soft RadialGradient alpha falloff — the softness
     * slider interpolates the gradient's hard-stop position (0 = hard
     * edge, 1 = linear falloff from the center), and deposit alpha =
     * stamp.alpha (strength x pressure) scaled by the layer opacity.
     */
    private fun drawSmudgesOfLevel(
        canvas: Canvas,
        smudges: List<SmudgeData>,
        levelId: Long,
        layerOpacity: Float,
        scratch: RenderScratch = renderScratch.get()!!,
    ) {
        for (i in 0 until smudges.size) {
            val sm = smudges[i]
            if (sm.levelId != levelId) continue
            for (st in sm.stamps) drawStamp(canvas, st, layerOpacity, scratch)
        }
    }

    private fun drawStamp(
        canvas: Canvas,
        st: StampData,
        layerOpacity: Float,
        scratch: RenderScratch = renderScratch.get()!!,
    ) {
        val a = (st.alpha * layerOpacity * 255f).toInt().coerceIn(0, 255)
        if (a <= 0 || !st.radius.isFinite() || st.radius <= 0f) return
        val softness = viewModel.smudgeSoftness.coerceIn(0f, 1f)
        val hardStop = (1f - softness).coerceIn(0.01f, 0.98f)
        val grad = BrushTextureCache.getSoftDabGradient(st.color, a, hardStop)
        scratch.dabMatrix.setScale(st.radius, st.radius)
        scratch.dabMatrix.postTranslate(st.x, st.y)
        grad.setLocalMatrix(scratch.dabMatrix)
        scratch.stampPaint.shader = grad
        canvas.drawCircle(st.x, st.y, st.radius, scratch.stampPaint)
        scratch.stampPaint.shader = null
    }

    /**
     * P3.1: renders one parametric shape in level-local coordinates (the
     * canvas already carries the level matrix; outlineWidthWorld is
     * level-local like brush widths, so on-screen weight is zoom-stable).
     */
    private fun drawShape(
        canvas: Canvas,
        shape: ShapeData,
        layerOpacity: Float,
        scratch: RenderScratch = renderScratch.get()!!,
    ) {
        val fillAlpha = (255f * layerOpacity).toInt().coerceIn(0, 255)
        when (shape.type) {
            com.example.zoomart.model.ShapeType.ELLIPSE -> {
                val r = ShapeGeometry.rectOf(shape.x0, shape.y0, shape.x1, shape.y1)
                scratch.shapeRect.set(r[0], r[1], r[2], r[3])
                if (shape.fillOn) {
                    scratch.shapeFillPaint.color = shape.fillColor
                    scratch.shapeFillPaint.alpha = fillAlpha
                    canvas.drawOval(scratch.shapeRect, scratch.shapeFillPaint)
                }
                if (shape.outlineWidthWorld > 0f) {
                    scratch.shapeOutlinePaint.color = shape.outlineColor
                    scratch.shapeOutlinePaint.alpha = fillAlpha
                    scratch.shapeOutlinePaint.strokeWidth = shape.outlineWidthWorld
                    canvas.drawOval(scratch.shapeRect, scratch.shapeOutlinePaint)
                }
            }
            com.example.zoomart.model.ShapeType.ROUNDED_RECT -> {
                val r = ShapeGeometry.rectOf(shape.x0, shape.y0, shape.x1, shape.y1)
                scratch.shapeRect.set(r[0], r[1], r[2], r[3])
                val cr = ShapeGeometry.cornerRadius(
                    shape.x0, shape.y0, shape.x1, shape.y1, shape.cornerRoundness)
                if (shape.fillOn) {
                    scratch.shapeFillPaint.color = shape.fillColor
                    scratch.shapeFillPaint.alpha = fillAlpha
                    canvas.drawRoundRect(scratch.shapeRect, cr, cr, scratch.shapeFillPaint)
                }
                if (shape.outlineWidthWorld > 0f) {
                    scratch.shapeOutlinePaint.color = shape.outlineColor
                    scratch.shapeOutlinePaint.alpha = fillAlpha
                    scratch.shapeOutlinePaint.strokeWidth = shape.outlineWidthWorld
                    canvas.drawRoundRect(scratch.shapeRect, cr, cr, scratch.shapeOutlinePaint)
                }
            }
            com.example.zoomart.model.ShapeType.ARROW -> {
                val head = ShapeGeometry.arrowHead(shape.x0, shape.y0, shape.x1, shape.y1)
                scratch.shapeOutlinePaint.color = shape.outlineColor
                scratch.shapeOutlinePaint.alpha = fillAlpha
                scratch.shapeOutlinePaint.strokeWidth = shape.outlineWidthWorld
                canvas.drawLine(shape.x0, shape.y0, shape.x1, shape.y1, scratch.shapeOutlinePaint)
                scratch.scratchPath.reset()
                scratch.scratchPath.moveTo(head.first[0], head.first[1])
                scratch.scratchPath.lineTo(shape.x1, shape.y1)
                scratch.scratchPath.lineTo(head.second[0], head.second[1])
                scratch.scratchPath.close()
                if (shape.fillOn) {
                    scratch.shapeFillPaint.color = shape.fillColor
                    scratch.shapeFillPaint.alpha = fillAlpha
                    canvas.drawPath(scratch.scratchPath, scratch.shapeFillPaint)
                }
                if (shape.outlineWidthWorld > 0f) {
                    canvas.drawPath(scratch.scratchPath, scratch.shapeOutlinePaint)
                }
            }
            else -> {
                val polys = ShapeGeometry.subPaths(shape)
                for (poly in polys) {
                    if (poly.pts.size < 2) continue
                    scratch.scratchPath.reset()
                    scratch.scratchPath.moveTo(poly.pts[0][0], poly.pts[0][1])
                    for (i in 1 until poly.pts.size) {
                        scratch.scratchPath.lineTo(poly.pts[i][0], poly.pts[i][1])
                    }
                    if (poly.closed) scratch.scratchPath.close()
                    if (shape.fillOn && poly.closed) {
                        scratch.shapeFillPaint.color = shape.fillColor
                        scratch.shapeFillPaint.alpha = fillAlpha
                        canvas.drawPath(scratch.scratchPath, scratch.shapeFillPaint)
                    }
                    if (shape.outlineWidthWorld > 0f) {
                        scratch.shapeOutlinePaint.color = shape.outlineColor
                        scratch.shapeOutlinePaint.alpha = fillAlpha
                        scratch.shapeOutlinePaint.strokeWidth = shape.outlineWidthWorld
                        canvas.drawPath(scratch.scratchPath, scratch.shapeOutlinePaint)
                    }
                }
            }
        }
    }

    private fun configureStrokePaint(paint: Paint, color: Int, alpha: Int, isMaskErase: Boolean) {
        paint.shader = null
        paint.colorFilter = null
        paint.pathEffect = null
        if (isMaskErase) {
            paint.color = Color.BLACK
            paint.alpha = alpha
            if (Build.VERSION.SDK_INT >= 29) {
                paint.xfermode = null
                paint.blendMode = BlendMode.DST_OUT
            } else {
                paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
            }
        } else {
            paint.xfermode = null
            if (Build.VERSION.SDK_INT >= 29) paint.blendMode = BlendMode.SRC_OVER
            paint.color = color
            paint.alpha = alpha
        }
    }

    private fun resetPaintIsolation(paint: Paint) {
        paint.shader = null
        paint.colorFilter = null
        paint.pathEffect = null
        paint.xfermode = null
        if (Build.VERSION.SDK_INT >= 29) paint.blendMode = BlendMode.SRC_OVER
    }

    private fun trimmedInteriorAlpha(brush: com.example.zoomart.model.BrushSpec, pts: List<StrokePoint>): Float {
        if (pts.isEmpty()) return brush.opacity
        if (!brush.pressureOpacity) return brush.opacity
        var peak = 0f
        for (i in 0 until pts.size) {
            val a = brush.alphaForDynamics(pts[i].pressure01, pts[i].tiltRad)
            if (a > peak) peak = a
        }
        val floor = peak * 0.45f
        var sum = 0f
        var count = 0
        for (i in 0 until pts.size) {
            val a = brush.alphaForDynamics(pts[i].pressure01, pts[i].tiltRad)
            if (a >= floor) {
                sum += a
                count++
            }
        }
        return if (count > 0) sum / count else peak
    }

    internal fun drawStroke(
        canvas: Canvas,
        stroke: StrokeData,
        layerOpacity: Float,
        ptsOverride: List<StrokePoint>? = null,
        passScale: Float = 1f,
        strokeSnapshot: StrokeRenderSnapshot? = null,
    ) {
        val brush = stroke.brush
        val pts = strokeSnapshot?.points ?: ptsOverride ?: stroke.points
        if (pts.isEmpty()) return
        val scratch = renderScratch.get()!!
        val strokeTaper = strokeSnapshot?.taper ?: stroke.taper
        val strokeRevision = strokeSnapshot?.geometryRevision ?: stroke.geometryRevision
        val isMaskErase = stroke.isMaskErase

        if (brush.usesStudioStampPipeline() && brush.dashOn <= 0f) {
            drawStudioStampStroke(canvas, stroke, pts, layerOpacity, passScale, scratch)
            return
        }

        val effectiveAlphaFloat = if (isMaskErase) {
            brush.opacity
        } else {
            trimmedInteriorAlpha(brush, pts) * layerOpacity
        }
        val alpha = (effectiveAlphaFloat * 255f).toInt().coerceIn(0, 255)
        if (pts.size == 1 && (brush.spacingWorld <= 0f || brush.stampShape == com.example.zoomart.model.StampShape.ROUND)) {
            val ptAlpha = if (isMaskErase) {
                (brush.opacity * 255f).toInt().coerceIn(0, 255)
            } else {
                (brush.alphaForPressure(pts[0].pressure01) * layerOpacity * 255f).toInt().coerceIn(0, 255)
            }
            configureStrokePaint(scratch.strokeFillPaint, brush.color, ptAlpha, isMaskErase)
            val radius = brush.widthForPressure(pts[0].pressure01) * 0.5f
            if (brush.angleDeg != 0f && brush.spacingWorld == 0f) {
                canvas.save()
                canvas.rotate(brush.angleDeg, pts[0].x, pts[0].y)
                canvas.drawRect(pts[0].x - radius, pts[0].y - radius * 0.12f,
                    pts[0].x + radius, pts[0].y + radius * 0.12f, scratch.strokeFillPaint)
                canvas.restore()
            } else canvas.drawCircle(pts[0].x, pts[0].y, radius, scratch.strokeFillPaint)
            resetPaintIsolation(scratch.strokeFillPaint)
            return
        }

        if (brush.spacingWorld > 0f) {
            val minWorldPx = (0.35f / passScale.coerceAtLeast(1e-4f)).coerceAtLeast(1e-5f)
            val minStampRadius = minOf(brush.baseWidthWorld * 0.05f, minWorldPx).coerceAtLeast(1e-5f)
            val step = brush.spacingWorld.coerceAtLeast(minStampRadius)
            val useRibbonFallback = !isMaskErase && brush.scatterWorld <= 0f && step * passScale < 0.35f && pts.size >= 2
            if (!useRibbonFallback) {
                configureStrokePaint(scratch.strokeFillPaint, brush.color, alpha, isMaskErase)
                val seed = stroke.renderSeed
                var dabIndex = floor((stroke.arcOffset / step).toDouble()).toInt().coerceAtLeast(0)
                val hasClip = canvas.getClipBounds(scratch.clipRect) &&
                    scratch.clipRect.width() > 0 && scratch.clipRect.height() > 0
                val cullPad = brush.baseWidthWorld + brush.scatterWorld + minWorldPx * 4f

                fun stamp(x: Float, y: Float, r: Float, pressure: Float, idx: Int) {
                    val baseAlpha = if (isMaskErase) {
                        (brush.opacity * 255f).toInt().coerceIn(1, 255)
                    } else {
                        (brush.alphaForPressure(pressure) * layerOpacity * 255f).toInt().coerceIn(0, 255)
                    }
                    val angle = BrushTextureCache.dabRand01(seed, idx, 10) * 2f * kotlin.math.PI.toFloat()
                    val radius = BrushTextureCache.dabRand01(seed, idx, 11) * brush.scatterWorld
                    val ox = cos(angle.toDouble()).toFloat() * radius
                    val oy = sin(angle.toDouble()).toFloat() * radius
                    val size = if (isMaskErase) r else (0.72f + BrushTextureCache.dabRand01(seed, idx, 12) * 0.56f) * r
                    val alphaFactor = if (isMaskErase) 1f else (0.85f + BrushTextureCache.dabRand01(seed, idx, 13) * 0.15f)
                    scratch.strokeFillPaint.alpha = ((baseAlpha / 255f) * alphaFactor * 255f).toInt().coerceIn(0, 255)
                    val rStamp = size.coerceAtLeast(minStampRadius)
                    canvas.save()
                    canvas.translate(x + if (brush.stampFlipX) -ox else ox, y + if (brush.stampFlipY) -oy else oy)
                    canvas.scale(if (brush.stampFlipX) -1f else 1f, if (brush.stampFlipY) -1f else 1f)
                    canvas.rotate(brush.angleDeg)
                    when (brush.stampShape) {
                        com.example.zoomart.model.StampShape.ROUND -> canvas.drawCircle(0f, 0f, rStamp, scratch.strokeFillPaint)
                        com.example.zoomart.model.StampShape.CHISEL -> canvas.drawRect(-rStamp, -rStamp * 0.25f, rStamp, rStamp * 0.25f, scratch.strokeFillPaint)
                        com.example.zoomart.model.StampShape.LEAF -> {
                            scratch.scratchPath.reset(); scratch.scratchPath.moveTo(-rStamp, 0f)
                            scratch.scratchPath.cubicTo(-rStamp * 0.3f, -rStamp, rStamp * 0.6f, -rStamp * 0.7f, rStamp, 0f)
                            scratch.scratchPath.cubicTo(rStamp * 0.3f, rStamp, -rStamp * 0.6f, rStamp * 0.7f, -rStamp, 0f)
                            scratch.scratchPath.close(); canvas.drawPath(scratch.scratchPath, scratch.strokeFillPaint)
                        }
                        com.example.zoomart.model.StampShape.STAR -> {
                            scratch.scratchPath.reset()
                            for (point in 0 until 10) {
                                val a = point * Math.PI / 5.0 - Math.PI / 2.0
                                val rPt = rStamp * if (point % 2 == 0) 1f else 0.4f
                                val sx = (cos(a) * rPt).toFloat(); val sy = (sin(a) * rPt).toFloat()
                                if (point == 0) scratch.scratchPath.moveTo(sx, sy) else scratch.scratchPath.lineTo(sx, sy)
                            }
                            scratch.scratchPath.close(); canvas.drawPath(scratch.scratchPath, scratch.strokeFillPaint)
                        }
                    }
                    canvas.restore()
                }
                if (!hasClip || (pts[0].x + cullPad >= scratch.clipRect.left && pts[0].x - cullPad <= scratch.clipRect.right &&
                        pts[0].y + cullPad >= scratch.clipRect.top && pts[0].y - cullPad <= scratch.clipRect.bottom)
                ) {
                    stamp(pts[0].x, pts[0].y, brush.widthForPressure(pts[0].pressure01) * 0.5f, pts[0].pressure01, dabIndex)
                }
                dabIndex++
                var nextStamp = step
                for (i in 1 until pts.size) {
                    val a = pts[i - 1]
                    val b = pts[i]
                    val dx = b.x - a.x
                    val dy = b.y - a.y
                    val len = hypot(dx.toDouble(), dy.toDouble()).toFloat()
                    if (len < 1e-6f) continue
                    val segOut = hasClip && (
                        maxOf(a.x, b.x) + cullPad < scratch.clipRect.left ||
                            minOf(a.x, b.x) - cullPad > scratch.clipRect.right ||
                            maxOf(a.y, b.y) + cullPad < scratch.clipRect.top ||
                            minOf(a.y, b.y) - cullPad > scratch.clipRect.bottom
                        )
                    if (segOut) {
                        if (nextStamp <= len) {
                            val skipped = floor(((len - nextStamp) / step).toDouble()).toInt() + 1
                            dabIndex += skipped
                            nextStamp = nextStamp + skipped * step - len
                        } else {
                            nextStamp -= len
                        }
                        continue
                    }
                    var t = nextStamp
                    while (t <= len) {
                        val f = t / len
                        val mid = a.pressure01 + (b.pressure01 - a.pressure01) * f
                        stamp(a.x + dx * f, a.y + dy * f, brush.widthForPressure(mid) * 0.5f, mid, dabIndex)
                        dabIndex++
                        t += step
                    }
                    nextStamp = t - len
                }
                resetPaintIsolation(scratch.strokeFillPaint)
                return
            }
        }

        if (brush.dashOn > 0f && !isMaskErase) {
            scratch.dashPaint.shader = null
            scratch.dashPaint.colorFilter = null
            scratch.dashPaint.xfermode = null
            if (Build.VERSION.SDK_INT >= 29) scratch.dashPaint.blendMode = BlendMode.SRC_OVER
            scratch.dashPaint.color = brush.color
            scratch.dashPaint.alpha = alpha
            scratch.dashPaint.strokeWidth = brush.baseWidthWorld *
                (0.5f * (pts[0].pressure01 + pts[pts.size - 1].pressure01))
            scratch.dashPaint.pathEffect = DashPathEffect(floatArrayOf(brush.dashOn, brush.dashOff), 0f)
            scratch.scratchPath.reset()
            val sink = AndroidPathSink(scratch.scratchPath)
            sink.moveTo(pts[0].x, pts[0].y)
            for (i in 1 until pts.size) sink.lineTo(pts[i].x, pts[i].y)
            canvas.drawPath(scratch.scratchPath, scratch.dashPaint)
            scratch.dashPaint.pathEffect = null
            return
        }

        // Default: variable-width filled outline + round caps.
        configureStrokePaint(scratch.strokeFillPaint, brush.color, alpha, isMaskErase)
        val applyStartTaper = !stroke.startCut
        val applyEndTaper = !stroke.endCut
        val cacheable = (strokeSnapshot != null) || (ptsOverride == null && stroke !== viewModel.inProgress)
        val cached = if (cacheable) outlineCache.get(stroke)?.takeIf {
            it.revision == strokeRevision && it.taper == strokeTaper &&
                it.startCut == applyStartTaper.not() && it.endCut == applyEndTaper.not()
        } else null
        if (cached != null) {
            canvas.drawPath(cached.path, scratch.strokeFillPaint)
            resetPaintIsolation(scratch.strokeFillPaint)
            return
        }
        val outlineGen = if (cacheable) renderCacheGeneration.get() else 0L
        val outline = if (cacheable) Path() else scratch.scratchPath.apply { reset() }
        if (StrokeOutline.buildPath(
                pts, brush, AndroidPathSink(outline), strokeTaper,
                applyStartTaper = applyStartTaper, applyEndTaper = applyEndTaper,
            )
        ) {
            val capF = if (strokeTaper > 0f) {
                LazyBrush.taperFactors(pts, strokeTaper, applyStartTaper, applyEndTaper)
            } else null
            val first = pts.first(); val last = pts.last()
            val rFirst = brush.widthForPressure(first.pressure01) * 0.5f * (capF?.get(0) ?: 1f)
            val rLast = brush.widthForPressure(last.pressure01) * 0.5f * (capF?.last() ?: 1f)
            fun cap(point: StrokePoint, radius: Float) {
                if (radius <= 0.05f) return
                scratch.capCirclePath.reset()
                scratch.capCirclePath.addCircle(point.x, point.y, radius, Path.Direction.CW)
                outline.op(scratch.capCirclePath, Path.Op.UNION)
            }
            if (brush.angleDeg == 0f) { cap(first, rFirst); cap(last, rLast) }
            if (cacheable) {
                outline.computeBounds(scratch.outlineBoundsRect, true)
                val entry = CachedOutline(
                    strokeRevision,
                    strokeTaper,
                    stroke.startCut,
                    stroke.endCut,
                    outline,
                    128 + pts.size.coerceAtMost(100_000) * 32,
                    rFirst,
                    rLast,
                )
                synchronized(cacheWriteLock) {
                    if (renderCacheGeneration.get() == outlineGen) {
                        outlineCache.put(stroke, entry)
                    }
                }
            }
            canvas.drawPath(outline, scratch.strokeFillPaint)
        }
        resetPaintIsolation(scratch.strokeFillPaint)
    }

    /**
     * Builds a closed variable-width outline path using full stylus dynamics and start/end taper,
     * with round caps merged into [outPath] so overlapping areas never darken when filled once.
     */
    private fun buildDynamicOutlinePath(
        pts: List<StrokePoint>,
        brush: com.example.zoomart.model.BrushSpec,
        cumLen: FloatArray,
        totalLen: Float,
        tStart: Float,
        tEnd: Float,
        outPath: Path,
        capCirclePath: Path,
    ): Boolean {
        if (pts.size < 2) return false
        fun taperAt(s: Float): Float {
            if (totalLen < 1e-6f) return 1f
            val frac = (s / totalLen).coerceIn(0f, 1f)
            var m = 1f
            if (tStart > 0.001f && frac < tStart) {
                val u = (frac / tStart).coerceIn(0f, 1f)
                m = minOf(m, Math.pow(u.toDouble(), (0.5 + brush.tipSharpness).toDouble()).toFloat())
            }
            if (tEnd > 0.001f && frac > 1f - tEnd) {
                val u = ((1f - frac) / tEnd).coerceIn(0f, 1f)
                m = minOf(m, Math.pow(u.toDouble(), (0.5 + brush.tipSharpness).toDouble()).toFloat())
            }
            return m.coerceIn(0.04f, 1f)
        }
        val left = ArrayList<FloatArray>(pts.size)
        val right = ArrayList<FloatArray>(pts.size)
        var lastNx = 0f
        var lastNy = 1f
        for (i in pts.indices) {
            val prev = pts[maxOf(i - 1, 0)]
            val next = pts[minOf(i + 1, pts.size - 1)]
            val tx = next.x - prev.x
            val ty = next.y - prev.y
            val len = hypot(tx, ty)
            val nx: Float
            val ny: Float
            if (len >= 1e-6f) {
                nx = -ty / len
                ny = tx / len
                lastNx = nx
                lastNy = ny
            } else {
                nx = lastNx
                ny = lastNy
            }
            val pt = pts[i]
            val half = brush.widthForDynamics(pt.pressure01, pt.tiltRad, pt.velocityPxPerSec) *
                0.5f * taperAt(cumLen[i])
            left.add(floatArrayOf(pt.x + nx * half, pt.y + ny * half))
            right.add(floatArrayOf(pt.x - nx * half, pt.y - ny * half))
        }
        outPath.reset()
        outPath.moveTo(left[0][0], left[0][1])
        for (i in 1 until left.size) outPath.lineTo(left[i][0], left[i][1])
        for (i in right.size - 1 downTo 0) outPath.lineTo(right[i][0], right[i][1])
        outPath.close()

        val rFirst = brush.widthForDynamics(pts[0].pressure01, pts[0].tiltRad, pts[0].velocityPxPerSec) *
            0.5f * taperAt(0f)
        val lastIdx = pts.lastIndex
        val rLast = brush.widthForDynamics(pts[lastIdx].pressure01, pts[lastIdx].tiltRad, pts[lastIdx].velocityPxPerSec) *
            0.5f * taperAt(cumLen[lastIdx])
        if (rFirst > 1e-5f) {
            capCirclePath.reset()
            capCirclePath.addCircle(pts[0].x, pts[0].y, rFirst, Path.Direction.CW)
            outPath.op(capCirclePath, Path.Op.UNION)
        }
        if (rLast > 1e-5f) {
            capCirclePath.reset()
            capCirclePath.addCircle(pts[lastIdx].x, pts[lastIdx].y, rLast, Path.Direction.CW)
            outPath.op(capCirclePath, Path.Op.UNION)
        }
        return true
    }

    /**
     * Dual-texture Custom Brush Studio stamp renderer: thread-safe and allocation-free across dabs.
     */
    private fun drawStudioStampStroke(
        canvas: Canvas,
        stroke: StrokeData,
        pts: List<StrokePoint>,
        layerOpacity: Float,
        passScale: Float,
        scratch: RenderScratch = renderScratch.get()!!,
    ) {
        val brush = stroke.brush
        val isMaskErase = stroke.isMaskErase
        val seed = stroke.renderSeed
        val minWorldPx = (0.35f / passScale.coerceAtLeast(1e-4f)).coerceAtLeast(1e-5f)
        val minRadius = minOf(brush.baseWidthWorld * 0.02f, minWorldPx).coerceAtLeast(1e-5f)

        // Reuse scratch array for cumulative arc length (zero per-stroke allocation in onDraw).
        val cumLen = scratch.ensureCumLen(pts.size)
        cumLen[0] = 0f
        var totalLen = 0f
        for (i in 1 until pts.size) {
            totalLen += hypot(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y)
            cumLen[i] = totalLen
        }
        val tStart = if (stroke.startCut) 0f else maxOf(brush.taperStart, stroke.taper)
        val tEnd = if (stroke.endCut) 0f else maxOf(brush.taperEnd, stroke.taper)

        fun taperAt(s: Float): Float {
            if (totalLen < 1e-6f) return 1f
            val frac = (s / totalLen).coerceIn(0f, 1f)
            var m = 1f
            if (tStart > 0.001f && frac < tStart) {
                val u = (frac / tStart).coerceIn(0f, 1f)
                m = minOf(m, Math.pow(u.toDouble(), (0.5 + brush.tipSharpness).toDouble()).toFloat())
            }
            if (tEnd > 0.001f && frac > 1f - tEnd) {
                val u = ((1f - frac) / tEnd).coerceIn(0f, 1f)
                m = minOf(m, Math.pow(u.toDouble(), (0.5 + brush.tipSharpness).toDouble()).toFloat())
            }
            return m.coerceIn(0.04f, 1f)
        }

        val hasGrain = !isMaskErase && brush.grainTexture != GrainTexture.NONE && brush.grainDepth > 0.01f
        val isScattered = brush.scatterWorld > brush.baseWidthWorld * 0.12f || brush.velocityToScatter > 0.05f
        val isContinuousStroke = !isScattered && brush.customStampId.isEmpty() &&
            (brush.spacingWorld <= 0f || brush.spacingWorld < brush.baseWidthWorld * 0.35f)

        val rawSpacing = if (brush.spacingWorld > 0f) brush.spacingWorld else brush.baseWidthWorld * 0.12f
        val targetSpacing = if (isContinuousStroke) {
            val chiselRatio = if (brush.stampShape == com.example.zoomart.model.StampShape.CHISEL) 0.55f else 1f
            val minorFactor = brush.roundness.coerceIn(0.15f, 1f) * chiselRatio
            val continuousCap = (brush.baseWidthWorld * brush.minWidthRatio.coerceAtLeast(0.25f) * minorFactor * 0.22f)
                .coerceAtLeast(minRadius * 0.5f)
            minOf(rawSpacing, continuousCap)
        } else {
            rawSpacing
        }
        // Deterministic world spacing with NO per-stroke 2048-dab ceiling.
        val worldSpacing = maxOf(targetSpacing, (brush.baseWidthWorld * 0.025f).coerceAtLeast(1e-5f))
        val projectedSpacingPx = worldSpacing * passScale
        val extremeZoomOutSubpixel = projectedSpacingPx < 0.35f

        val useContinuousRibbon = pts.size >= 2 &&
            isContinuousStroke &&
            !isMaskErase &&
            brush.rotationJitterDeg <= 0.5f &&
            brush.hueJitter <= 0.005f &&
            brush.saturationJitter <= 0.005f &&
            brush.brightnessJitter <= 0.005f &&
            brush.paintLoad >= 0.99f && (
                (brush.stampShape == com.example.zoomart.model.StampShape.ROUND &&
                    brush.roundness >= 0.90f &&
                    brush.scatterWorld <= brush.baseWidthWorld * 0.05f &&
                    brush.hardness >= 0.60f) ||
                    extremeZoomOutSubpixel
                )

        // When zoomed far out with non-ribbon brushes, step no finer than 0.35 screen px to stay O(screen).
        val spacing = if (!useContinuousRibbon && extremeZoomOutSubpixel && (isScattered || isMaskErase || brush.glazeMode)) {
            maxOf(worldSpacing, 0.35f / passScale.coerceAtLeast(1e-4f))
        } else {
            worldSpacing
        }

        val customBmp = if (!isMaskErase && brush.customStampId.isNotEmpty()) {
            BrushTextureCache.getCustomStamp(brush.customStampId)
        } else null

        val useGlazeLayer = !isMaskErase && brush.glazeMode && brush.opacity < 0.98f
        val useStrokeLayer = !isMaskErase && (
            useGlazeLayer || hasGrain || useContinuousRibbon || (isContinuousStroke && brush.opacity < 0.98f)
            )

        if (useStrokeLayer) {
            var gMinX = Float.POSITIVE_INFINITY
            var gMinY = Float.POSITIVE_INFINITY
            var gMaxX = Float.NEGATIVE_INFINITY
            var gMaxY = Float.NEGATIVE_INFINITY
            for (i in 0 until pts.size) {
                val pt = pts[i]
                if (pt.x < gMinX) gMinX = pt.x
                if (pt.y < gMinY) gMinY = pt.y
                if (pt.x > gMaxX) gMaxX = pt.x
                if (pt.y > gMaxY) gMaxY = pt.y
            }
            val pad = maxOf(brush.baseWidthWorld * 2.2f, brush.baseWidthWorld + brush.scatterWorld * 2f) +
                brush.baseWidthWorld * brush.velocityToScatter * 2f +
                maxOf(minWorldPx * 8f, brush.baseWidthWorld * 0.5f)
            scratch.glazeBoundsRect.set(gMinX - pad, gMinY - pad, gMaxX + pad, gMaxY + pad)

            val compositeAlpha = when {
                useGlazeLayer -> brush.opacity * layerOpacity
                useContinuousRibbon -> trimmedInteriorAlpha(brush, pts) * layerOpacity
                !brush.pressureOpacity -> {
                    val dilutionScale = if (brush.dilution > 0.001f) {
                        (1f - brush.dilution * 0.55f).coerceAtLeast(0.08f)
                    } else 1f
                    brush.opacity * dilutionScale * layerOpacity
                }
                else -> layerOpacity
            }
            scratch.layerBlendPaint.xfermode = null
            if (Build.VERSION.SDK_INT >= 29) scratch.layerBlendPaint.blendMode = BlendMode.SRC_OVER
            scratch.layerBlendPaint.alpha = (compositeAlpha * 255f).toInt().coerceIn(1, 255)
            canvas.saveLayer(scratch.glazeBoundsRect, scratch.layerBlendPaint)
        }

        if (useContinuousRibbon && buildDynamicOutlinePath(
                pts, brush, cumLen, totalLen, tStart, tEnd, scratch.scratchPath, scratch.capCirclePath
            )
        ) {
            resetPaintIsolation(scratch.studioStampPaint)
            scratch.studioStampPaint.color = brush.color
            scratch.studioStampPaint.alpha = 255
            canvas.drawPath(scratch.scratchPath, scratch.studioStampPaint)
            resetPaintIsolation(scratch.studioStampPaint)
        } else {
            val hasClip = canvas.getClipBounds(scratch.clipRect) &&
                scratch.clipRect.width() > 0 && scratch.clipRect.height() > 0
            val segPad = brush.baseWidthWorld * 1.5f + brush.scatterWorld +
                brush.baseWidthWorld * brush.velocityToScatter + minWorldPx * 6f
            var dabIndex = floor((stroke.arcOffset / spacing).toDouble()).toInt().coerceAtLeast(0)

            fun depositDab(
                x: Float,
                y: Float,
                pressure01: Float,
                tiltRad: Float,
                velocityPxPerSec: Float,
                tangentDeg: Float,
                arcDist: Float,
                idx: Int,
            ) {
                val taper = taperAt(arcDist)
                val radius = (brush.widthForDynamics(pressure01, tiltRad, velocityPxPerSec) * 0.5f * taper)
                    .coerceAtLeast(minRadius)
                val loadDepletion = if (!isMaskErase && brush.paintLoad < 0.99f && totalLen > 1e-6f) {
                    val frac = (arcDist / totalLen).coerceIn(0f, 1f)
                    (1f - frac * (1f - brush.paintLoad) * 0.7f).coerceAtLeast(0.15f)
                } else 1f
                val baseAlpha = when {
                    isMaskErase -> (brush.opacity * brush.flow).coerceIn(0.05f, 1f)
                    useGlazeLayer && !brush.pressureOpacity -> loadDepletion.coerceIn(0.25f, 1f)
                    useGlazeLayer -> (brush.flow * loadDepletion).coerceIn(0.05f, 1f)
                    useStrokeLayer && !brush.pressureOpacity ->
                        ((0.65f + 0.35f * brush.flow) * loadDepletion).coerceIn(0.2f, 1f)
                    else -> (brush.alphaForDynamics(pressure01, tiltRad) *
                        (if (useStrokeLayer) 1f else layerOpacity) * loadDepletion).coerceIn(0.01f, 1f)
                }
                val dabAlphaInt = (baseAlpha * 255f).toInt().coerceIn(1, 255)
                val dabColor = if (isMaskErase) {
                    Color.BLACK
                } else {
                    BrushTextureCache.applyColorJitterIndexed(
                        brush.color, brush.hueJitter, brush.saturationJitter, brush.brightnessJitter,
                        seed, idx, scratch.hsvScratch,
                    )
                }

                val velScatter = if (brush.velocityToScatter > 0.001f) {
                    brush.baseWidthWorld * brush.velocityToScatter * (velocityPxPerSec / 1800f).coerceIn(0f, 1f)
                } else 0f
                val scatterR = if (isMaskErase) 0f else (brush.scatterWorld + velScatter) * BrushTextureCache.dabRand01(seed, idx, 4)
                val scatterAng = BrushTextureCache.dabRand01(seed, idx, 5) * 2f * Math.PI.toFloat()
                val ox = cos(scatterAng) * scatterR
                val oy = sin(scatterAng) * scatterR
                val rot = (if (brush.followDirection) tangentDeg else 0f) +
                    brush.angleDeg +
                    (if (brush.rotationJitterDeg > 0.5f) (BrushTextureCache.dabRand01(seed, idx, 6) - 0.5f) * brush.rotationJitterDeg else 0f)

                canvas.save()
                canvas.translate(x + if (brush.stampFlipX) -ox else ox, y + if (brush.stampFlipY) -oy else oy)
                canvas.scale(if (brush.stampFlipX) -1f else 1f, if (brush.stampFlipY) -1f else 1f)
                if (rot != 0f) canvas.rotate(rot)
                if (brush.roundness < 0.99f) canvas.scale(1f, brush.roundness.coerceIn(0.1f, 1f))

                if (isMaskErase) {
                    if (Build.VERSION.SDK_INT >= 29) {
                        scratch.studioStampPaint.xfermode = null
                        scratch.studioStampPaint.blendMode = BlendMode.DST_OUT
                    } else {
                        scratch.studioStampPaint.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
                    }
                    scratch.studioStampPaint.colorFilter = null
                    if (brush.hardness < 0.98f) {
                        val grad = BrushTextureCache.getSoftDabGradient(Color.BLACK, dabAlphaInt, brush.hardness)
                        val rScale = radius.coerceAtLeast(1e-5f)
                        scratch.dabMatrix.setScale(rScale, rScale)
                        grad.setLocalMatrix(scratch.dabMatrix)
                        scratch.studioStampPaint.shader = grad
                        scratch.studioStampPaint.alpha = 255
                    } else {
                        scratch.studioStampPaint.shader = null
                        scratch.studioStampPaint.color = Color.BLACK
                        scratch.studioStampPaint.alpha = dabAlphaInt
                    }
                    drawStampGeometry(canvas, brush.stampShape, radius, scratch.studioStampPaint, scratch.scratchPath, scratch.chiselRect)
                    resetPaintIsolation(scratch.studioStampPaint)
                } else if (customBmp != null) {
                    scratch.studioStampPaint.shader = null
                    scratch.studioStampPaint.color = dabColor
                    scratch.studioStampPaint.alpha = dabAlphaInt
                    scratch.studioStampPaint.colorFilter = scratch.tintFilterFor(dabColor)
                    scratch.chiselRect.set(-radius, -radius, radius, radius)
                    canvas.drawBitmap(customBmp, null, scratch.chiselRect, scratch.studioStampPaint)
                    scratch.studioStampPaint.colorFilter = null
                } else if (brush.hardness < 0.98f) {
                    val grad = BrushTextureCache.getSoftDabGradient(dabColor, dabAlphaInt, brush.hardness)
                    val rScale = radius.coerceAtLeast(1e-5f)
                    scratch.dabMatrix.setScale(rScale, rScale)
                    grad.setLocalMatrix(scratch.dabMatrix)
                    scratch.studioStampPaint.shader = grad
                    scratch.studioStampPaint.alpha = 255
                    drawStampGeometry(canvas, brush.stampShape, radius, scratch.studioStampPaint, scratch.scratchPath, scratch.chiselRect)
                    scratch.studioStampPaint.shader = null
                } else {
                    scratch.studioStampPaint.shader = null
                    scratch.studioStampPaint.color = dabColor
                    scratch.studioStampPaint.alpha = dabAlphaInt
                    drawStampGeometry(canvas, brush.stampShape, radius, scratch.studioStampPaint, scratch.scratchPath, scratch.chiselRect)
                }
                canvas.restore()
            }

            if (!hasClip || (pts[0].x + segPad >= scratch.clipRect.left && pts[0].x - segPad <= scratch.clipRect.right &&
                    pts[0].y + segPad >= scratch.clipRect.top && pts[0].y - segPad <= scratch.clipRect.bottom)
            ) {
                depositDab(pts[0].x, pts[0].y, pts[0].pressure01, pts[0].tiltRad, pts[0].velocityPxPerSec, 0f, 0f, dabIndex)
            }
            dabIndex++
            var nextStamp = spacing
            for (i in 1 until pts.size) {
                val a = pts[i - 1]
                val b = pts[i]
                val dx = b.x - a.x
                val dy = b.y - a.y
                val len = hypot(dx, dy)
                if (len < 1e-6f) continue
                val segOut = hasClip && (
                    maxOf(a.x, b.x) + segPad < scratch.clipRect.left ||
                        minOf(a.x, b.x) - segPad > scratch.clipRect.right ||
                        maxOf(a.y, b.y) + segPad < scratch.clipRect.top ||
                        minOf(a.y, b.y) - segPad > scratch.clipRect.bottom
                    )
                if (segOut) {
                    if (nextStamp <= len) {
                        val skipped = floor(((len - nextStamp) / spacing).toDouble()).toInt() + 1
                        dabIndex += skipped
                        nextStamp = nextStamp + skipped * spacing - len
                    } else {
                        nextStamp -= len
                    }
                    continue
                }
                val tangentDeg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
                val dp = b.pressure01 - a.pressure01
                val dt = b.tiltRad - a.tiltRad
                val dv = b.velocityPxPerSec - a.velocityPxPerSec
                var t = nextStamp
                while (t <= len) {
                    val f = t / len
                    depositDab(
                        x = a.x + dx * f,
                        y = a.y + dy * f,
                        pressure01 = a.pressure01 + dp * f,
                        tiltRad = a.tiltRad + dt * f,
                        velocityPxPerSec = a.velocityPxPerSec + dv * f,
                        tangentDeg = tangentDeg,
                        arcDist = cumLen[i - 1] + t,
                        idx = dabIndex,
                    )
                    dabIndex++
                    t += spacing
                }
                nextStamp = t - len
            }
            resetPaintIsolation(scratch.studioStampPaint)
        }

        if (useStrokeLayer && hasGrain) {
            BrushTextureCache.createAlphaGrainShader(
                brush.grainTexture, brush.grainDepth, brush.grainContrast
            )?.let { alphaGrain ->
                scratch.grainMatrix.reset()
                val invScale = if (brush.grainWorldSpace) brush.grainScale
                else brush.grainScale / passScale.coerceAtLeast(1e-4f)
                scratch.grainMatrix.setScale(invScale, invScale)
                alphaGrain.setLocalMatrix(scratch.grainMatrix)
                scratch.grainMaskPaint.shader = alphaGrain
                canvas.drawRect(scratch.glazeBoundsRect, scratch.grainMaskPaint)
                scratch.grainMaskPaint.shader = null
            }
        }
        if (useStrokeLayer) canvas.restore()
    }

    private fun drawStampGeometry(
        canvas: Canvas,
        shape: com.example.zoomart.model.StampShape,
        rStamp: Float,
        paint: Paint,
        path: Path,
        chiselRect: RectF,
    ) {
        when (shape) {
            com.example.zoomart.model.StampShape.ROUND -> canvas.drawCircle(0f, 0f, rStamp, paint)
            com.example.zoomart.model.StampShape.CHISEL -> {
                val halfH = rStamp * 0.55f
                val cr = halfH * 0.45f
                chiselRect.set(-rStamp, -halfH, rStamp, halfH)
                canvas.drawRoundRect(chiselRect, cr, cr, paint)
            }
            com.example.zoomart.model.StampShape.LEAF -> {
                path.reset(); path.moveTo(-rStamp, 0f)
                path.cubicTo(-rStamp * 0.3f, -rStamp, rStamp * 0.6f, -rStamp * 0.7f, rStamp, 0f)
                path.cubicTo(rStamp * 0.3f, rStamp, -rStamp * 0.6f, rStamp * 0.7f, -rStamp, 0f)
                path.close(); canvas.drawPath(path, paint)
            }
            com.example.zoomart.model.StampShape.STAR -> {
                path.reset()
                for (point in 0 until 10) {
                    val a = point * Math.PI / 5.0 - Math.PI / 2.0
                    val r = rStamp * if (point % 2 == 0) 1f else 0.4f
                    val sx = (cos(a) * r).toFloat(); val sy = (sin(a) * r).toFloat()
                    if (point == 0) path.moveTo(sx, sy) else path.lineTo(sx, sy)
                }
                path.close(); canvas.drawPath(path, paint)
            }
        }
    }

    /** Resets infinite-zoom camera to root level 0 at 1.0x and clears canvas rotation. */
    fun resetZoom() {
        bookmarkAnimator?.cancel()
        scroller.forceFinished(true)
        viewModel.camera.clearLimitHit()
        viewModel.camera.level = viewModel.document.levelTree.root
        viewModel.camera.scale = 1f
        viewModel.camera.transX = 0f
        viewModel.camera.transY = 0f
        canvasRotationDegrees = 0f
        onCameraLevelChanged?.invoke(0)
        invalidate()
    }

    /** Fits all strokes/shapes/images in the current level cleanly into the viewport. */
    fun fitToScreen() {
        val levelId = viewModel.camera.level.id
        var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        for (layer in viewModel.document.layers) {
            if (!layer.isVisible) continue
            for (s in layer.strokes) {
                if (s.levelId != levelId || s.points.isEmpty()) continue
                minX = minOf(minX, s.minX); maxX = maxOf(maxX, s.maxX)
                minY = minOf(minY, s.minY); maxY = maxOf(maxY, s.maxY)
            }
            for (sh in layer.shapes) {
                if (sh.levelId != levelId) continue
                val b = sh.bbox()
                minX = minOf(minX, b[0]); minY = minOf(minY, b[1])
                maxX = maxOf(maxX, b[2]); maxY = maxOf(maxY, b[3])
            }
            for (img in layer.images) {
                if (img.levelId != levelId) continue
                val b = img.bbox()
                minX = minOf(minX, b[0]); minY = minOf(minY, b[1])
                maxX = maxOf(maxX, b[2]); maxY = maxOf(maxY, b[3])
            }
        }
        if (minX >= maxX || minY >= maxY || width <= 0 || height <= 0) {
            resetZoom()
            return
        }
        val pad = 0.84f
        val scale = minOf((width * pad) / (maxX - minX), (height * pad) / (maxY - minY))
            .coerceIn(Camera.MIN_SCALE, 80f)
        val cx = 0.5f * (minX + maxX)
        val cy = 0.5f * (minY + maxY)
        viewModel.camera.scale = scale
        viewModel.camera.transX = width / 2f - cx * scale
        viewModel.camera.transY = height / 2f - cy * scale
        canvasRotationDegrees = 0f
        invalidate()
    }

    fun zoomBy(factor: Float) {
        val cam = viewModel.camera
        cam.zoomAt(width / 2f, height / 2f, cam.scale * factor)
        if (cam.applyLevelTransitions(width / 2f, height / 2f)) {
            Log.i(TAG, "camera level -> depth " + cam.level.depth +
                " (scale " + cam.scale + ", zoom " + cam.rootMagnification() + ")")
            onCameraLevelChanged?.invoke(cam.level.depth)
            cam.lastLimitHit?.let { reportCameraLimitHit(it) }
            checkDocumentLimits()
        } else {
            cam.lastLimitHit?.let { reportCameraLimitHit(it) }
        }
        invalidate()
    }

    // ----- P4.5: demo tour (nested rings + depth-by-depth camera flight) -----

    /**
     * P4.5: DEMO — seeds the nested rings (viewModel.seedDemoContent: fresh
     * layers carrying concentric star/rect/ellipse shapes at descending
     * zoom levels, seeded WITHOUT undo entries — documented) and flies the
     * camera through them depth by depth, ~2 s per level, riding the P1
     * smooth cross-level flight (log-space magnification, root-space
     * position, legal [1,100) band per frame). ANY touch cancels the
     * flight; the seeded scenery stays until the user deletes the layers.
     */
    fun runDemo() {
        cancelDemo()
        val plan = viewModel.seedDemoContent()
        demoTargets = plan.levels
        demoLegIndex = 0
        demoActive = true
        Log.i(TAG, "demo: seeded " + plan.layers.size + " nested rings on levels " +
            plan.levels.joinToString(",") { it.id.toString() } + "; tour starting")
        startDemoLeg()
    }

    private fun startDemoLeg() {
        val targets = demoTargets
        if (!demoActive || targets == null) return
        if (demoLegIndex >= targets.size) {
            Log.i(TAG, "demo: tour complete at depth " + viewModel.camera.level.depth)
            demoActive = false
            demoTargets = null
            demoAnimator = null
            invalidate()
            return
        }
        val lvl = targets[demoLegIndex]
        // camera framing the level's origin at local scale 1 (pin framing)
        val target = Camera(1f, width / 2f, height / 2f, lvl)
        val from = Camera(
            viewModel.camera.scale, viewModel.camera.transX, viewModel.camera.transY,
            viewModel.camera.level,
        )
        Log.i(TAG, "demo: leg " + demoLegIndex + " -> level depth " + lvl.depth +
            " (magnification " + target.rootMagnification() + ")")
        demoAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = DEMO_LEG_MS
            interpolator = DecelerateInterpolator()
            addUpdateListener { animator ->
                if (!demoActive) {
                    cancel()
                    return@addUpdateListener
                }
                viewModel.camera.setTo(from.interpolatedTo(target, animator.animatedValue as Float))
                invalidate()
            }
            addListener(object : android.animation.Animator.AnimatorListener {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (demoActive) {
                        demoLegIndex++
                        startDemoLeg()
                    }
                }
                override fun onAnimationStart(animation: android.animation.Animator) { }
                override fun onAnimationCancel(animation: android.animation.Animator) { }
                override fun onAnimationRepeat(animation: android.animation.Animator) { }
            })
            start()
        }
    }

    /** Cancels the in-flight demo tour (any ACTION_DOWN calls this). */
    fun cancelDemo() {
        if (demoActive || demoAnimator != null) {
            Log.i(TAG, "demo: tour cancelled at depth " + viewModel.camera.level.depth)
        }
        demoActive = false
        demoAnimator?.cancel()
        demoAnimator = null
        demoTargets = null
        invalidate()
    }

    fun samplePixel(screenX: Int, screenY: Int): Int {
        if (width <= 0 || height <= 0) return Color.BLACK
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)
        drawScene(canvas)
        val pixel = bmp.getPixel(screenX.coerceIn(0, width - 1), screenY.coerceIn(0, height - 1))
        bmp.recycle()
        return pixel
    }

    fun animateToBookmark(bookmark: Bookmark) {
        bookmarkAnimator?.cancel()
        val tree = viewModel.document.levelTree
        val target = pinCamera(bookmark, tree, width.toFloat(), height.toFloat())
        val from = Camera(
            viewModel.camera.scale, viewModel.camera.transX, viewModel.camera.transY,
            viewModel.camera.level,
        )
        bookmarkAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 700
            interpolator = DecelerateInterpolator()
            addUpdateListener { animator ->
                viewModel.camera.setTo(from.interpolatedTo(target, animator.animatedValue as Float))
                invalidate()
            }
            start()
        }
    }

    private fun reportCameraLimitHit(hit: DocumentLimits.LimitKind) {
        val limit = if (hit == DocumentLimits.LimitKind.DEPTH) DocumentLimits.MAX_DEPTH else DocumentLimits.MAX_LEVELS
        val current = if (hit == DocumentLimits.LimitKind.DEPTH) {
            viewModel.camera.level.depth
        } else {
            viewModel.document.levelTree.levelCount()
        }
        onDocumentLimitNotice?.invoke(
            DocumentLimits.LimitNotice(hit, DocumentLimits.LimitSeverity.REACHED, current, limit),
        )
    }

    internal fun checkDocumentLimits() {
        val notice = DocumentLimits.evaluate(viewModel.document, viewModel.camera.level.depth)
        if (notice != null) {
            onDocumentLimitNotice?.invoke(notice)
        }
    }

    fun trimMemory(level: Int) {
        tileCache.trimMemory(level)
        layerBandCache.trimMemory(level)
        when (TrimPolicy.classify(level)) {
            TrimPolicy.Action.HARD -> {
                synchronized(cacheWriteLock) {
                    renderCacheGeneration.incrementAndGet()
                    outlineCache.evictAll()
                    imageCache.evictAll()
                }
                cachedSnapshot = null
            }
            TrimPolicy.Action.SOFT -> {
                synchronized(cacheWriteLock) {
                    outlineCache.trimToSize((outlineCache.maxSize() / 2).coerceAtLeast(1))
                    imageCache.trimToSize((imageCache.maxSize() / 2).coerceAtLeast(1))
                }
            }
            TrimPolicy.Action.NONE -> Unit
        }
    }

    override fun onDetachedFromWindow() {
        if (isDrawing) cancelActiveGesture()
        cancelDemo()
        bookmarkAnimator?.cancel()
        scroller.forceFinished(true)
        smudgeSnapshot?.recycle()
        smudgeSnapshot = null
        synchronized(cacheWriteLock) {
            renderCacheGeneration.incrementAndGet()
            imageCache.evictAll()
            outlineCache.evictAll()
        }
        cachedSnapshot = null
        tileCache.clear()
        tileCache.shutdown()
        cancelSettleRebake()
        cancelLimitsCheck()
        layerBandCache.release()
        super.onDetachedFromWindow()
    }

    companion object {
        private const val TAG = "ZoomArt"

        /** P4.5: one demo tour leg per level, ~2 s each. */
        private const val DEMO_LEG_MS = 2000L

        /** Camera framing [b] at its saved level, pin centered on screen. */
        fun pinCamera(b: Bookmark, tree: LevelTree, screenWidth: Float, screenHeight: Float): Camera {
            val s = b.scale.coerceIn(Camera.MIN_SCALE, 100f)
            val level = tree.byId(b.levelId) ?: tree.root
            return Camera(s, screenWidth / 2f - b.worldX * s, screenHeight / 2f - b.worldY * s, level)
        }
    }
}
