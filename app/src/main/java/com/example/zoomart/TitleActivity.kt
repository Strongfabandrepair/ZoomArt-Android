package com.example.zoomart

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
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
import com.example.zoomart.ui.glass.AtelierChromeDrawable
import com.example.zoomart.ui.glass.Brand
import com.example.zoomart.ui.glass.GlassStyle
import com.example.zoomart.ui.glass.Springs
import com.example.zoomart.ui.glass.StudioOverlayTokens

/**
 * Atelier Obsidian & Burnished Brass Title screen.
 * Hosts the impasto paint-splash backdrop, smoked frosted-glass card, hero
 * infinity-pencil emblem, brushed-gold wordmark, tagline, and 5 staggered
 * frosted teal-glass pill actions.
 */
class TitleActivity : AppCompatActivity() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var resumeButton: Button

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
            setBackgroundColor(Brand.BACKGROUND)
        }

        root.addView(StudioBackdrop(this, impasto = true), FrameLayout.LayoutParams(-1, -1))

        val cardCornerDp = 22f
        val cardW = minOf((screenW * 0.86f).toInt(), (density * 460).toInt())
        val card = FrameLayout(this).apply {
            val hPad = (density * 24).toInt()
            val vPad = (density * 26).toInt()
            setPadding(hPad, vPad, hPad, vPad)
            background = AtelierChromeDrawable(
                AtelierChromeDrawable.Style.FROSTED_CARD,
                density,
                isOrnate = false,
                cornerDp = cardCornerDp,
            )
            elevation = (12f * density)
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, width, height, cardCornerDp * density)
                }
            }
            layoutParams = FrameLayout.LayoutParams(cardW, FrameLayout.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.CENTER
            }
        }

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }

        // Hero infinity-pencil emblem (Nano Banana 3 transparent asset)
        val brandIcon = ImageView(this).apply {
            setImageResource(R.drawable.zoomart_icon_512)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = getString(R.string.studio_mark_a11y)
            val iconW = (density * 184).toInt()
            val iconH = (density * 136).toInt()
            layoutParams = LinearLayout.LayoutParams(iconW, iconH).apply {
                bottomMargin = (density * 8).toInt()
            }
        }
        col.addView(brandIcon)

        val title = TextView(this).apply {
            text = getString(R.string.app_name)
            textSize = 40f
            gravity = Gravity.CENTER
            setTextColor(StudioOverlayTokens.ACCENT_GOLD)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.02f
            setShadowLayer(6f * density, 0f, 2f * density, 0xCC000000.toInt())
            addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                if (v.height > 0 && v is TextView) {
                    v.paint.shader = LinearGradient(
                        0f, 0f, 0f, v.height.toFloat(),
                        intArrayOf(0xFFFBE6A8.toInt(), StudioOverlayTokens.ACCENT_BRASS, 0xFF9E6E2B.toInt()),
                        floatArrayOf(0f, 0.55f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                }
            }
            setPadding(0, 0, 0, (density * 4).toInt())
        }
        col.addView(title)

        val subtitle = TextView(this).apply {
            text = getString(R.string.brand_tagline)
            textSize = 14.5f
            gravity = Gravity.CENTER
            setTextColor(GlassStyle.TEXT_SECONDARY)
            setPadding(0, 0, 0, (density * 24).toInt())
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

        card.addView(col)
        root.addView(card)
        val page = ScrollView(this).apply {
            isFillViewport = true
            addView(root)
        }
        setContentView(page)
        WindowInsetsSupport.apply(page)

        // Spring the card & stagger the 5 frosted pill buttons in smoothly
        mainHandler.postDelayed({
            Springs.showPop(card)
            Springs.staggeredEntrance(menuButtons, stepMs = 35L, offsetDp = 12f)
        }, 50L)
    }

    /** Frosted teal-obsidian pill button with warm brushed-gold icon & brass hairline. */
    private fun brandButton(label: String, iconRes: Int, onClick: () -> Unit): Button =
        Button(this).apply {
            val density = resources.displayMetrics.density
            text = label
            textSize = 15.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            isAllCaps = false
            gravity = Gravity.CENTER
            setTextColor(GlassStyle.TEXT_PRIMARY)
            backgroundTintList = null
            background = AtelierChromeDrawable(
                AtelierChromeDrawable.Style.FROSTED_PILL,
                density,
                isOrnate = false,
                cornerDp = 24f,
            )
            val rawIcon = ContextCompat.getDrawable(this@TitleActivity, iconRes)?.mutate()
            if (rawIcon != null) {
                DrawableCompat.setTint(rawIcon, StudioOverlayTokens.ACCENT_GOLD)
                val sz = (density * 22).toInt()
                rawIcon.setBounds(0, 0, sz, sz)
                setCompoundDrawablesRelative(rawIcon, null, null, null)
                compoundDrawablePadding = (density * 10).toInt()
            }
            val hPad = (density * 18).toInt()
            val vPad = (density * 10).toInt()
            setPadding(hPad, vPad, hPad, vPad)
            minHeight = (density * 52).toInt()
            minimumHeight = (density * 52).toInt()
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
}
