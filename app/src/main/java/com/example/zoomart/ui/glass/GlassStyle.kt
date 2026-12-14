package com.example.zoomart.ui.glass

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.View
import android.widget.Button
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView

/** Base and legacy action colors. Current Atelier Gold & Teal identity is documented in BRAND_GUIDE.md. */
object Brand {
    /** Matte obsidian welcome/settings base (#0D0C0B); the drawing canvas remains separate. */
    const val BACKGROUND = 0xFF0D0C0B.toInt()
    /** Peacock teal accent (#1CA7B8). */
    const val BLUE = 0xFF1CA7B8.toInt()
    /** Deep teal enamel (#0E2D33). */
    const val BLUE_DARK = 0xFF0E2D33.toInt()
    /** Warm champagne-ivory primary text (#F3E7D2). */
    const val WHITE = 0xFFF3E7D2.toInt()
}

/**
 * Shared Atelier enamel surfaces, warm champagne-ivory text, and glowing copper/gold
 * selected-tool feedback.
 * The pale Atelier variant keeps brush previews distinct from dark enamel control surfaces.
 */
object GlassStyle {

    // ----- Atelier Obsidian & Teal Enamel chrome -----

    /** Smoked obsidian panel scrim: #121110 @ 90%. */
    const val SCRIM = 0xE6121110.toInt()

    /** Burnished brass hairline border: #D9A441 @ 45%. */
    const val BORDER = 0x73D9A441

    /** Warm champagne-ivory primary text & inactive icon strokes (#F3E7D2). */
    const val TEXT_PRIMARY = 0xFFF3E7D2.toInt()

    /** Warm parchment secondary (label/hint) text (#C7BBA6). */
    const val TEXT_SECONDARY = 0xFFC7BBA6.toInt()

    /** Recessed teal-enamel button fill (#16424A). */
    const val BUTTON_FILL = 0xFF16424A.toInt()

    /** Active button fill: burnished copper-amber (#C8652B). */
    const val BUTTON_ACTIVE = 0xFFC8652B.toInt()

    /** Luminous brushed gold accent #F3CF7A — selected/active icons, labels, thumbs, level number. */
    const val ACCENT = 0xFFF3CF7A.toInt()

    /** Burnished copper glow #F09446 — active gradient highlights & primary CTA. */
    const val ACCENT_DEEP = 0xFFF09446.toInt()

    /** Canonical luminous cyan icon color matching the Brush Puck slider arc (#4EDCE6). */
    const val ICON_CYAN = 0xFF4EDCE6.toInt()

    /** Disabled cyan icon tint (~40% alpha of ICON_CYAN). */
    const val ICON_CYAN_DISABLED = 0x664EDCE6

    // ----- light reading panels (warm Atelier parchment for Brush Atelier) -----

    /** Light panel fill (warm parchment). */
    const val LIGHT_PANEL = 0xFFF5EFE4.toInt()

    /** Light row card inside a light panel. */
    const val LIGHT_ROW = 0xFFFBF8F2.toInt()

    /** Espresso ink on light panels (#1B1815). */
    const val LIGHT_INK = 0xFF1B1815.toInt()

    /** Warm umber secondary ink on light panels (#534A3F). */
    const val LIGHT_INK_SECONDARY = 0xFF534A3F.toInt()

    /** 1px warm brass rule on light panels: #8C5E2A @ 14%. */
    const val LIGHT_BORDER = 0x248C5E2A

    /** Corner radius: compact Atelier bevel. */
    const val CORNER_DP = 14f

    /** Panel elevation. */
    const val ELEVATION_DP = 14f

    /** Stratified spatial Z-elevation hierarchy (dp). */
    const val Z_CANVAS = 0f
    const val Z_DOCKED_HUD = 6f
    const val Z_MEDALLION = 10f
    const val Z_FLOATING_PANEL = 14f
    const val Z_MODAL = 20f

    /** Deep obsidian-teal elevation shadow hues for API 28+ outlines. */
    const val SHADOW_AMBIENT = 0xCC061013.toInt()
    const val SHADOW_SPOT = 0xE6050D10.toInt()

    /** Backdrop blur radius (API 31+ subtle depth cue). */
    const val BLUR_DP = 5f

    /**
     * Applies stratified Z-elevation, crisp outline silhouettes, and tinted obsidian-teal
     * ambient/spot shadows (API 28+) so HUD chrome floats physically over the canvas.
     */
    fun applySpatialElevation(
        view: View,
        elevationDp: Float,
        cornerRadiusDp: Float = CORNER_DP,
        isCircle: Boolean = false,
        clipToOutline: Boolean = false,
    ) {
        val d = view.resources.displayMetrics.density
        view.elevation = elevationDp * d
        view.clipToOutline = clipToOutline
        view.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(v: View, outline: android.graphics.Outline) {
                if (v.width <= 0 || v.height <= 0) return
                if (isCircle) {
                    val side = minOf(v.width, v.height)
                    val left = (v.width - side) / 2
                    val top = (v.height - side) / 2
                    outline.setOval(left, top, left + side, top + side)
                } else {
                    outline.setRoundRect(0, 0, v.width, v.height, cornerRadiusDp * d)
                }
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            view.outlineAmbientShadowColor = SHADOW_AMBIENT
            view.outlineSpotShadowColor = SHADOW_SPOT
        }
    }

