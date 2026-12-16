package com.example.zoomart.ui

import android.content.ComponentCallbacks2
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Color
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.LruCache
import com.example.zoomart.model.GrainTexture
import java.lang.ref.WeakReference
import java.util.Random
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Procedural seamless paper/grain texture cache and custom alpha stamp
 * registry for the Custom Brush Studio dual-texture stamp pipeline.
 *
 * Shader & gradient caches are thread-local so background tile rasterizers and
 * the UI thread never contend on mutable Shader local matrices.
 */
object BrushTextureCache {

    private const val TILE_SIZE = 128
    private const val MAX_GRAIN_SHADERS = 48
    private const val MAX_SOFT_DAB_GRADIENTS = 128

    private data class GrainShaderKey(
        val texture: GrainTexture,
        val rgb: Int,
        val depthBucket: Int,
        val contrastBucket: Int,
    )

    private data class SoftDabKey(
        val rgb: Int,
        val alpha: Int,
        val hardnessBucket: Int,
    )

    private val cacheLock = Any()
    private val trimGeneration = AtomicLong(0L)
    private val grainCache = HashMap<GrainTexture, Bitmap>()
    private val customStamps = LinkedHashMap<String, Bitmap>()
    private val registeredGrainCaches = ArrayList<WeakReference<LruCache<GrainShaderKey, BitmapShader>>>()
    private val registeredSoftDabCaches = ArrayList<WeakReference<LruCache<SoftDabKey, RadialGradient>>>()

    private val grainShaderThreadCache = object : ThreadLocal<LruCache<GrainShaderKey, BitmapShader>>() {
        override fun initialValue(): LruCache<GrainShaderKey, BitmapShader> {
            val lru = LruCache<GrainShaderKey, BitmapShader>(MAX_GRAIN_SHADERS)
            synchronized(cacheLock) {
                registeredGrainCaches.add(WeakReference(lru))
            }
            return lru
        }
    }

    private val softDabThreadCache = object : ThreadLocal<LruCache<SoftDabKey, RadialGradient>>() {
        override fun initialValue(): LruCache<SoftDabKey, RadialGradient> {
            val lru = LruCache<SoftDabKey, RadialGradient>(MAX_SOFT_DAB_GRADIENTS)
            synchronized(cacheLock) {
                registeredSoftDabCaches.add(WeakReference(lru))
            }
            return lru
        }
    }

    private val hsvScratch = object : ThreadLocal<FloatArray>() {
        override fun initialValue(): FloatArray = FloatArray(3)
    }

    private val grainShaderHitsCounter = AtomicLong(0L)
    private val grainShaderMissesCounter = AtomicLong(0L)
    private val softDabHitsCounter = AtomicLong(0L)
    private val softDabMissesCounter = AtomicLong(0L)

    val grainShaderHits: Long get() = grainShaderHitsCounter.get()
    val grainShaderMisses: Long get() = grainShaderMissesCounter.get()
    val softDabHits: Long get() = softDabHitsCounter.get()
    val softDabMisses: Long get() = softDabMissesCounter.get()

    fun grainShaderCacheSize(): Int = grainShaderThreadCache.get()!!.size()

    fun softDabCacheSize(): Int = softDabThreadCache.get()!!.size()

    /** Clears dynamically created grain shaders and soft-dab gradients across all worker threads. */
    fun clearDynamicCaches() {
        synchronized(cacheLock) {
            trimGeneration.incrementAndGet()
            grainShaderHitsCounter.set(0L)
            grainShaderMissesCounter.set(0L)
            softDabHitsCounter.set(0L)
            softDabMissesCounter.set(0L)
            registeredGrainCaches.removeAll { it.get() == null }
            registeredSoftDabCaches.removeAll { it.get() == null }
            for (ref in registeredGrainCaches) ref.get()?.evictAll()
            for (ref in registeredSoftDabCaches) ref.get()?.evictAll()
        }
    }

