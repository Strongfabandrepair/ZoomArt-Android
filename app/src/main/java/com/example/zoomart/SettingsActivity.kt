package com.example.zoomart

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.CompoundButton
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.zoomart.model.BrushPresets
import com.example.zoomart.ui.glass.AtelierChromeDrawable
import com.example.zoomart.ui.glass.Brand
import com.example.zoomart.ui.glass.GlassStyle
import com.example.zoomart.ui.glass.Springs
import com.example.zoomart.ui.glass.StudioOverlayTokens

/**
 * v0.7.0 settings screen. Lets the user configure the app before opening
 * a canvas:
 *
 *   • Default brush preset (applies to new canvases)
 *   • Auto-hide panels while drawing (on/off)
 *   • Autosave interval (15s / 30s / 60s / off)
 *
 * Values persist to SharedPreferences via [AppSettings] and are read by
 * MainActivity when the canvas launches.
 */
class SettingsActivity : AppCompatActivity() {

    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var presetLabel: TextView
    private lateinit var autosaveLabel: TextView
    private lateinit var autoHideValueLabel: TextView
    private lateinit var dockOrientValueLabel: TextView

    private var brushIndex = 0
    private var autosaveMs = 15_000L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        brushIndex = AppSettings.getBrushPresetIndex(this)
        autosaveMs = AppSettings.getAutosaveMs(this)

        val density = resources.displayMetrics.density
        val screenW = resources.displayMetrics.widthPixels

