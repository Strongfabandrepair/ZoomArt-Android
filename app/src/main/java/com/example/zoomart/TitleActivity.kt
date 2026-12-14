package com.example.zoomart

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import com.example.zoomart.ui.StudioBackdrop
import com.example.zoomart.ui.glass.AtelierBlur
import com.example.zoomart.ui.glass.AtelierChromeDrawable
import com.example.zoomart.ui.glass.AtelierShaders
import com.example.zoomart.ui.glass.Brand
import com.example.zoomart.ui.glass.GlassStyle
import com.example.zoomart.ui.glass.Springs
import com.example.zoomart.ui.glass.StudioOverlayTokens

/**
 * Atelier Obsidian & Burnished Brass Title screen with 3 spatial depth planes:
 *  - Plane 1 (Z = 0dp): High-contrast impasto gold/copper/teal backdrop + gentle scroll parallax
 *  - Plane 2 (Z = 10dp): Cross-API StackBlur frosted smoked-glass card + 315° gold Fresnel rim
 *  - Plane 3 (Z = 14dp): Stardust-nebula infinity-pencil emblem + sculpted 3D gold ZoomArt wordmark
 */
class TitleActivity : AppCompatActivity() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var resumeButton: Button
    internal lateinit var frostedCard: FrostedCardLayout
        private set
    internal lateinit var heroEmblemView: ImageView
        private set
    internal lateinit var wordmarkView: AtelierWordmarkView
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val density = resources.displayMetrics.density
        val screenW = resources.displayMetrics.widthPixels

        val root = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            )
            clipChildren = false
            clipToPadding = false
            setBackgroundColor(Brand.BACKGROUND)
        }

        // Plane 1 (Far): Matte-obsidian impasto paint backdrop
        val backdropView = StudioBackdrop(this, impasto = true)
        root.addView(backdropView, FrameLayout.LayoutParams(-1, -1))

        val cardCornerDp = 20f
        val cardW = minOf((screenW * 0.86f).toInt(), (density * 468).toInt())

        // Plane 2 (Mid): Cross-API 60fps frosted smoked-glass card floating at Z = 10dp
        frostedCard = FrostedCardLayout(this, density, cardCornerDp) { root }.apply {
            val hPad = (density * 24).toInt()
            val vPad = (density * 26).toInt()
            setPadding(hPad, vPad, hPad, vPad)
            clipChildren = false
            clipToPadding = false
            GlassStyle.applySpatialElevation(this, GlassStyle.Z_MEDALLION, cornerRadiusDp = cardCornerDp, clipToOutline = false)
            layoutParams = FrameLayout.LayoutParams(cardW, FrameLayout.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.CENTER
            }
        }

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false
            clipToPadding = false
        }

        // Plane 3 (Near, Z = +4dp above card = 14dp): Stardust-nebula hero emblem + sculpted 3D wordmark
        heroEmblemView = ImageView(this).apply {
            setImageResource(R.drawable.zoomart_hero_nebula)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = getString(R.string.studio_mark_a11y)
            translationZ = 4f * density
            val iconW = minOf((cardW * 0.80f).toInt(), (density * 268).toInt())
            val iconH = (iconW * 0.75f).toInt()
            layoutParams = LinearLayout.LayoutParams(iconW, iconH).apply {
                bottomMargin = (density * 2).toInt()
            }
        }
        col.addView(heroEmblemView)

        wordmarkView = AtelierWordmarkView(this, density).apply {
            contentDescription = getString(R.string.app_name)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            translationZ = 4f * density
            val wmW = minOf((cardW * 0.84f).toInt(), (density * 260).toInt())
            val wmH = (wmW * (320f / 1200f)).toInt().coerceAtLeast((density * 54).toInt())
            layoutParams = LinearLayout.LayoutParams(wmW, wmH).apply {
                bottomMargin = (density * 4).toInt()
            }
        }
        col.addView(wordmarkView)

        val subtitle = TextView(this).apply {
            text = getString(R.string.brand_tagline)
            textSize = 14f
            gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            setTextColor(0xFFD6CBB8.toInt())
            letterSpacing = 0.015f
            setPadding(0, 0, 0, (density * 22).toInt())
        }
        col.addView(subtitle)

        val resumeBtn = brandButton(getString(R.string.resume_project), R.drawable.ic_resume) {
            openResume()
        }
        resumeButton = resumeBtn
        val newBtn = brandButton(getString(R.string.start_new), R.drawable.ic_new) {
            if (AppSettings.hasResumeableSession(this)) {
                androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle(R.string.new_drawing_confirm_title)
                    .setMessage(R.string.new_drawing_confirm_msg)
                    .setNegativeButton(R.string.cancel_action, null)
                    .setPositiveButton(R.string.start_new_confirm_btn) { _, _ -> openCanvas(resume = false) }
                    .show()
            } else openCanvas(resume = false)
        }
        val settingsBtn = brandButton(getString(R.string.settings_title), R.drawable.ic_settings) {
            startActivity(Intent(this, SettingsActivity::class.java))
            applyFadeTransition()
        }
        val studioBtn = brandButton(getString(R.string.project_library), R.drawable.ic_studio) {
            startActivity(Intent(this, ProjectLibraryActivity::class.java))
            applyFadeTransition()
        }
        val guideBtn = brandButton(getString(R.string.user_guide), R.drawable.ic_guide) {
            startActivity(Intent(this, UserGuideActivity::class.java))
            applyFadeTransition()
        }

        val menuButtons = listOf(resumeBtn, newBtn, settingsBtn, studioBtn, guideBtn)
        menuButtons.forEachIndexed { idx, b ->
            col.addView(
                b,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    if (idx > 0) topMargin = (density * 10).toInt()
                },
            )
        }

        resumeBtn.isEnabled = AppSettings.hasResumeableSession(this)
        resumeBtn.alpha = if (resumeBtn.isEnabled) 1f else 0.5f

        frostedCard.addView(col)
        root.addView(frostedCard)
        val page = ScrollView(this).apply {
            isFillViewport = true
            clipChildren = false
            clipToPadding = false
            addView(root)
            setOnScrollChangeListener { _, _, scrollY, _, _ ->
                if (Springs.enabled()) {
                    backdropView.translationY = -scrollY * 0.14f
                    heroEmblemView.translationY = -scrollY * 0.05f
                } else {
                    backdropView.translationY = 0f
                    heroEmblemView.translationY = 0f
                }
            }
        }
        setContentView(page)
        WindowInsetsSupport.apply(page)

        mainHandler.postDelayed({
            Springs.showPop(frostedCard)
            Springs.staggeredEntrance(menuButtons, stepMs = 35L, offsetDp = 12f)
        }, 50L)
    }

    /** Sleek 9dp rounded frosted-teal rectangle button with thin warm-gold icon & hairline border. */
    private fun brandButton(label: String, iconRes: Int, onClick: () -> Unit): Button =
        Button(this).apply {
            val density = resources.displayMetrics.density
            text = label
            textSize = 15f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            isAllCaps = false
            gravity = Gravity.CENTER
            setTextColor(GlassStyle.TEXT_PRIMARY)
            backgroundTintList = null
            background = AtelierChromeDrawable(
                AtelierChromeDrawable.Style.FROSTED_PILL,
                density,
                isOrnate = false,
                cornerDp = 9f,
            )
            GlassStyle.applySpatialElevation(this, 2f, cornerRadiusDp = 9f)
            val rawIcon = ContextCompat.getDrawable(this@TitleActivity, iconRes)?.mutate()
            if (rawIcon != null) {
                DrawableCompat.setTint(rawIcon, StudioOverlayTokens.ACCENT_GOLD)
                val sz = (density * 20).toInt()
                rawIcon.setBounds(0, 0, sz, sz)
                setCompoundDrawablesRelative(rawIcon, null, null, null)
                compoundDrawablePadding = (density * 10).toInt()
            }
            val hPad = (density * 18).toInt()
            val vPad = (density * 10).toInt()
            setPadding(hPad, vPad, hPad, vPad)
            minHeight = (density * 50).toInt()
            minimumHeight = (density * 50).toInt()
            Springs.attachPressFeedback(this)
            setOnClickListener {
                Springs.pulse(this)
                onClick()
            }
        }

    private fun applyFadeTransition() {
        overridePendingTransition(
            if (Springs.enabled()) android.R.anim.fade_in else 0,
            if (Springs.enabled()) android.R.anim.fade_out else 0,
        )
    }

    private fun openResume() {
        val intent = Intent(this, MainActivity::class.java)
        intent.putExtra("zoomart.mode", "resume")
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        startActivity(intent)
        applyFadeTransition()
    }

    override fun onResume() {
        super.onResume()
        if (::resumeButton.isInitialized) {
            resumeButton.isEnabled = AppSettings.hasResumeableSession(this)
            resumeButton.alpha = if (resumeButton.isEnabled) 1f else 0.5f
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun openCanvas(resume: Boolean) {
        val intent = Intent(this, MainActivity::class.java)
        intent.putExtra("zoomart.mode", if (resume) "resume" else "new")
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        startActivity(intent)
        applyFadeTransition()
    }

    @SuppressLint("SetTextI18n")
    private fun toast(msg: String?) {
        Toast.makeText(this, msg ?: "", Toast.LENGTH_SHORT).show()
    }

    /**
     * Cross-API frosted smoked-glass card: pre-blurs the aligned impasto crop via [AtelierBlur]
     * behind a smoked-charcoal tint and 315° gold specular Fresnel rim while leaving child views 100% sharp.
     */
    internal class FrostedCardLayout(
        context: Context,
        private val density: Float,
        private val cornerDp: Float,
        private val hostProvider: () -> View,
    ) : FrameLayout(context) {

        private val clipPath = Path()
        private val boundsF = RectF()
        private val dstRect = RectF()
        private val blurPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = 0xAB141210.toInt()
        }
        private val warmGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val rimDrawable = AtelierChromeDrawable(
            AtelierChromeDrawable.Style.FROSTED_CARD,
            density,
            isOrnate = false,
            cornerDp = cornerDp,
            borderOnly = true,
        )

        internal var hasFrostedBitmapForTest: Boolean = false
            private set

        init {
            setWillNotDraw(false)
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            boundsF.set(0f, 0f, w.toFloat(), h.toFloat())
            clipPath.rewind()
            val r = cornerDp * density
            clipPath.addRoundRect(boundsF, r, r, Path.Direction.CW)
            rimDrawable.setBounds(0, 0, w, h)
            warmGlowPaint.shader = if (w > 0 && h > 0) {
                RadialGradient(
                    w * 0.5f,
                    h * 0.28f,
                    maxOf(w, h) * 0.62f,
                    intArrayOf(0x2EF09446, 0x164EDCE6, Color.TRANSPARENT),
                    floatArrayOf(0f, 0.55f, 1f),
                    Shader.TileMode.CLAMP,
                )
            } else {
                null
            }
        }

        override fun onDraw(canvas: Canvas) {
            if (width <= 0 || height <= 0) return
            val host = hostProvider()
            val src = StudioBackdrop.loadImpastoBitmap(context)
            val blurred = if (src != null && host.width > 0 && host.height > 0) {
                AtelierBlur.buildFrostedCardBackdrop(
                    src,
                    left,
                    top,
                    width,
                    height,
                    host.width,
                    host.height,
                    blurRadius = 22,
                )
            } else {
                null
            }
            hasFrostedBitmapForTest = blurred != null

            canvas.save()
            canvas.clipPath(clipPath)
            if (blurred != null && !blurred.isRecycled) {
                dstRect.set(0f, 0f, width.toFloat(), height.toFloat())
                canvas.drawBitmap(blurred, null, dstRect, blurPaint)
            }
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), tintPaint)
            if (warmGlowPaint.shader != null) {
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), warmGlowPaint)
            }
            canvas.restore()

            rimDrawable.draw(canvas)
        }
    }

    /**
     * Renders the 3D sculpted brushed-gold ZoomArt wordmark with optional API 33+ AGSL
     * anisotropic metallic sheen (or geometric Canvas bevel fallback).
     */
    internal class AtelierWordmarkView(
        context: Context,
        private val density: Float,
    ) : View(context) {

        private val wordmarkBitmap: Bitmap? by lazy {
            runCatching {
                BitmapFactory.decodeResource(resources, R.drawable.zoomart_wordmark)
                    ?.takeIf { it.width > 16 && it.height > 16 }
            }.getOrNull()
        }
        private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val agslPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
        }
        private val fallbackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            textSize = 36f * density
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            setShadowLayer(4f * density, 0f, 2f * density, 0xCC000000.toInt())
        }
        private val dstRect = RectF()

        override fun onDraw(canvas: Canvas) {
            if (width <= 0 || height <= 0) return
            val bmp = wordmarkBitmap
            if (bmp != null) {
                val aspect = bmp.width.toFloat() / bmp.height.coerceAtLeast(1)
                var drawW = width.toFloat()
                var drawH = drawW / aspect
                if (drawH > height) {
                    drawH = height.toFloat()
                    drawW = drawH * aspect
                }
                val l = (width - drawW) * 0.5f
                val t = (height - drawH) * 0.5f
                dstRect.set(l, t, l + drawW, t + drawH)
                val sheen = AtelierShaders.createBrassSheenShader(drawW, drawH)
                if (sheen != null) {
                    val save = canvas.saveLayer(dstRect, null)
                    canvas.drawBitmap(bmp, null, dstRect, bmpPaint)
                    canvas.translate(l, t)
                    agslPaint.shader = sheen
                    canvas.drawRect(0f, 0f, drawW, drawH, agslPaint)
                    canvas.restoreToCount(save)
                } else {
                    canvas.drawBitmap(bmp, null, dstRect, bmpPaint)
                }
            } else {
                fallbackPaint.shader = LinearGradient(
                    0f, 0f, 0f, height.toFloat(),
                    intArrayOf(0xFFFCE4A6.toInt(), 0xFFD9A441.toInt(), 0xFF8C5E2A.toInt()),
                    floatArrayOf(0f, 0.55f, 1f),
                    Shader.TileMode.CLAMP,
                )
                val baseline = height * 0.5f - (fallbackPaint.ascent() + fallbackPaint.descent()) * 0.5f
                canvas.drawText(context.getString(R.string.app_name), width * 0.5f, baseline, fallbackPaint)
            }
        }
    }
}
