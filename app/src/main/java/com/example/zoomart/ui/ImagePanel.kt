package com.example.zoomart.ui

import android.content.Context
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import com.example.zoomart.R
import com.example.zoomart.model.DrawingDocument
import com.example.zoomart.model.ImageDisplayFilter
import com.example.zoomart.ui.glass.GlassStyle
import com.example.zoomart.ui.glass.Springs

/**
 * P4.3 Image panel — controls for the CURRENT image (the selected one when
 * the Select tool holds it, else the most recently placed image of the
 * active layer — see DrawingViewModel.currentImage):
 *
 *  - Transparency 0-100% (per-image alpha at draw time; live preview, ONE
 *    undo step per slider drag, like layer opacity);
 *  - Lock image (locked images ignore select/move — draw over them
 *    freely); undoable;
 *  - TRACING MODE: one tap sets alpha 40% + locks the image + creates a
 *    fresh layer above the image layer and makes it active — ONE undoable
 *    command;
 *  - Display filter cycle: None -> Grayscale -> High contrast — a
 *    render-time ColorMatrix on the image paint ONLY (the bitmap data is
 *    untouched; UI-state, not serialized, not undoable);
 *  - a persistent note about bitmap blur at deep zoom (the audit's UI
 *    requirement).
 *
 * Every control carries a contentDescription for uiautomator.
 */
