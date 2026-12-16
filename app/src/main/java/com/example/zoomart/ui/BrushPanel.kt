package com.example.zoomart.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.*
import android.widget.*
import androidx.appcompat.app.AlertDialog
import com.example.zoomart.R
import com.example.zoomart.model.*
import com.example.zoomart.ui.glass.GlassStyle
import com.example.zoomart.ui.glass.Springs
import com.example.zoomart.ui.glass.StudioOverlayTokens
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.*

/** Brush Atelier: real ink preview, pressure controls and a personal preset shelf. */
class BrushPanel(
    context: Context,
    private val onBrushChanged: (BrushSpec) -> Unit,
    private val onEraserRadius: (Float) -> Unit = {},
    private val onLazyChanged: (Boolean, Float) -> Unit = { _, _ -> },
    private val onEraserModeChanged: (EraserMode) -> Unit = {},
) : LinearLayout(context) {
    private val density = resources.displayMetrics.density
    private fun dp(n: Int) = (n * density).roundToInt()
    private var currentSpec = BrushSpec()
    private var lazyOn = false
    private var lazyRadius = 60f
    private lateinit var lazyToggle: Button
    fun syncStabilizer(enabled: Boolean, radius: Float, mode: LazyBrush.Mode = LazyBrush.Mode.ROPE) {
        preview.setStabilizerMode(mode)
        lazyOn = enabled; lazyRadius = radius
        lazyToggle.text = context.getString(if (enabled) R.string.atelier_stabilizer_on else R.string.atelier_stabilizer_off)
        preview.setStabilizer(enabled, radius)
    }
    private val bars = mutableListOf<Pair<SeekBar, (BrushSpec) -> Int>>()
    private val shelf = LinearLayout(context).apply { orientation = HORIZONTAL }
    private val preview = PreviewStrip(context)
    private val title = TextView(context)
    private val prefs = context.getSharedPreferences("artist_brushes", Context.MODE_PRIVATE)
    private val saved = mutableListOf<Pair<String, BrushSpec>>()
    private var selectedName = context.getString(R.string.custom_ink_name)
    val selectedBrushName: String get() = selectedName
    private lateinit var body: LinearLayout
    private lateinit var pressureAlpha: CheckBox
    private var currentEraserMode: EraserMode = EraserMode.MASK
    private lateinit var eraserMaskBtn: Button
    private lateinit var eraserSliceBtn: Button
    fun syncEraserMode(mode: EraserMode) {
        currentEraserMode = mode
        if (::eraserMaskBtn.isInitialized && ::eraserSliceBtn.isInitialized) {
            val maskActive = mode == EraserMode.MASK
            eraserMaskBtn.background = StudioOverlayTokens.chipBackground(density, active = maskActive, cornerDp = 10f)
            eraserMaskBtn.setTextColor(if (maskActive) StudioOverlayTokens.ACCENT_AMBER else ink)
            eraserSliceBtn.background = StudioOverlayTokens.chipBackground(density, active = !maskActive, cornerDp = 10f)
            eraserSliceBtn.setTextColor(if (!maskActive) StudioOverlayTokens.ACCENT_AMBER else ink)
        }
    }
    private val ink = GlassStyle.LIGHT_INK
    private val accent = 0xFFC8652B.toInt()

    init {
        orientation = VERTICAL
        val panelWidth = min(328, (resources.displayMetrics.widthPixels / density).toInt() - 72).coerceAtLeast(200)
        layoutParams = LayoutParams(dp(panelWidth), LayoutParams.WRAP_CONTENT)
        title.apply {
            text = context.getString(R.string.brush_atelier_subtitle)
            textSize = 17f; setTextColor(GlassStyle.TEXT_PRIMARY)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = StudioOverlayTokens.chipBackground(density, active = false, cornerDp = 16f)
        }
        addView(title, LayoutParams(-1, -2))
        val scroll = ScrollView(context).apply { isFillViewport = false; clipToPadding = false }
        body = LinearLayout(context).apply { orientation = VERTICAL; setPadding(dp(4), dp(12), dp(4), dp(12)) }
        scroll.addView(body)
        val available = (resources.displayMetrics.heightPixels / density * 0.64f).toInt()
        addView(scroll, LayoutParams(-1, dp(min(480, available).coerceAtLeast(180))))
        label(context.getString(R.string.ink_lab_label), body)
        body.addView(preview, LayoutParams(-1, dp(88)))
        val actions = LinearLayout(context)
        action(context.getString(R.string.clear_action), actions) { preview.clear() }
        action(context.getString(R.string.replay_action), actions) { preview.replay() }
        action(context.getString(R.string.save_brush_atelier), actions) { savePreset() }
        body.addView(actions)
        label(context.getString(R.string.brush_shelf_label), body)
        val pickerRow = LinearLayout(context)
        body.addView(pickerRow, LayoutParams(-1,-2))
        action(context.getString(R.string.find_a_brush), pickerRow) {
            val options = BrushPresets.all + saved
            AlertDialog.Builder(context).setTitle(R.string.choose_your_brush)
                .setItems(options.map { it.first }.toTypedArray()) { _, index ->
                    selectedName=options[index].first
                    currentSpec=options[index].second.copy(color=currentSpec.color,erase=false)
                    syncFrom(currentSpec); emit(); preview.replay(); rebuildShelf()
                }
                .setNegativeButton(R.string.cancel_action, null)
                .show()
        }
        val shelfScroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
        shelfScroll.addView(shelf); body.addView(shelfScroll, LayoutParams(-1, dp(92)))
        loadSaved(); rebuildShelf()
        slider(context.getString(R.string.atelier_size), { ((it.baseWidthWorld - 1f) * 100 / 79).roundToInt() },
            { "${(1 + it * 79f / 100).roundToInt()} px" }) { currentSpec = currentSpec.copy(baseWidthWorld = 1 + it * 79f / 100) }
        slider(context.getString(R.string.atelier_opacity), { (it.opacity * 100).roundToInt() }, { "$it%" }) { currentSpec = currentSpec.copy(opacity = it / 100f) }
        slider(context.getString(R.string.atelier_pressure), { (it.pressureResponse * 25).roundToInt() }, { "%.1f×".format(it / 25f) }) { currentSpec = currentSpec.copy(pressureResponse = it / 25f) }
        val details = LinearLayout(context).apply { orientation = VERTICAL; visibility = GONE }
        val more = Button(context).apply {
            text = context.getString(R.string.fine_tune_expand); isAllCaps = false; minHeight = dp(48)
            setOnClickListener {
                val show = details.visibility != VISIBLE
                text = context.getString(if (show) R.string.fine_tune_collapse else R.string.fine_tune_expand)
                if (show) Springs.fadeBackIn(details) else Springs.fadeThenGone(details)
                Springs.pulse(this)
            }
        }
        body.addView(more, LayoutParams(-1, -2)); body.addView(details)
        slider(context.getString(R.string.atelier_nib_angle), { (it.angleDeg / 1.8f).roundToInt() }, { "${(it * 1.8f).roundToInt()}°" }, details) { currentSpec = currentSpec.copy(angleDeg = it * 1.8f) }
        slider(context.getString(R.string.atelier_min_width), { (it.minWidthRatio * 100).roundToInt() }, { "$it%" }, details) { currentSpec = currentSpec.copy(minWidthRatio = it / 100f) }
        slider(context.getString(R.string.atelier_spacing), { (it.spacingWorld * 2).roundToInt() }, { if (it == 0) context.getString(R.string.atelier_continuous) else "%.1f px".format(it / 2f) }, details) { currentSpec = currentSpec.copy(spacingWorld = it / 2f, dashOn = if (it > 0) 0f else currentSpec.dashOn) }
        slider(context.getString(R.string.atelier_scatter), { (it.scatterWorld * 2).roundToInt() }, { "%.1f px".format(it / 2f) }, details) { currentSpec = currentSpec.copy(scatterWorld = it / 2f, spacingWorld = if (it > 0) max(1f, currentSpec.spacingWorld) else currentSpec.spacingWorld, dashOn = if (it > 0) 0f else currentSpec.dashOn) }
        slider(context.getString(R.string.atelier_dash_len), { (it.dashOn * 2).roundToInt() }, { if (it == 0) context.getString(R.string.atelier_solid) else "%.1f px".format(it / 2f) }, details) { currentSpec = currentSpec.copy(dashOn = it / 2f, dashOff = max(1f, currentSpec.dashOff), spacingWorld = if (it > 0) 0f else currentSpec.spacingWorld) }
        slider(context.getString(R.string.atelier_dash_gap), { (it.dashOff * 2).roundToInt() }, { "%.1f px".format(max(0.5f, it / 2f)) }, details) { currentSpec = currentSpec.copy(dashOff = max(0.5f, it / 2f)) }
        pressureAlpha = CheckBox(context).apply {
            buttonTintList=ColorStateList.valueOf(accent)
            text = context.getString(R.string.atelier_pressure_opacity); setTextColor(ink); minHeight = dp(48)
            setOnClickListener { currentSpec = currentSpec.copy(pressureOpacity = isChecked); emit(); Springs.tick(this) }
        }
        details.addView(pressureAlpha, LayoutParams(-1, dp(48)))
        slider(context.getString(R.string.atelier_min_opacity), { (it.minOpacity * 100).roundToInt() }, { "$it%" }, details) { currentSpec = currentSpec.copy(minOpacity = it / 100f) }
        slider(context.getString(R.string.atelier_erase_size), { 24 }, { "${(5 + it * 1.45f).roundToInt()} px" }, details, false) { onEraserRadius(5 + it * 1.45f) }
        val eraserModeRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        val modeLabel = TextView(context).apply {
            text = context.getString(R.string.eraser_mode_label)
            textSize = 12f
            setTextColor(ink)
        }
        eraserMaskBtn = Button(context).apply {
            text = context.getString(R.string.eraser_mode_mask)
            isAllCaps = false; textSize = 12f; minWidth = 0; minHeight = dp(48)
            setOnClickListener {
                syncEraserMode(EraserMode.MASK)
                onEraserModeChanged(EraserMode.MASK)
                Springs.pulse(this)
            }
        }
        eraserSliceBtn = Button(context).apply {
            text = context.getString(R.string.eraser_mode_slice)
            isAllCaps = false; textSize = 12f; minWidth = 0; minHeight = dp(48)
            setOnClickListener {
                syncEraserMode(EraserMode.SLICE)
                onEraserModeChanged(EraserMode.SLICE)
                Springs.pulse(this)
            }
        }
        eraserModeRow.addView(modeLabel, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) })
        eraserModeRow.addView(eraserMaskBtn, LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(6) })
        eraserModeRow.addView(eraserSliceBtn, LayoutParams(0, dp(48), 1f))
        details.addView(eraserModeRow, LayoutParams(-1, -2))
        syncEraserMode(currentEraserMode)
        val lazy = Button(context).apply {
            text = context.getString(R.string.atelier_stabilizer_off); contentDescription = "lazy toggle"; isAllCaps = false
            setOnClickListener { lazyOn = !lazyOn; text = context.getString(if (lazyOn) R.string.atelier_stabilizer_on else R.string.atelier_stabilizer_off); preview.setStabilizer(lazyOn, lazyRadius); onLazyChanged(lazyOn, lazyRadius); Springs.pulse(this) }
        }
        lazyToggle = lazy
        details.addView(lazy, LayoutParams(-1, dp(48)))
        slider(context.getString(R.string.atelier_stabilizer_radius), { 30 }, { "${it * 2} px" }, details, false) { lazyRadius = it * 2f; preview.setStabilizer(lazyOn, lazyRadius); onLazyChanged(lazyOn, lazyRadius) }.contentDescription = "lazy radius slider"
        syncFrom(currentSpec)
    }
    private fun label(text: String, parent: LinearLayout) {
        parent.addView(TextView(context).apply {
            this.text = text; textSize = 10f; letterSpacing = 0.12f; setTextColor(accent)
            setPadding(dp(4), dp(10), dp(4), dp(8)); typeface = Typeface.DEFAULT_BOLD
        })
    }
    private fun action(text: String, parent: LinearLayout, click: () -> Unit) {
        parent.addView(Button(context).apply {
            this.text = text; isAllCaps = false; textSize = 12f; minWidth = 0
            setOnClickListener { click(); Springs.pulse(this) }; Springs.attachPressFeedback(this)
        }, LayoutParams(0, dp(48), 1f))
    }
    private fun slider(name: String, read: (BrushSpec) -> Int, format: (Int) -> String,
        parent: LinearLayout = body, brushSetting: Boolean = true, change: (Int) -> Unit): SeekBar {
        val row = LinearLayout(context).apply { orientation = VERTICAL }
        val caption = TextView(context).apply { textSize = 12f; setTextColor(ink); setPadding(dp(4), dp(6), dp(4), 0) }
        row.addView(caption)
        val bar = SeekBar(context).apply {
            max = 100; contentDescription = name
            progressTintList = ColorStateList.valueOf(accent); thumbTintList = ColorStateList.valueOf(accent)
            progressBackgroundTintList = ColorStateList.valueOf(0xFFE2DCD5.toInt())
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, user: Boolean) {
                    caption.text = "$name   ${format(p)}"
                    if (user) { change(p); if (brushSetting) { selectedName = context.getString(R.string.custom_ink_name); emit() } }
                }
                override fun onStartTrackingTouch(sb: SeekBar?) = Unit
                override fun onStopTrackingTouch(sb: SeekBar?) { Springs.tick(this@apply) }
            })
        }
        row.addView(bar, LayoutParams(-1, dp(48))); parent.addView(row, LayoutParams(-1, -2))
        bar.progress = read(currentSpec).coerceIn(0, 100)
        caption.text = "$name   ${format(bar.progress)}"
        if (brushSetting) bars.add(bar to read)
        return bar
    }
    private fun rebuildShelf() {
        shelf.removeAllViews()
        (BrushPresets.all + saved).forEachIndexed { index, (name, spec) ->
            val card = LinearLayout(context).apply {
                orientation = VERTICAL; gravity = Gravity.CENTER; setPadding(dp(8), dp(6), dp(8), dp(6))
                fun face(selected: Boolean) = GradientDrawable().apply {
                    setColor(if (selected) 0xFFFFEBD5.toInt() else 0xFFFFF9F0.toInt())
                    cornerRadius = dp(14).toFloat(); setStroke(dp(if (selected) 2 else 1), if (selected) accent else 0xFFE6DACC.toInt())
                }
                background = android.graphics.drawable.StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_selected), face(true)); addState(intArrayOf(), face(false))
                }
                contentDescription = name; isFocusable = true; isSelected = name == selectedName
                addView(BrushPreviewView(context, name, spec), LayoutParams(dp(84), dp(32)))
                addView(TextView(context).apply { text = name; textSize = 11f; setTextColor(ink); maxLines = 2; gravity = Gravity.CENTER }, LayoutParams(-1, dp(32)))
                setOnClickListener {
                    selectedName = name
                    currentSpec = spec.copy(color = currentSpec.color, erase = false)
                    syncFrom(currentSpec); emit(); preview.replay(); Springs.pulse(this)
                    for (i in 0 until shelf.childCount) shelf.getChildAt(i).isSelected = shelf.getChildAt(i) === this
                }
                if (index >= BrushPresets.all.size) setOnLongClickListener {
                    AlertDialog.Builder(context).setTitle(context.getString(R.string.remove_brush_confirm, name))
                        .setNegativeButton(R.string.keep_action, null)
                        .setPositiveButton(R.string.remove_action) { _, _ -> saved.removeAt(index - BrushPresets.all.size); persist(); rebuildShelf() }.show(); true
                }
                Springs.attachPressFeedback(this)
            }
            shelf.addView(card, LayoutParams(dp(112), dp(80)).apply { rightMargin = dp(8) })
        }
    }
    private fun savePreset() {
        val input = EditText(context).apply { hint = context.getString(R.string.brush_name_hint); isSingleLine = true; filters = arrayOf(android.text.InputFilter.LengthFilter(32)) }
        AlertDialog.Builder(context).setTitle(R.string.save_your_brush_title).setView(input).setNegativeButton(R.string.cancel_action, null)
            .setPositiveButton(R.string.save_action) { _, _ ->
                val name = input.text.toString().trim().ifBlank { "My brush ${saved.size + 1}" }
                val old = saved.indexOfFirst { it.first == name }
                if (old >= 0) saved[old] = name to currentSpec else if (saved.size < 32) saved.add(name to currentSpec)
                else { Toast.makeText(context, "Remove a saved brush first (hold its card)", Toast.LENGTH_LONG).show(); return@setPositiveButton }
                persist(); rebuildShelf(); selectedName = name; emit()
            }.show()
    }
    private fun persist() {
        val array = JSONArray()
        saved.forEach { (name,b) -> array.put(JSONObject().put("name",name).put("width",b.baseWidthWorld)
            .put("pressure",b.pressureResponse).put("minWidth",b.minWidthRatio).put("opacity",b.opacity)
            .put("angle",b.angleDeg).put("on",b.dashOn).put("off",b.dashOff).put("scatter",b.scatterWorld)
            .put("stampFlipX",b.stampFlipX).put("stampFlipY",b.stampFlipY).put("stampShape",b.stampShape.name).put("spacing",b.spacingWorld).put("pressureOpacity",b.pressureOpacity).put("minOpacity",b.minOpacity)) }
        prefs.edit().putString("presets",array.toString()).apply()
    }
    private fun loadSaved() {
        runCatching {
            val array = JSONArray(prefs.getString("presets","[]"))
            repeat(min(32,array.length())) { i ->
                val b = array.getJSONObject(i)
                saved.add(b.getString("name") to BrushSpec(baseWidthWorld=b.getDouble("width").toFloat(),
                    pressureResponse=b.getDouble("pressure").toFloat(), minWidthRatio=b.getDouble("minWidth").toFloat(),
                    opacity=b.getDouble("opacity").toFloat(), angleDeg=b.getDouble("angle").toFloat(),
                    dashOn=b.getDouble("on").toFloat(),dashOff=b.getDouble("off").toFloat(),
                    scatterWorld=b.getDouble("scatter").toFloat(),spacingWorld=b.getDouble("spacing").toFloat(),
                    stampFlipX=b.optBoolean("stampFlipX"),stampFlipY=b.optBoolean("stampFlipY"),
                    stampShape=StampShape.values().firstOrNull { it.name == b.optString("stampShape") } ?: StampShape.ROUND,
                    pressureOpacity=b.getBoolean("pressureOpacity"),minOpacity=b.getDouble("minOpacity").toFloat()))
            }
        }
    }
    fun syncFrom(spec: BrushSpec) {
        currentSpec = spec
        pressureAlpha.isChecked = spec.pressureOpacity
        bars.forEach { (bar, read) -> bar.progress = read(spec).coerceIn(0,100) }
        preview.setSpec(spec)
    }
    private fun emit() {
        bars.forEach { (bar, read) -> bar.progress = read(currentSpec).coerceIn(0, 100) }
        title.text = context.getString(R.string.brush_atelier_title_fmt, selectedName)
        preview.setSpec(currentSpec); onBrushChanged(currentSpec)
    }
}