    /** Releases memory proportionally under OS / low-memory trim callbacks. */
    fun trimMemory(level: Int) {
        synchronized(cacheLock) {
            registeredGrainCaches.removeAll { it.get() == null }
            registeredSoftDabCaches.removeAll { it.get() == null }
            if (level >= TrimPolicy.COMPLETE) {
                grainCache.clear()
            }
            when (TrimPolicy.classify(level)) {
                TrimPolicy.Action.HARD -> {
                    trimGeneration.incrementAndGet()
                    for (ref in registeredGrainCaches) ref.get()?.evictAll()
                    for (ref in registeredSoftDabCaches) ref.get()?.evictAll()
                }
                TrimPolicy.Action.SOFT -> {
                    for (ref in registeredGrainCaches) ref.get()?.trimToSize(MAX_GRAIN_SHADERS / 2)
                    for (ref in registeredSoftDabCaches) ref.get()?.trimToSize(MAX_SOFT_DAB_GRADIENTS / 2)
                }
                TrimPolicy.Action.NONE -> Unit
            }
        }
    }

    /** Registers a custom alpha stamp bitmap (e.g. imported from device or generated). */
    fun registerCustomStamp(id: String, bitmap: Bitmap) {
        synchronized(cacheLock) {
            customStamps[id] = bitmap
        }
    }

    fun getCustomStamp(id: String): Bitmap? = synchronized(cacheLock) { customStamps[id] }

    fun listCustomStampIds(): List<String> = synchronized(cacheLock) { customStamps.keys.toList() }

    /** Returns a cached seamless 128x128 alpha-modulated grain tile for [texture]. */
    fun grainBitmap(texture: GrainTexture): Bitmap? {
        if (texture == GrainTexture.NONE) return null
        return synchronized(cacheLock) {
            grainCache.getOrPut(texture) { generateGrainTile(texture) }
        }
    }

    /** Returns a cached REPEAT BitmapShader tinted white with [depth] and [contrast] for stroke-level DST_IN masking. */
    fun createAlphaGrainShader(
        texture: GrainTexture,
        depth: Float,
        contrast: Float,
    ): BitmapShader? = createTintedGrainShader(texture, Color.WHITE, depth, contrast)