class ImagePanel(
    context: Context,
    private val view: ZoomableCanvasView,
    private val onChanged: () -> Unit = {},
) : LinearLayout(context) {

    private lateinit var infoLine: TextView
    private lateinit var alphaBar: SeekBar
    private lateinit var lockToggle: Button
    private lateinit var traceButton: Button
    private lateinit var displayButton: Button

    /** Pre-drag alpha of the transparency slider (records the undo "before"). */
    private var pendingAlphaStart: Float? = null

    private fun vm() = view.viewModel
    private fun doc(): DrawingDocument = vm().document

    init {
        orientation = VERTICAL
        // U-overhaul: transparent glass body — the shell provides the scrim
        setBackgroundColor(0x00000000)
        val d = resources.displayMetrics.density
        val pad = (d * 10).toInt()
        val minTap = (d * 48).toInt()
        setPadding(pad, pad, pad, pad)

        addView(TextView(context).apply {
            text = context.getString(R.string.image_panel_title)
            textSize = 16f
            setTextColor(GlassStyle.TEXT_PRIMARY)
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // which image the controls act on (kept in sync by refresh())
        infoLine = TextView(context).apply {
            textSize = 12f
            setTextColor(GlassStyle.TEXT_SECONDARY)
            contentDescription = context.getString(R.string.image_info_a11y)
        }
        addView(infoLine, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // ---- transparency 0-100% ----
        val alphaRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        alphaRow.addView(TextView(context).apply {
            text = context.getString(R.string.atelier_opacity)
            setTextColor(GlassStyle.TEXT_PRIMARY)
        }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 0.3f))
        alphaBar = SeekBar(context).apply {
            max = 100
            minimumHeight = minTap
            contentDescription = context.getString(R.string.image_trans_slider_a11y)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser) {
                        vm().currentImage()?.let { it.alpha = p / 100f } // live preview
                        view.requestSceneRepaint()
                    }
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {
                    pendingAlphaStart = vm().currentImage()?.alpha
                }
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    val img = vm().currentImage()
                    val before = pendingAlphaStart
                    pendingAlphaStart = null
                    // P4.3: ONE undoable step per drag (before -> released)
                    if (img != null && before != null) {
                        doc().setLayerImageAlpha(img, img.alpha, before)
                    }
                    onChanged()
                }
            })
        }
        alphaRow.addView(alphaBar, LayoutParams(0, minTap, 0.7f))
        addView(alphaRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // ---- lock / tracing / display filter ----
        val row = LinearLayout(context).apply { orientation = HORIZONTAL }
        lockToggle = Button(context).apply {
            textSize = 11f
            minWidth = 0
            minimumWidth = 0
            minimumHeight = minTap
            contentDescription = context.getString(R.string.image_lock_a11y)
            GlassStyle.button(this)
            setOnClickListener {
                val img = vm().currentImage()
                if (img == null) {
                    toastNoImage()
                } else {
                    doc().setImageLock(img, !img.locked)
                    refresh()
                    view.requestSceneRepaint()
                    onChanged()
                    Springs.pulse(this)
                }
            }
        }
        Springs.attachPressFeedback(lockToggle)
        row.addView(lockToggle, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        traceButton = Button(context).apply {
            text = context.getString(R.string.image_trace_label)
            textSize = 11f
            minWidth = 0
            minimumWidth = 0
            minimumHeight = minTap
            contentDescription = context.getString(R.string.image_trace_a11y)
            GlassStyle.button(this)
            setOnClickListener {
                val img = vm().currentImage()
                if (img == null) {
                    toastNoImage()
                } else {
                    vm().beginTracingMode(img)
                    refresh()
                    view.requestSceneRepaint()
                    onChanged()
                    Springs.pulse(this)
                    Toast.makeText(context,
                        context.getString(R.string.image_trace_toast),
                        Toast.LENGTH_SHORT).show()
                }
            }
        }
        Springs.attachPressFeedback(traceButton)
        row.addView(traceButton, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        displayButton = Button(context).apply {
            textSize = 11f
            minWidth = 0
            minimumWidth = 0
            minimumHeight = minTap
            contentDescription = context.getString(R.string.image_filter_a11y)
            GlassStyle.button(this)
            setOnClickListener {
                val img = vm().currentImage()
                if (img == null) {
                    toastNoImage()
                } else {
                    img.displayFilter = img.displayFilter.cycled()
                    refresh()
                    view.requestSceneRepaint()
                    Springs.pulse(this)
                }
            }
        }
        Springs.attachPressFeedback(displayButton)
        row.addView(displayButton, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // ---- the persistent bitmap note (subtle) ----
        addView(TextView(context).apply {
            text = context.getString(R.string.image_bitmap_note)
            textSize = 10f
            setTextColor(GlassStyle.TEXT_SECONDARY)
            contentDescription = context.getString(R.string.image_bitmap_a11y)
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        refresh()
    }

    private fun toastNoImage() {
        Toast.makeText(context,
            context.getString(R.string.image_none_toast),
            Toast.LENGTH_SHORT).show()
    }

    /** Restores any mid-drag opacity preview if the panel is closed before touch release. */
    fun cancelPendingDrag() {
        val before = pendingAlphaStart ?: return
        pendingAlphaStart = null
        vm().currentImage()?.let { it.alpha = before }
        refresh()
        view.requestSceneRepaint()
    }

    /** Syncs every control to the current image's state. */
    fun refresh() {
        val img = vm().currentImage()
        infoLine.text = when {
            img == null -> context.getString(R.string.image_none_yet)
            doc().selection.selectedImages.contains(img) -> context.getString(R.string.image_selected_fmt, img.path)
            else -> img.path
        }
        alphaBar.isEnabled = img != null
        alphaBar.progress = ((img?.alpha ?: 1f) * 100f).toInt().coerceIn(0, 100)
        lockToggle.text = context.getString(if (img?.locked == true) R.string.layer_unlock else R.string.layer_lock)
        traceButton.isEnabled = img != null
        displayButton.text = context.getString(
            when (img?.displayFilter ?: ImageDisplayFilter.NONE) {
                ImageDisplayFilter.NONE -> R.string.image_display_off
                ImageDisplayFilter.GRAYSCALE -> R.string.image_display_gray
                ImageDisplayFilter.HIGH_CONTRAST -> R.string.image_display_contrast
            }
        )
        displayButton.isEnabled = img != null
    }
}