class BrushPreviewView(context: Context, private val presetName: String,
    private val brush: BrushSpec = BrushPresets.all.firstOrNull { it.first == presetName }?.second ?: BrushSpec()) : View(context) {
    var showAmber = false
    private val renderer by lazy { ZoomableCanvasView(context) }
    private var sample: StrokeData? = null
    private var cachedWidth = -1
    private var cachedHeight = -1
    private var cachedAmber = false
    override fun onDraw(canvas: Canvas) {
        if (sample == null || cachedWidth != width || cachedHeight != height || cachedAmber != showAmber) {
            cachedWidth=width; cachedHeight=height; cachedAmber=showAmber
            val fit = min(resources.displayMetrics.density, height * 0.6f / max(1f,brush.baseWidthWorld+brush.scatterWorld*2))
            sample=StrokeData(brush.scaledForLocalScale(1f/fit).copy(color=if(showAmber) GlassStyle.ACCENT else GlassStyle.LIGHT_INK))
            for(i in 0..60) {
                val t=i/60f
                sample!!.addPoint(StrokePoint(width*(0.06f+0.88f*t),height*(0.5f+0.2f*sin(t*2*PI.toFloat())),0.2f+0.8f*sin(t*PI.toFloat())))
            }
        }
        renderer.drawStroke(canvas,sample!!,1f)
    }
}

