package com.example.zoomart.ui.glass

import android.graphics.Color
import android.graphics.drawable.GradientDrawable

/**
 * Semantic overlay tokens mapped directly onto ZoomArt's orbital brand identity
 * (BRAND_GUIDE.md, GlassStyle, Brand). Preserves existing palette & typography
 * while giving the Lagoon, Brush Puck, floating toolbars, and Custom Brush
 * Studio translucent glass depth over the infinite-zoom canvas.
 */
object StudioOverlayTokens {

    // ----- ZoomArt orbital brand anchors (from BRAND_GUIDE.md & GlassStyle) -----
    const val ORBIT_NAVY = Brand.BACKGROUND            // #111929
    const val ORBIT_VIOLET = 0xFF29233B.toInt()        // #29233B
    const val ORBIT_TEAL = 0xFF173039.toInt()          // #173039
    const val ACCENT_LAVENDER = 0xFFC7A1FF.toInt()     // #C7A1FF
    const val ACCENT_TEAL = 0xFF88DFD0.toInt()         // #88DFD0
    const val ACCENT_COPPER = 0xFFFFC38A.toInt()       // #FFC38A
    const val ACCENT_AMBER = GlassStyle.ACCENT         // #FFAD01
    const val ACCENT_AMBER_DEEP = GlassStyle.ACCENT_DEEP // #E0A000

    // ----- Floating chrome surfaces -----
    const val FLOATING_PANEL_BG = 0xEB1B2335.toInt()
    const val FLOATING_PANEL_TOP = 0xF021293C.toInt()
    const val FLOATING_PANEL_MID = 0xF0332945.toInt()
    const val FLOATING_PANEL_END = 0xF01C343B.toInt()
    const val PANEL_BORDER = 0x2EFFFFFF
    const val PANEL_BORDER_ACTIVE = 0xCCFFAD01.toInt()
    const val PANEL_HAIRLINE = GlassStyle.BORDER

    // ----- Corner Lagoon (Sketchbook Pro marking menu) -----
    const val LAGOON_SURFACE = 0xEC182032.toInt()
    const val LAGOON_WEDGE_IDLE = 0xDD21293C.toInt()
    const val LAGOON_WEDGE_HOVER = 0xF0352D4B.toInt()
    const val LAGOON_RING_ACCENT = ACCENT_AMBER
    const val LAGOON_RING_SECONDARY = ACCENT_TEAL
    const val LAGOON_BORDER = 0x3AFFFFFF
    const val LAGOON_DIVIDER = 0x33C7A1FF

    // ----- Floating Dual-Ring Brush Puck -----
    const val PUCK_SURFACE = 0xE8161E2F.toInt()
    const val PUCK_RING_OUTER = 0xCC21293C.toInt()
    const val PUCK_RING_INNER = 0xD829233B.toInt()
    const val PUCK_RING_ACTIVE = ACCENT_AMBER
    const val PUCK_RING_OPACITY = ACCENT_TEAL
    const val PUCK_RING_COLOR = ACCENT_LAVENDER
    const val PUCK_HUD_BG = 0xE6111929.toInt()

    // ----- Custom Brush Studio Modal -----
    const val STUDIO_MODAL_BG = 0xF6171F30.toInt()
    const val STUDIO_CARD_BG = 0xCC222B3F.toInt()
    const val STUDIO_SCRATCHPAD_BG = 0xFF131A29.toInt()
    const val STUDIO_TAB_ACTIVE = 0xFF332945.toInt()
    const val STUDIO_TAB_IDLE = 0x00000000

    // ----- Chips / States -----
    const val ACTIVE_CHIP_BG = 0x38FFAD01
    const val INACTIVE_CHIP_BG = 0xCC252E42.toInt()
    const val TEXT_PRIMARY = GlassStyle.TEXT_PRIMARY
    const val TEXT_SECONDARY = GlassStyle.TEXT_SECONDARY

    fun floatingPillBackground(density: Float, cornerDp: Float = 18f): GradientDrawable =
        GradientDrawable().apply {
            orientation = GradientDrawable.Orientation.LEFT_RIGHT
            colors = intArrayOf(FLOATING_PANEL_TOP, FLOATING_PANEL_MID, FLOATING_PANEL_END)
            cornerRadius = cornerDp * density
            setStroke(maxOf(1, density.toInt()), PANEL_BORDER)
        }

    fun verticalStripBackground(density: Float, cornerDp: Float = 16f): GradientDrawable =
        GradientDrawable().apply {
            orientation = GradientDrawable.Orientation.TOP_BOTTOM
            colors = intArrayOf(FLOATING_PANEL_TOP, FLOATING_PANEL_MID, FLOATING_PANEL_END)
            cornerRadius = cornerDp * density
            setStroke(maxOf(1, density.toInt()), PANEL_BORDER)
        }

    fun studioModalBackground(density: Float): GradientDrawable =
        GradientDrawable().apply {
            orientation = GradientDrawable.Orientation.TL_BR
            colors = intArrayOf(0xF7192234.toInt(), 0xF728213A.toInt(), 0xF7162A33.toInt())
            cornerRadius = 18f * density
            setStroke(maxOf(1, (density * 1.2f).toInt()), PANEL_BORDER)
        }

    fun studioCardBackground(density: Float, active: Boolean = false): GradientDrawable =
        GradientDrawable().apply {
            setColor(if (active) ACTIVE_CHIP_BG else STUDIO_CARD_BG)
            cornerRadius = 12f * density
            setStroke(
                maxOf(1, density.toInt()),
                if (active) PANEL_BORDER_ACTIVE else PANEL_HAIRLINE
            )
        }

    fun chipBackground(density: Float, active: Boolean, cornerDp: Float = 10f): GradientDrawable =
        GradientDrawable().apply {
            setColor(if (active) ACTIVE_CHIP_BG else INACTIVE_CHIP_BG)
            cornerRadius = cornerDp * density
            setStroke(
                maxOf(1, density.toInt()),
                if (active) PANEL_BORDER_ACTIVE else PANEL_HAIRLINE
            )
        }

    fun primaryActionBackground(density: Float): GradientDrawable =
        GradientDrawable().apply {
            orientation = GradientDrawable.Orientation.LEFT_RIGHT
            colors = intArrayOf(ACCENT_AMBER, ACCENT_COPPER)
            cornerRadius = 10f * density
        }

    fun swatchCircleBackground(fillColor: Int, density: Float, active: Boolean = false): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fillColor)
            setStroke(
                maxOf(2, (density * 2f).toInt()),
                if (active) ACCENT_AMBER else Color.argb(180, 255, 255, 255)
            )
        }
}
