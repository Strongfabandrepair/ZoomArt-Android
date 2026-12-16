package com.example.zoomart.model

import kotlin.math.hypot

/**
 * Pure JVM-testable stylus sample sanitizer: preserves historical samples while
 * filtering spurious lift-off coordinate jumps and noisy micro-pressure tails
 * at ACTION_UP without suppressing genuine fast flicks or light taps.
 */
class StylusInputSanitizer {
    data class Sample(
        val x: Float,
        val y: Float,
        val pressure: Float,
        val tiltRad: Float = 0f,
        val azimuthRad: Float = 0f,
        val eventTimeMs: Long = 0L,
    )

    private var prevAccepted: Sample? = null
    private var prevPrevAccepted: Sample? = null
    private var recentSpeedPxPerMs: Float = 0f
    private var peakPressure: Float = 0f
    private var acceptedCount: Int = 0

    fun reset() {
        prevAccepted = null
        prevPrevAccepted = null
        recentSpeedPxPerMs = 0f
        peakPressure = 0f
        acceptedCount = 0
    }

    fun recordDown(sample: Sample): Sample {
        reset()
        prevAccepted = sample
        peakPressure = sample.pressure
        acceptedCount = 1
        return sample
    }

    fun filterMove(raw: Sample): Sample? {
        if (!raw.x.isFinite() || !raw.y.isFinite()) return null
        val prev = prevAccepted ?: return recordDown(raw)
        val dt = (raw.eventTimeMs - prev.eventTimeMs).coerceAtLeast(0L)
        val dist = hypot(raw.x - prev.x, raw.y - prev.y)
        if (dt > 0L) {
            val instSpeed = dist / dt.toFloat()
            recentSpeedPxPerMs = if (acceptedCount <= 2) {
                instSpeed
            } else {
                recentSpeedPxPerMs * 0.65f + instSpeed * 0.35f
            }
        }
        if (raw.pressure > peakPressure) peakPressure = raw.pressure
        prevPrevAccepted = prev
        prevAccepted = raw
        acceptedCount++
        return raw
    }

    /**
     * Filters noisy stylus lift-off tails:
     * 1) Micro-pressure drop (`pressure < LOW_PRESSURE_CUTOFF`) after normal stroke pressure
     *    (`peakPressure >= 0.08f`) at lift-off.
     * 2) Sudden coordinate teleport jump (`dist > extrapolated bound`) accompanied by
     *    steep pressure drop as the nib leaves the digitizer hover threshold.
     */
    fun filterUp(raw: Sample): Sample? {
        if (!raw.x.isFinite() || !raw.y.isFinite()) return null
        val prev = prevAccepted ?: return raw
        if (acceptedCount >= 2 && peakPressure >= MIN_PEAK_FOR_CUTOFF && raw.pressure < LOW_PRESSURE_CUTOFF) {
            return null
        }
        val dist = hypot(raw.x - prev.x, raw.y - prev.y)
        val dt = (raw.eventTimeMs - prev.eventTimeMs).coerceAtLeast(1L)
        if (acceptedCount >= 2 && dt <= 80L) {
            val expectedMax = maxOf(
                MIN_ALLOWED_UP_STEP_PX,
                recentSpeedPxPerMs * dt.toFloat() * JUMP_MULTIPLIER + MIN_ALLOWED_UP_STEP_PX * 0.5f,
            )
            val pressureDropped = raw.pressure <= prev.pressure * 0.65f + 0.05f
            if (dist > expectedMax && pressureDropped) {
                return null
            }
        }
        prevPrevAccepted = prev
        prevAccepted = raw
        acceptedCount++
        return raw
    }

    companion object {
        const val LOW_PRESSURE_CUTOFF = 0.015f
        const val MIN_PEAK_FOR_CUTOFF = 0.08f
        const val MIN_ALLOWED_UP_STEP_PX = 36f
        const val JUMP_MULTIPLIER = 3.2f
    }
}