/** A bounded scratch pad using the same brush renderer as the artwork. */
class PreviewStrip(context: Context) : View(context) {
    private val renderer by lazy { ZoomableCanvasView(context) }
    private var spec = BrushSpec()
    private var sample = StrokeData(spec)
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var reveal = 1f
    private var animation: android.animation.ValueAnimator? = null
    private var drawing = false
    private var previousSample: StrokeData? = null
    private var pointer = -1
    private val stabilizer = LazyBrush()
    private var stabilized = false
    fun setStabilizerMode(mode: LazyBrush.Mode) { if(stabilizer.mode != mode) { stabilizer.mode=mode; replay() } }
    fun clear() { animation?.cancel(); reveal=1f; sample=StrokeData(spec.scaledForLocalScale(1f/density)); invalidate() }
    fun setStabilizer(enabled: Boolean, radius: Float) {
        if (stabilized == (enabled && radius > 0f) && stabilizer.radiusScreen == (if (enabled) radius else 0f)) return
        stabilized = enabled && radius > 0f
        stabilizer.radiusScreen = if (enabled) radius else 0f
        replay()
    }
    init { contentDescription = context.getString(R.string.preview_strip_a11y); isFocusable = true }
    fun setSpec(value: BrushSpec) { animation?.cancel(); reveal = 1f; spec = value; resetSample(); invalidate() }
    private fun resetSample() {
        sample = StrokeData(spec.scaledForLocalScale(1f / density))
        val rope = LazyBrush(if (stabilized) stabilizer.radiusScreen else 0f).also { it.mode=stabilizer.mode }
        for (i in 0..100) {
            val t = i / 100f
            val x = width*(0.08f+0.84f*t)
            val y = height*(0.5f + 0.22f*sin(t*2f*PI.toFloat()))
            if (i == 0) rope.begin(x,y)
            val xy = rope.feed(x,y)
            sample.addPoint(StrokePoint(xy[0],xy[1],0.12f + 0.88f*sin(t*PI.toFloat())))
        }
        if (stabilized) { sample.setPoints(LazyBrush.smoothPoints(sample.points)); sample.taper=LazyBrush.TAPER_FRACTION }
    }