    /** Deep teal-slate enamel rounded panel background with responsive brass framing. */
    fun panelBackground(density: Float, ornate: Boolean = true): Drawable =
        AtelierChromeDrawable(AtelierChromeDrawable.Style.ENAMEL_CONTAINER, density, isOrnate = ornate, cornerDp = CORNER_DP)

    /** Light variant for reading panels (brush list) — warm Atelier parchment + subtle brass rule. */
    fun lightPanelBackground(density: Float): GradientDrawable =
        GradientDrawable().apply {
            orientation = GradientDrawable.Orientation.TL_BR
            colors = intArrayOf(0xFFF6F0E4.toInt(), 0xFFFBF7EF.toInt(), 0xFFEEF3F1.toInt())
            cornerRadius = CORNER_DP * density
            setStroke(maxOf(1, density.toInt()), LIGHT_BORDER)
        }

    /** Small rounded chip background (HUD, section labels). */
    fun chipBackground(density: Float, active: Boolean = false): Drawable =
        AtelierChromeDrawable(
            if (active) AtelierChromeDrawable.Style.ACTIVE_GLOW_PILL else AtelierChromeDrawable.Style.INACTIVE_CHIP,
            density,
            isOrnate = false,
            cornerDp = CORNER_DP * 0.55f,
        )

    /** The drag handle's grip pill (warm muted brass bar). */
    fun gripBackground(density: Float): GradientDrawable =
        GradientDrawable().apply {
            setColor(0x88D9A441.toInt())
            cornerRadius = 1.5f * density
        }

    /** Deep teal enamel button with burnished brass hairline (48dp+ targets preserved). */
    fun button(b: Button) {
        val d = b.resources.displayMetrics.density
        b.backgroundTintList = null
        b.background = AtelierChromeDrawable(
            AtelierChromeDrawable.Style.INACTIVE_CHIP,
            d,
            isOrnate = false,
            cornerDp = 10f,
        )
        b.setTextColor(TEXT_PRIMARY)
        b.isAllCaps = false
    }

    /**
     * Line-icon button restyle: TRANSPARENT background (the strip is one
     * bar, not per-button chips), warm ivory stroke icon; [active] tints the
     * icon brushed gold. Press feedback stays in Springs.
     */
    fun iconButton(b: ImageButton, active: Boolean = false) {
        b.backgroundTintList = ColorStateList.valueOf(Color.TRANSPARENT)
        b.setColorFilter(ICON_CYAN)
        b.alpha = if (b.isEnabled) 1f else 0.40f
        b.scaleType = ImageView.ScaleType.CENTER_INSIDE
    }

    /** Light-on-dark restyle for a text view. */
    fun text(t: TextView, secondary: Boolean = false) {
        t.setTextColor(if (secondary) TEXT_SECONDARY else TEXT_PRIMARY)
    }

    /**
     * TRUE backdrop blur — API 31+ only on the canvas snapshot host.
     * Falls back cleanly to scrim-only glass on API 26-30 or Robolectric.
     */
    fun applyBackdropBlur(view: View, radiusPx: Float): Boolean {
        if (Build.VERSION.SDK_INT < 31) return false
        return try {
            view.setRenderEffect(
                RenderEffect.createBlurEffect(radiusPx, radiusPx, Shader.TileMode.CLAMP))
            true
        } catch (t: Throwable) {
            false
        }
    }

    /** Strips any previously applied backdrop blur. */
    fun clearBackdropBlur(view: View) {
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                view.setRenderEffect(null)
            } catch (_: Throwable) {
            }
        }
    }

    /** Convenience: scrims a color's RGB channels toward white by [amount] 0..1. */
    fun towardWhite(color: Int, amount: Float): Int {
        val a = (amount.coerceIn(0f, 1f))
        val r = Color.red(color) + ((255 - Color.red(color)) * a).toInt()
        val g = Color.green(color) + ((255 - Color.green(color)) * a).toInt()
        val b = Color.blue(color) + ((255 - Color.blue(color)) * a).toInt()
        return Color.argb(255, r, g, b)
    }

    /** Trigger a short selection haptic tap (tool toggles, panel opens, etc). */
    fun selectionTap(context: Context) {
        try {
            if (android.provider.Settings.System.getInt(context.contentResolver,
                    android.provider.Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) == 0) return
            val vib = context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                vib.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(10)
            }
        } catch (_: Throwable) { /* haptics not available on this device */ }
    }

    /** Trigger a light press haptic (button down). */
    fun pressTap(context: Context) {
        try {
            if (android.provider.Settings.System.getInt(context.contentResolver,
                    android.provider.Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) == 0) return
            val vib = context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                vib.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(5)
            }
        } catch (_: Throwable) { /* haptics not available on this device */ }
    }
}