        val root = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Brand.BACKGROUND)
        }

        root.addView(com.example.zoomart.ui.StudioBackdrop(this, impasto = true),FrameLayout.LayoutParams(-1,-1))
        // Responsive smoked-glass Atelier card.
        val cardW = minOf((screenW * 0.88f).toInt(), (density * 560).toInt())
        val card = FrameLayout(this).apply {
            val pad = (density * 24).toInt()
            setPadding(pad, pad, pad, pad)
            background = AtelierChromeDrawable(
                AtelierChromeDrawable.Style.FROSTED_CARD,
                density,
                isOrnate = false,
                cornerDp = 22f,
            )
            elevation = (12f * density)
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) {
                    outline.setRoundRect(0, 0, width, height, 22f * density)
                }
            }
            val lp = FrameLayout.LayoutParams(cardW, FrameLayout.LayoutParams.WRAP_CONTENT)
            lp.gravity = Gravity.CENTER
            layoutParams = lp
        }

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setGravity(Gravity.CENTER)
        }

        val title = TextView(this).apply {
            text = getString(R.string.settings_title)
            textSize = 28f
            setTextColor(StudioOverlayTokens.ACCENT_GOLD)
            typeface = android.graphics.Typeface.create(
                android.graphics.Typeface.SANS_SERIF, android.graphics.Typeface.BOLD)
            setPadding(0, 0, 0, (density * 24).toInt())
        }
        col.addView(title)

        // ----- default brush preset -----
        col.addView(sectionRow(getString(R.string.default_brush), BrushPresets.all[brushIndex].first))
        val presetRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setGravity(Gravity.CENTER) }
        presetLabel = TextView(this).apply {
            text = BrushPresets.all[brushIndex].first
            setTextColor(GlassStyle.TEXT_PRIMARY)
            textSize = 14f
        }
        val prevBtn = smallButton("‹", getString(R.string.prev_option)) {
            brushIndex = (brushIndex - 1 + BrushPresets.all.size) % BrushPresets.all.size; refreshPreset()
        }
        val nextBtn = smallButton("›", getString(R.string.next_option)) {
            brushIndex = (brushIndex + 1) % BrushPresets.all.size; refreshPreset()
        }
        presetRow.addView(prevBtn)
        presetRow.addView(presetLabel)
        presetRow.addView(nextBtn)
        col.addView(presetRow)
        col.addView(spacer())

        // ----- auto-hide toggle -----
        val autoHideHeader = sectionRow(
            getString(R.string.auto_hide_panels),
            getString(if (AppSettings.getAutoHide(this)) R.string.on_label else R.string.off_label),
        )
        autoHideValueLabel = autoHideHeader.getChildAt(1) as TextView
        col.addView(autoHideHeader)
        val autoHideRow = toggleRow(getString(R.string.auto_hide_short), AppSettings.getAutoHide(this)) { checked ->
            AppSettings.putAutoHide(this, checked)
            refreshAutohideLabel(checked)
        }
        col.addView(autoHideRow)
        col.addView(spacer())

        // ----- autosave interval -----
        col.addView(toggleRow(getString(R.string.draw_with_finger), AppSettings.getFingerDrawing(this)) {
            AppSettings.putFingerDrawing(this, it)
        })
        col.addView(spacer())

        col.addView(sectionRow(getString(R.string.autosave_interval), autosaveMsLabel(autosaveMs)))
        val autosaveRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        autosaveLabel = TextView(this).apply {
            text = autosaveMsLabel(autosaveMs)
            setTextColor(GlassStyle.TEXT_PRIMARY)
            textSize = 14f
        }
        val asPrev = smallButton("‹", getString(R.string.prev_option)) {
            autosaveMs = when (autosaveMs) {
                15_000L -> 0L
                30_000L -> 15_000L
                60_000L -> 30_000L
                else -> 60_000L
            }
            AppSettings.putAutosaveMs(this, autosaveMs)
            autosaveLabel.text = autosaveMsLabel(autosaveMs)
        }
        val asNext = smallButton("›", getString(R.string.next_option)) {
            autosaveMs = when (autosaveMs) {
                0L -> 15_000L
                15_000L -> 30_000L
                30_000L -> 60_000L
                else -> 0L
            }
            AppSettings.putAutosaveMs(this, autosaveMs)
            autosaveLabel.text = autosaveMsLabel(autosaveMs)
        }
        autosaveRow.addView(asPrev)
        autosaveRow.addView(autosaveLabel)
        autosaveRow.addView(asNext)
        col.addView(autosaveRow)
        col.addView(spacer(heightDp = 24f))

        // ----- dock orientation -----
        val dockHeader = sectionRow(
            getString(R.string.dock_orientation),
            getString(if (AppSettings.getDockOrientation(this) == 0) R.string.orientation_horizontal else R.string.orientation_vertical),
        )
        dockOrientValueLabel = dockHeader.getChildAt(1) as TextView
        col.addView(dockHeader)
        val dockOrientRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setGravity(Gravity.CENTER) }
        val dockLabel = TextView(this).apply {
            text = getString(if (AppSettings.getDockOrientation(this@SettingsActivity) == 0) R.string.orientation_horizontal else R.string.orientation_vertical)
            setTextColor(GlassStyle.TEXT_PRIMARY)
            textSize = 14f
        }
        val dockPrev = smallButton("‹", getString(R.string.prev_option)) {
            val cur = AppSettings.getDockOrientation(this)
            val nxt = if (cur == 0) 1 else 0
            AppSettings.putDockOrientation(this, nxt)
            val labelText = getString(if (nxt == 0) R.string.orientation_horizontal else R.string.orientation_vertical)
            dockLabel.text = labelText
            dockOrientValueLabel.text = labelText
        }
        val dockNext = smallButton("›", getString(R.string.next_option)) {
            val cur = AppSettings.getDockOrientation(this)
            val nxt = if (cur == 0) 1 else 0
            AppSettings.putDockOrientation(this, nxt)
            val labelText = getString(if (nxt == 0) R.string.orientation_horizontal else R.string.orientation_vertical)
            dockLabel.text = labelText
            dockOrientValueLabel.text = labelText
        }
        dockOrientRow.addView(dockPrev)
        dockOrientRow.addView(dockLabel)
        dockOrientRow.addView(dockNext)
        col.addView(dockOrientRow)
        col.addView(spacer())

        // ----- corner lagoon & floating puck -----
        col.addView(toggleRow(getString(R.string.mirror_lagoon), AppSettings.getLagoonMirrored(this)) {
            AppSettings.putLagoonMirrored(this, it)
        })
        col.addView(toggleRow(getString(R.string.show_brush_puck), AppSettings.getShowBrushPuck(this)) {
            AppSettings.putShowBrushPuck(this, it)
        })
        col.addView(spacer())

        // ----- customize toolbars & HUD -----
        val customizeHudBtn = glassButton(getString(R.string.customize_hud_btn)) {
            com.example.zoomart.ui.HudCustomizeModal.showDialog(this)
        }
        col.addView(customizeHudBtn)
        col.addView(spacer())

        // ----- done button -----
        val doneBtn = glassButton(getString(R.string.done_action)) {
            setResult(RESULT_OK)
            finish()
            overridePendingTransition(
                if (Springs.enabled()) android.R.anim.fade_in else 0,
                if (Springs.enabled()) android.R.anim.fade_out else 0,
            )
        }
        col.addView(doneBtn)

        card.addView(col)
        root.addView(card)
        setContentView(android.widget.ScrollView(this).apply {
            isFillViewport = true
            addView(root)
            WindowInsetsSupport.apply(this)
        })

        mainHandler.postDelayed({
            Springs.showPop(card)
        }, 50L)
    }

    private fun refreshPreset() {
        AppSettings.putBrushPresetIndex(this, brushIndex)
        presetLabel.text = BrushPresets.all[brushIndex].first
    }

    private fun refreshAutohideLabel(checked: Boolean) {
        if (::autoHideValueLabel.isInitialized) {
            autoHideValueLabel.text = getString(if (checked) R.string.on_label else R.string.off_label)
        }
    }

    private fun sectionRow(label: String, value: String): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setGravity(Gravity.CENTER_VERTICAL)
        }
        row.addView(TextView(this).apply {
            text = label
            setTextColor(GlassStyle.TEXT_PRIMARY)
            textSize = 15f
            setPadding(0, 0, (resources.displayMetrics.density * 8).toInt(), 0)
        }, LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.6f))
        row.addView(TextView(this).apply {
            text = value
            setTextColor(GlassStyle.TEXT_SECONDARY)
            textSize = 15f
        }, LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.4f))
        val p = resources.displayMetrics.density
        row.setPadding(0, (p * 6).toInt(), 0, (p * 6).toInt())
        return row
    }

    private fun toggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setGravity(Gravity.CENTER_VERTICAL)
        }
        row.addView(TextView(this).apply {
            text = label
            setTextColor(GlassStyle.TEXT_PRIMARY)
            textSize = 15f
        }, LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.7f))
        val sw = Switch(this).apply {
            isChecked = checked
            contentDescription = label
            minimumHeight = (resources.displayMetrics.density * 48).toInt()
            thumbTintList = android.content.res.ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(StudioOverlayTokens.ACCENT_GOLD, GlassStyle.TEXT_SECONDARY),
            )
            trackTintList = android.content.res.ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(StudioOverlayTokens.ACCENT_COPPER_DEEP, StudioOverlayTokens.ORBIT_VIOLET),
            )
            setOnCheckedChangeListener { _, c ->
                Springs.tick(this)
                onChange(c)
            }
        }
        row.addView(sw, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        val p = resources.displayMetrics.density
        row.setPadding(0, (p * 6).toInt(), 0, (p * 6).toInt())
        return row
    }

    private fun smallButton(label: String, desc: String, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            textSize = 18f
            contentDescription = desc
            GlassStyle.button(this)
            setTextColor(StudioOverlayTokens.ICON_CYAN)
            Springs.attachPressFeedback(this)
            setOnClickListener { onClick() }
            val minTap = (resources.displayMetrics.density * 48).toInt()
            minimumWidth = minTap
            minimumHeight = minTap
            minWidth = minTap
            minHeight = minTap
            setPadding((resources.displayMetrics.density * 10).toInt(), 0,
                (resources.displayMetrics.density * 10).toInt(), 0)
        }

    private fun glassButton(label: String, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            textSize = 16f
            GlassStyle.button(this)
            setTextColor(StudioOverlayTokens.ICON_CYAN)
            Springs.attachPressFeedback(this)
            setOnClickListener { onClick() }
            val minTap = (resources.displayMetrics.density * 48).toInt()
            minimumHeight = minTap
            minHeight = minTap
            setAllCaps(false)
        }

    private fun spacer(heightDp: Float = 12f): View =
        View(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (resources.displayMetrics.density * heightDp).toInt())
        }

    private fun autosaveMsLabel(ms: Long): String = when (ms) {
        0L -> getString(R.string.autosave_off)
        15_000L -> getString(R.string.autosave_15s)
        30_000L -> getString(R.string.autosave_30s)
        60_000L -> getString(R.string.autosave_60s)
        else -> getString(R.string.autosave_ms_fmt, ms.toInt())
    }

    @SuppressLint("SetTextI18n")
    private fun toast(msg: String?) {
        Toast.makeText(this, msg ?: "", Toast.LENGTH_SHORT).show()
    }
}