    fun replay() {
        animation?.cancel(); resetSample()
        if (!Springs.enabled()) { reveal = 1f; invalidate(); return }
        animation = android.animation.ValueAnimator.ofFloat(0f,1f).apply {
            duration = 550; interpolator = android.view.animation.AccelerateDecelerateInterpolator()
            addUpdateListener { reveal = it.animatedValue as Float; invalidate() }; start()
        }
    }
    override fun onSizeChanged(w: Int,h: Int,oldw: Int,oldh: Int) { resetSample() }
    override fun onDraw(canvas: Canvas) {
        paint.color = 0xFFFFFCF6.toInt(); canvas.drawRoundRect(0f,0f,width.toFloat(),height.toFloat(),16*density,16*density,paint)
        paint.color = 0xFFE2DAD0.toInt()
        var x = 12*density
        while (x < width) { var y = 12*density; while (y < height) { canvas.drawCircle(x,y,0.65f*density,paint); y += 16*density }; x += 16*density }
        canvas.save(); canvas.clipRect(0f,0f,width*reveal,height.toFloat())
        renderer.drawStroke(canvas,sample,1f, if (stabilized && drawing && stabilizer.mode != LazyBrush.Mode.FINISH) LazyBrush.smoothPoints(sample.points) else null); canvas.restore()
    }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when(event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                previousSample=sample
                animation?.cancel(); reveal=1f; drawing=true; pointer=event.getPointerId(0)
                parent?.requestDisallowInterceptTouchEvent(true)
                sample=StrokeData(spec.scaledForLocalScale(1f/density)); stabilizer.begin(event.x,event.y); add(event,0)
            }
            MotionEvent.ACTION_MOVE -> { val i=event.findPointerIndex(pointer); if(drawing && i>=0) add(event,i) }
            MotionEvent.ACTION_UP -> { val i=event.findPointerIndex(pointer); if(i>=0) add(event,i); drawing=false; if (stabilized && sample.points.size > 1) { sample.setPoints(LazyBrush.smoothPoints(sample.points)); sample.taper=LazyBrush.TAPER_FRACTION }; stabilizer.end(); parent?.requestDisallowInterceptTouchEvent(false); performClick() }
            MotionEvent.ACTION_CANCEL -> { previousSample?.let { sample=it }; previousSample=null; stabilizer.end(); drawing=false; parent?.requestDisallowInterceptTouchEvent(false) }
        }
        invalidate(); return true
    }
    private fun add(e: MotionEvent,i: Int) {
        if(sample.points.size>=512) return
        val pressure=if(e.getToolType(i)==MotionEvent.TOOL_TYPE_STYLUS) e.getPressure(i).coerceIn(0f,1f) else 1f
        val xy = if (stabilized) stabilizer.feed(e.getX(i),e.getY(i)) else floatArrayOf(e.getX(i),e.getY(i))
        val last = sample.points.lastOrNull()
        if (last == null || last.x != xy[0] || last.y != xy[1]) sample.addPoint(StrokePoint(xy[0],xy[1],pressure))
    }
    override fun performClick(): Boolean { super.performClick(); return true }
    override fun onDetachedFromWindow() { animation?.cancel(); reveal = 1f; super.onDetachedFromWindow() }
}
