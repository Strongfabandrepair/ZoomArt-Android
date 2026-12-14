package com.example.zoomart.ui.glass

import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable

/**
 * Semantic overlay tokens mapped directly onto ZoomArt's Atelier Obsidian,
 * Deep Teal Enamel, Peacock Teal, and Burnished Brass/Copper identity.
 */
object StudioOverlayTokens {

    // ----- ZoomArt Atelier Gold & Teal brand anchors -----
    const val ORBIT_NAVY = Brand.BACKGROUND            // #0D0C0B (obsidian base)
    const val ORBIT_VIOLET = 0xFF16424A.toInt()        // #16424A (teal enamel mid)
    const val ORBIT_TEAL = 0xFF0E2D33.toInt()          // #0E2D33 (deep teal enamel)
    const val ACCENT_LAVENDER = 0xFFD9A441.toInt()     // #D9A441 (brushed brass)
    const val ACCENT_TEAL = 0xFF1CA7B8.toInt()         // #1CA7B8 (peacock teal)
    const val PEACOCK_GLOW = GlassStyle.ICON_CYAN        // #4EDCE6 (luminous peacock cyan)
    const val ICON_CYAN = GlassStyle.ICON_CYAN           // #4EDCE6 (canonical HUD & app icon cyan)
    const val ICON_CYAN_DISABLED = GlassStyle.ICON_CYAN_DISABLED // #664EDCE6 (40% alpha disabled cyan)
    const val ACCENT_BRASS = 0xFFD9A441.toInt()        // #D9A441 (burnished brass)
    const val ACCENT_GOLD = 0xFFF3CF7A.toInt()         // #F3CF7A (luminous gold highlight)
    const val BRASS_ANTIQUE = 0xFF8C5E2A.toInt()       // #8C5E2A (antique brass shadow)
    const val ACCENT_COPPER = 0xFFF09446.toInt()       // #F09446 (amber/copper glow)
    const val ACCENT_COPPER_DEEP = 0xFFC8652B.toInt()  // #C8652B (burnished copper)
    const val ACCENT_AMBER = GlassStyle.ACCENT         // #F3CF7A
    const val ACCENT_AMBER_DEEP = ACCENT_COPPER_DEEP   // #C8652B

    // ----- Floating chrome surfaces -----
    const val FLOATING_PANEL_BG = 0xF00E2D33.toInt()
    const val FLOATING_PANEL_TOP = 0xF2143A42.toInt()
    const val FLOATING_PANEL_MID = 0xF20E2D33.toInt()
    const val FLOATING_PANEL_END = 0xF50A2126.toInt()
    const val PANEL_BORDER = 0xCCD9A441.toInt()
    const val PANEL_BORDER_ACTIVE = 0xFFF3CF7A.toInt()
    const val PANEL_HAIRLINE = 0x6E8C5E2A

    // ----- Corner Lagoon (Sketchbook Pro marking menu) -----
    const val LAGOON_SURFACE = 0xF20A2126.toInt()
    const val LAGOON_WEDGE_IDLE = 0xE20E2D33.toInt()
    const val LAGOON_WEDGE_HOVER = 0xEE8F3D18.toInt()
    const val LAGOON_RING_ACCENT = ACCENT_GOLD
    const val LAGOON_RING_SECONDARY = PEACOCK_GLOW
    const val LAGOON_BORDER = 0xCCD9A441.toInt()
    const val LAGOON_DIVIDER = 0x55D9A441

    // ----- Floating Dual-Ring Brush Medallion Puck -----
    const val PUCK_SURFACE = 0xEE0B2429.toInt()
    const val PUCK_RING_OUTER = 0xCC16424A.toInt()
    const val PUCK_RING_INNER = 0xD80A2126.toInt()
    const val PUCK_RING_ACTIVE = ACCENT_GOLD
    const val PUCK_RING_OPACITY = ICON_CYAN
    const val PUCK_RING_COLOR = ACCENT_BRASS
    const val PUCK_HUD_BG = 0xEB0E2D33.toInt()

    // ----- Custom Brush Studio Modal -----
    const val STUDIO_MODAL_BG = 0xF70A2126.toInt()
    const val STUDIO_CARD_BG = 0xD8113138.toInt()
    const val STUDIO_SCRATCHPAD_BG = 0xFF0D181B.toInt()
    const val STUDIO_TAB_ACTIVE = 0xFF16424A.toInt()
    const val STUDIO_TAB_IDLE = 0x00000000

    // ----- Chips / States -----
    const val ACTIVE_CHIP_BG = 0xE6C8652B.toInt()
    const val INACTIVE_CHIP_BG = 0xD80E2D33.toInt()
    const val TEXT_PRIMARY = GlassStyle.TEXT_PRIMARY
    const val TEXT_SECONDARY = GlassStyle.TEXT_SECONDARY

    fun floatingPillBackground(density: Float, cornerDp: Float = 16f, ornate: Boolean = true): Drawable =
        AtelierChromeDrawable(AtelierChromeDrawable.Style.ENAMEL_CONTAINER, density, isOrnate = ornate, cornerDp = cornerDp)

    fun verticalStripBackground(density: Float, cornerDp: Float = 16f, ornate: Boolean = true): Drawable =
        AtelierChromeDrawable(AtelierChromeDrawable.Style.ENAMEL_CONTAINER, density, isOrnate = ornate, cornerDp = cornerDp)

    fun studioModalBackground(density: Float, ornate: Boolean = true): Drawable =
        AtelierChromeDrawable(AtelierChromeDrawable.Style.ENAMEL_CONTAINER, density, isOrnate = ornate, cornerDp = 18f)

    fun studioCardBackground(density: Float, active: Boolean = false): Drawable =
        AtelierChromeDrawable(
            if (active) AtelierChromeDrawable.Style.ACTIVE_GLOW_PILL else AtelierChromeDrawable.Style.INACTIVE_CHIP,
            density,
            isOrnate = false,
            cornerDp = 12f,
        )

    fun chipBackground(density: Float, active: Boolean, cornerDp: Float = 10f): Drawable =
        AtelierChromeDrawable(
            if (active) AtelierChromeDrawable.Style.ACTIVE_GLOW_PILL else AtelierChromeDrawable.Style.INACTIVE_CHIP,
            density,
            isOrnate = false,
            cornerDp = cornerDp,
        )

    fun recessedWellBackground(density: Float, cornerDp: Float = 10f): Drawable =
        AtelierChromeDrawable(
            AtelierChromeDrawable.Style.RECESSED_WELL,
            density,
            isOrnate = false,
            cornerDp = cornerDp,
        )

    fun sculptedPillBackground(density: Float, ornate: Boolean = true, cornerDp: Float = 11f): Drawable =
        AtelierChromeDrawable(
            AtelierChromeDrawable.Style.SCULPTED_PILL,
            density,
            isOrnate = ornate,
            cornerDp = cornerDp,
        )

    fun primaryActionBackground(density: Float): GradientDrawable =
        GradientDrawable().apply {
            orientation = GradientDrawable.Orientation.LEFT_RIGHT
            colors = intArrayOf(ACCENT_GOLD, ACCENT_COPPER)
            cornerRadius = 10f * density
            setStroke(maxOf(1, density.toInt()), ACCENT_GOLD)
        }

    fun swatchCircleBackground(fillColor: Int, density: Float, active: Boolean = false): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fillColor)
            setStroke(
                maxOf(2, (density * 2f).toInt()),
                if (active) ACCENT_GOLD else ACCENT_BRASS
            )
        }
}
