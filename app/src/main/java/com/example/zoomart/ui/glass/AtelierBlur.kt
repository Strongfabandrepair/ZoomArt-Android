package com.example.zoomart.ui.glass

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin, cross-API (API 26–36) fast StackBlur & cached frosted-backdrop builder.
 *
 * Pre-blurs the cropped impasto region behind floating cards on a 1/4-resolution
 * buffer once per layout change so child TextViews and Buttons stay 100% sharp
 * with zero per-frame blur cost.
 */
object AtelierBlur {

    private data class CacheKey(
        val width: Int,
        val height: Int,
        val cardLeft: Int,
        val cardTop: Int,
        val cardW: Int,
        val cardH: Int,
        val rootW: Int,
        val rootH: Int,
        val radius: Int,
    )

    private var cachedKey: CacheKey? = null
    private var cachedBitmap: Bitmap? = null

    internal fun clearCacheForTest() {
        cachedKey = null
        cachedBitmap = null
    }

    /**
     * Crops the exact CENTER_CROP region of [source] covered by `[cardLeft, cardTop, cardW, cardH]`
     * inside `[rootW, rootH]` onto a 1/4-resolution bitmap and applies in-place [stackBlur].
     */
    fun buildFrostedCardBackdrop(
        source: Bitmap,
        cardLeft: Int,
        cardTop: Int,
        cardW: Int,
        cardH: Int,
        rootW: Int,
        rootH: Int,
        blurRadius: Int = 22,
    ): Bitmap? {
        if (cardW <= 0 || cardH <= 0 || rootW <= 0 || rootH <= 0 || source.width <= 0 || source.height <= 0) {
            return null
        }
        val radius = blurRadius.coerceIn(2, 40)
        val key = CacheKey(source.width, source.height, cardLeft, cardTop, cardW, cardH, rootW, rootH, radius)
        val existing = cachedBitmap
        if (cachedKey == key && existing != null && !existing.isRecycled) {
            return existing
        }

        val scale = max(rootW.toFloat() / source.width, rootH.toFloat() / source.height)
        val dx = (rootW - source.width * scale) * 0.5f
        val dy = (rootH - source.height * scale) * 0.5f

        val srcLeft = ((cardLeft - dx) / scale).toInt().coerceIn(0, source.width - 1)
        val srcTop = ((cardTop - dy) / scale).toInt().coerceIn(0, source.height - 1)
        val srcRight = (((cardLeft + cardW) - dx) / scale).toInt().coerceIn(srcLeft + 1, source.width)
        val srcBottom = (((cardTop + cardH) - dy) / scale).toInt().coerceIn(srcTop + 1, source.height)

        val dstW = (cardW / 4).coerceIn(32, 320)
        val dstH = (cardH / 4).coerceIn(32, 480)

        val crop = Bitmap.createBitmap(
            source,
            srcLeft,
            srcTop,
            (srcRight - srcLeft).coerceAtLeast(1),
            (srcBottom - srcTop).coerceAtLeast(1),
        )
        val downscaled = Bitmap.createScaledBitmap(crop, dstW, dstH, true)
        if (crop !== downscaled && crop !== source) {
            crop.recycle()
        }
        val mutable = if (downscaled.isMutable && downscaled.config == Bitmap.Config.ARGB_8888) {
            downscaled
        } else {
            val copy = downscaled.copy(Bitmap.Config.ARGB_8888, true)
            if (downscaled !== source) downscaled.recycle()
            copy
        }
        stackBlur(mutable, radius)
        cachedKey = key
        cachedBitmap = mutable
        return mutable
    }

    /** In-place Mario Klingemann StackBlur on a mutable ARGB_8888 bitmap. */
    fun stackBlur(bitmap: Bitmap, radius: Int) {
        val r = radius.coerceAtLeast(1)
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 1 || h <= 1) return

        val pix = IntArray(w * h)
        bitmap.getPixels(pix, 0, w, 0, 0, w, h)

        val wm = w - 1
        val hm = h - 1
        val wh = w * h
        val div = r + r + 1

