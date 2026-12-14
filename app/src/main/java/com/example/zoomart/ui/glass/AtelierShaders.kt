package com.example.zoomart.ui.glass

import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi

/**
 * API-tiered GPU shader helper.
 *
 * - Android 13+ (API 33+): compiles cached AGSL RuntimeShaders strictly emitting
 *   premultiplied alpha (`half4(rgb * a, a)`) with explicit linear-space lighting
 *   (`gamma 2.2 <-> 1/2.2`) for anisotropic brass specular sheen and frosted glass Fresnel rims.
 * - Android 9–12 (API 28–32) and unit tests when overridden: returns null cleanly so callers
 *   render identical physical lighting via multi-stop Canvas gradients & Nano Banana 3 assets.
 */
object AtelierShaders {

    /** Test override: `true` forces fallback off (API 33+ if supported), `false` forces fallback. */
    internal var forceTierForTest: Boolean? = null

    /** Set by OverlayLayer when active stylus/touch strokes are in flight to freeze uniform updates. */
    @Volatile
    var strokeActive: Boolean = false

    val isAgslSupported: Boolean
        get() = forceTierForTest ?: (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)

    private const val BRASS_SHEEN_AGSL = """
        uniform float2 uSize;
        uniform float uPhase;

        half3 toLinear(half3 srgb) {
            return pow(max(srgb, half3(0.0)), half3(2.2));
        }

        half3 toSrgb(half3 lin) {
            return pow(max(lin, half3(0.0)), half3(1.0 / 2.2));
        }

        half4 main(float2 fragCoord) {
            float2 uv = fragCoord / max(uSize, float2(1.0, 1.0));
            // 315-degree upper-left anisotropic directional sweep
            float diag = (1.0 - uv.x) * 0.62 + (1.0 - uv.y) * 0.38;
            float band = exp(-pow((diag - (0.55 + uPhase * 0.08)) * 4.2, 2.0));
            float rimBounce = smoothstep(0.55, 1.0, uv.x * 0.55 + uv.y * 0.45);
            half3 specLin = toLinear(half3(0.99, 0.90, 0.65)); // #FCE4A6 champagne key
            half3 copperLin = toLinear(half3(0.94, 0.58, 0.27)); // #F09446 lower-right bounce
            half3 col = toSrgb(specLin * half(band * 0.28) + copperLin * half(rimBounce * 0.14));
            half a = clamp(half(band * 0.22 + rimBounce * 0.11), half(0.0), half(0.35));
            return half4(col * a, a);
        }
    """

    private const val FROSTED_RIM_AGSL = """
        uniform float2 uSize;
        uniform float uCorner;

        half3 toLinear(half3 srgb) {
            return pow(max(srgb, half3(0.0)), half3(2.2));
        }

        half3 toSrgb(half3 lin) {
            return pow(max(lin, half3(0.0)), half3(1.0 / 2.2));
        }

        half4 main(float2 fragCoord) {
            float2 size = max(uSize, float2(2.0, 2.0));
            float2 halfS = size * 0.5;
            float2 p = fragCoord - halfS;
            float r = min(uCorner, min(halfS.x, halfS.y) - 1.0);
            float2 q = abs(p) - (halfS - float2(r));
            float dist = length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;
            // Edge Fresnel highlight stronger toward upper-left 315-deg key light
            float edge = smoothstep(-10.0, 0.0, dist) * (1.0 - smoothstep(0.0, 2.0, dist));
            float2 uv = fragCoord / size;
            float keyLight = clamp((1.0 - uv.x) * 0.55 + (1.0 - uv.y) * 0.45, 0.0, 1.0);
            half3 goldLin = toLinear(half3(0.99, 0.89, 0.65));
            half3 tealLin = toLinear(half3(0.31, 0.86, 0.90));
            half3 rimCol = toSrgb(mix(tealLin, goldLin, half(0.45 + keyLight * 0.55)));
            half a = half(edge * (0.14 + keyLight * 0.22));
            return half4(rimCol * a, a);
        }
    """

    @Volatile
    private var cachedBrassShader: Any? = null
    @Volatile
    private var lastBrassPhase = 0f

    @Volatile
    private var cachedRimShader: Any? = null

    fun createBrassSheenShader(widthPx: Float, heightPx: Float, phase: Float = 0f): Shader? {
        if (!isAgslSupported || widthPx <= 1f || heightPx <= 1f) return null
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        val p = if (strokeActive) lastBrassPhase else phase
        lastBrassPhase = p
        return runCatching { getOrCreateBrassShader(widthPx, heightPx, p) }.getOrNull()
    }

    fun createFrostedGlassRimShader(widthPx: Float, heightPx: Float, cornerPx: Float): Shader? {
        if (!isAgslSupported || widthPx <= 2f || heightPx <= 2f) return null
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        return runCatching { getOrCreateRimShader(widthPx, heightPx, cornerPx) }.getOrNull()
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun getOrCreateBrassShader(w: Float, h: Float, phase: Float): Shader {
        val shader = (cachedBrassShader as? RuntimeShader)
            ?: RuntimeShader(BRASS_SHEEN_AGSL).also { cachedBrassShader = it }
        shader.setFloatUniform("uSize", w, h)
        shader.setFloatUniform("uPhase", phase)
        return shader
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun getOrCreateRimShader(w: Float, h: Float, cornerPx: Float): Shader {
        val shader = (cachedRimShader as? RuntimeShader)
            ?: RuntimeShader(FROSTED_RIM_AGSL).also { cachedRimShader = it }
        shader.setFloatUniform("uSize", w, h)
        shader.setFloatUniform("uCorner", cornerPx)
        return shader
    }
}