    /** Returns a cached REPEAT BitmapShader tinted to [color] with [depth] and [contrast]. */
    fun createTintedGrainShader(
        texture: GrainTexture,
        color: Int,
        depth: Float,
        contrast: Float,
    ): BitmapShader? {
        if (texture == GrainTexture.NONE) return null
        val d = depth.coerceIn(0f, 1f)
        val c = contrast.coerceIn(0.2f, 2.5f)
        val key = GrainShaderKey(
            texture = texture,
            rgb = color and 0x00FFFFFF,
            depthBucket = (d * 100f).roundToInt(),
            contrastBucket = (c * 100f).roundToInt(),
        )
        val threadLru = grainShaderThreadCache.get()!!
        threadLru.get(key)?.let { cached ->
            grainShaderHitsCounter.incrementAndGet()
            return cached
        }
        val startGen = trimGeneration.get()
        val base = grainBitmap(texture) ?: return null
        val w = base.width
        val h = base.height
        val pixels = IntArray(w * h)
        base.getPixels(pixels, 0, w, 0, 0, w, h)
        val r = Color.red(color)
        val g = Color.green(color)
        val b = Color.blue(color)
        for (i in pixels.indices) {
            val raw = Color.alpha(pixels[i]) / 255f
            val contrasted = ((raw - 0.5f) * c + 0.5f).coerceIn(0f, 1f)
            val alpha = ((1f - d) + d * contrasted).coerceIn(0f, 1f)
            pixels[i] = Color.argb((alpha * 255f).toInt().coerceIn(0, 255), r, g, b)
        }
        val tinted = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        val shader = BitmapShader(tinted, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        grainShaderMissesCounter.incrementAndGet()
        synchronized(cacheLock) {
            if (trimGeneration.get() == startGen) {
                threadLru.put(key, shader)
            }
        }
        return shader
    }

    /**
     * Returns a unit-radius (1f) cached [RadialGradient] for soft brush dabs.
     * Callers scale it to the dab radius via [android.graphics.Shader.setLocalMatrix].
     */
    fun getSoftDabGradient(rgb: Int, alphaInt: Int, hardness: Float): RadialGradient {
        val cleanRgb = rgb and 0x00FFFFFF
        val clampedAlpha = alphaInt.coerceIn(0, 255)
        val hardBucket = (hardness.coerceIn(0.01f, 0.98f) * 100f).roundToInt()
        val key = SoftDabKey(cleanRgb, clampedAlpha, hardBucket)
        val threadLru = softDabThreadCache.get()!!
        threadLru.get(key)?.let { cached ->
            softDabHitsCounter.incrementAndGet()
            return cached
        }
        val startGen = trimGeneration.get()
        val hardStop = (hardBucket / 100f).coerceIn(0.01f, 0.98f)
        val solid = (clampedAlpha shl 24) or cleanRgb
        val gradient = RadialGradient(
            0f,
            0f,
            1f,
            intArrayOf(solid, solid, cleanRgb),
            floatArrayOf(0f, hardStop, 1f),
            Shader.TileMode.CLAMP,
        )
        softDabMissesCounter.incrementAndGet()
        synchronized(cacheLock) {
            if (trimGeneration.get() == startGen) {
                threadLru.put(key, gradient)
            }
        }
        return gradient
    }

    /** Applies deterministic per-dab Hue/Saturation/Brightness jitter to [baseColor]. */
    /** Allocation-free deterministic [0, 1) hash indexed by stroke seed, dab index, and channel. */
    fun dabRand01(seed: Long, dabIndex: Int, channel: Int): Float {
        var z = seed xor (dabIndex.toLong() * -7046029254386353131L) xor (channel.toLong() * 0xBF58476D1CE4E5B9uL.toLong())
        z = (z xor (z ushr 30)) * -4658895280553007687L
        z = (z xor (z ushr 27)) * -7723592293110705685L
        z = z xor (z ushr 31)
        return ((z ushr 40) and 0xFFFFFFL).toFloat() / 16777216f
    }

    /** Applies allocation-free deterministic HSB color jitter indexed by dab index when enabled. */
    fun applyColorJitterIndexed(
        baseColor: Int,
        hueJitter: Float,
        satJitter: Float,
        briJitter: Float,
        seed: Long,
        dabIndex: Int,
        hsvScratch: FloatArray,
    ): Int {
        if (hueJitter <= 0.001f && satJitter <= 0.001f && briJitter <= 0.001f) return baseColor
        Color.colorToHSV(baseColor, hsvScratch)
        if (hueJitter > 0.001f) {
            hsvScratch[0] = (hsvScratch[0] + (dabRand01(seed, dabIndex, 1) * 2f - 1f) * hueJitter * 180f + 360f) % 360f
        }
        if (satJitter > 0.001f) {
            hsvScratch[1] = (hsvScratch[1] + (dabRand01(seed, dabIndex, 2) * 2f - 1f) * satJitter).coerceIn(0f, 1f)
        }
        if (briJitter > 0.001f) {
            hsvScratch[2] = (hsvScratch[2] + (dabRand01(seed, dabIndex, 3) * 2f - 1f) * briJitter).coerceIn(0f, 1f)
        }
        return Color.HSVToColor(Color.alpha(baseColor), hsvScratch)
    }

    fun applyColorJitter(
        baseColor: Int,
        hueJitter: Float,
        satJitter: Float,
        briJitter: Float,
        rnd: Random,
    ): Int {
        if (hueJitter <= 0.001f && satJitter <= 0.001f && briJitter <= 0.001f) return baseColor
        val hsv = hsvScratch.get()!!
        Color.colorToHSV(baseColor, hsv)
        if (hueJitter > 0.001f) {
            hsv[0] = (hsv[0] + (rnd.nextFloat() * 2f - 1f) * 180f * hueJitter + 360f) % 360f
        }
        if (satJitter > 0.001f) {
            hsv[1] = (hsv[1] + (rnd.nextFloat() * 2f - 1f) * satJitter).coerceIn(0f, 1f)
        }
        if (briJitter > 0.001f) {
            hsv[2] = (hsv[2] + (rnd.nextFloat() * 2f - 1f) * briJitter).coerceIn(0f, 1f)
        }
        return Color.HSVToColor(Color.alpha(baseColor), hsv)
    }

    private fun generateGrainTile(texture: GrainTexture): Bitmap {
        val pixels = IntArray(TILE_SIZE * TILE_SIZE)
        val rnd = Random(texture.ordinal * 7919L + 1337L)
        val noise = FloatArray(TILE_SIZE * TILE_SIZE) { rnd.nextFloat() }

        for (y in 0 until TILE_SIZE) {
            for (x in 0 until TILE_SIZE) {
                val u = x.toFloat() / TILE_SIZE
                val v = y.toFloat() / TILE_SIZE
                val n = noise[y * TILE_SIZE + x]
                val value = when (texture) {
                    GrainTexture.CANVAS -> {
                        val warp = 0.5f + 0.5f * sin(u * 2f * PI * 16f).toFloat()
                        val weft = 0.5f + 0.5f * cos(v * 2f * PI * 16f).toFloat()
                        val cross = 0.5f + 0.5f * sin(u * 2f * PI * 8f).toFloat() * cos(v * 2f * PI * 8f).toFloat()
                        val weave = warp * 0.42f + weft * 0.42f + cross * 0.16f
                        (weave * 0.72f + n * 0.28f).coerceIn(0f, 1f)
                    }
                    GrainTexture.COLD_PRESS_WATERCOLOR -> {
                        val w1 = 0.5f + 0.5f * sin(u * 2f * PI * 5f + sin(v * 2f * PI * 3f)).toFloat()
                        val w2 = 0.5f + 0.5f * cos(v * 2f * PI * 7f + cos(u * 2f * PI * 4f)).toFloat()
                        val smoothNoise = (noise[y * TILE_SIZE + x] +
                            noise[y * TILE_SIZE + ((x + 1) % TILE_SIZE)] +
                            noise[((y + 1) % TILE_SIZE) * TILE_SIZE + x]) / 3f
                        (w1 * 0.35f + w2 * 0.35f + smoothNoise * 0.30f).coerceIn(0f, 1f)
                    }
                    GrainTexture.ROUGH_TOOTH -> {
                        val fine = n * 0.65f + (0.5f + 0.5f * sin((u * 19f + v * 13f) * 2f * PI).toFloat()) * 0.35f
                        (0.55f + fine * 0.45f).coerceIn(0f, 1f)
                    }
                    GrainTexture.MARKER_BLEED -> {
                        val fiber = 0.5f + 0.5f * sin(u * 2f * PI * 24f + n * 1.4f).toFloat()
                        (0.68f + fiber * 0.22f + (n - 0.5f) * 0.16f).coerceIn(0f, 1f)
                    }
                    GrainTexture.HALFTONE -> {
                        val cell = 8
                        val cx = (x % cell) - cell * 0.5f + 0.5f
                        val cy = (y % cell) - cell * 0.5f + 0.5f
                        val dist = hypot(cx, cy) / (cell * 0.5f)
                        (1f - dist).coerceIn(0f, 1f)
                    }
                    GrainTexture.NONE -> 1f
                }
                val a = (value * 255f).toInt().coerceIn(0, 255)
                pixels[y * TILE_SIZE + x] = Color.argb(a, 255, 255, 255)
            }
        }
        return Bitmap.createBitmap(pixels, TILE_SIZE, TILE_SIZE, Bitmap.Config.ARGB_8888)
    }
}