        val rArr = IntArray(wh)
        val gArr = IntArray(wh)
        val bArr = IntArray(wh)
        val vmin = IntArray(max(w, h))

        var divsum = (div + 1) shr 1
        divsum *= divsum
        val dv = IntArray(256 * divsum)
        for (i in dv.indices) {
            dv[i] = i / divsum
        }

        val stack = Array(div) { IntArray(3) }
        val r1 = r + 1

        var yw = 0
        var yi = 0
        for (y in 0 until h) {
            var rsum = 0; var gsum = 0; var bsum = 0
            var routsum = 0; var goutsum = 0; var boutsum = 0
            var rinsum = 0; var ginsum = 0; var binsum = 0

            for (i in -r..r) {
                val p = pix[yi + min(wm, max(i, 0))]
                val sir = stack[i + r]
                sir[0] = (p and 0xff0000) shr 16
                sir[1] = (p and 0x00ff00) shr 8
                sir[2] = p and 0x0000ff
                val rbs = r1 - abs(i)
                rsum += sir[0] * rbs
                gsum += sir[1] * rbs
                bsum += sir[2] * rbs
                if (i > 0) {
                    rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]
                } else {
                    routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2]
                }
            }
            var stackpointer = r
            for (x in 0 until w) {
                rArr[yi] = dv[rsum]
                gArr[yi] = dv[gsum]
                bArr[yi] = dv[bsum]

                rsum -= routsum; gsum -= goutsum; bsum -= boutsum
                val stackstart = stackpointer - r + div
                var sir = stack[stackstart % div]
                routsum -= sir[0]; goutsum -= sir[1]; boutsum -= sir[2]

                if (y == 0) {
                    vmin[x] = min(x + r + 1, wm)
                }
                val p = pix[yw + vmin[x]]
                sir[0] = (p and 0xff0000) shr 16
                sir[1] = (p and 0x00ff00) shr 8
                sir[2] = p and 0x0000ff

                rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]
                rsum += rinsum; gsum += ginsum; bsum += binsum

                stackpointer = (stackpointer + 1) % div
                sir = stack[stackpointer % div]
                routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2]
                rinsum -= sir[0]; ginsum -= sir[1]; binsum -= sir[2]
                yi++
            }
            yw += w
        }

        for (x in 0 until w) {
            var rsum = 0; var gsum = 0; var bsum = 0
            var routsum = 0; var goutsum = 0; var boutsum = 0
            var rinsum = 0; var ginsum = 0; var binsum = 0
            var yp = -r * w
            for (i in -r..r) {
                val idx = max(0, yp) + x
                val sir = stack[i + r]
                sir[0] = rArr[idx]; sir[1] = gArr[idx]; sir[2] = bArr[idx]
                val rbs = r1 - abs(i)
                rsum += rArr[idx] * rbs; gsum += gArr[idx] * rbs; bsum += bArr[idx] * rbs
                if (i > 0) {
                    rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]
                } else {
                    routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2]
                }
                if (i < hm) yp += w
            }
            yi = x
            var stackpointer = r
            for (y in 0 until h) {
                pix[yi] = (0xff shl 24) or (dv[rsum] shl 16) or (dv[gsum] shl 8) or dv[bsum]
                rsum -= routsum; gsum -= goutsum; bsum -= boutsum
                val stackstart = stackpointer - r + div
                var sir = stack[stackstart % div]
                routsum -= sir[0]; goutsum -= sir[1]; boutsum -= sir[2]

                if (x == 0) {
                    vmin[y] = min(y + r1, hm) * w
                }
                val p = x + vmin[y]
                sir[0] = rArr[p]; sir[1] = gArr[p]; sir[2] = bArr[p]
                rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]
                rsum += rinsum; gsum += ginsum; bsum += binsum

                stackpointer = (stackpointer + 1) % div
                sir = stack[stackpointer]
                routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2]
                rinsum -= sir[0]; ginsum -= sir[1]; binsum -= sir[2]
                yi += w
            }
        }
        bitmap.setPixels(pix, 0, w, 0, 0, w, h)
    }
}
