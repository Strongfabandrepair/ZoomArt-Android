package com.example.zoomart.ui.glass

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import com.example.zoomart.R

/** Interruptible, physics-driven local motion. Never animates or invalidates the drawing surface. */
object Springs {
    const val STIFFNESS = SpringForce.STIFFNESS_MEDIUM
    const val DAMPING = 0.82f
    const val PRESS_SCALE = 0.95f
    const val PRESS_Z_DROP_DP = -2f

    /** Unit-test override to exercise Reduce Motion instant-snap paths deterministically. */
    internal var forceDisabledForTest: Boolean? = null

    enum class NudgeStyle { TILT, SPIN_CCW, SPIN_CW, PULSE }

    fun enabled(): Boolean = forceDisabledForTest?.not() ?: ValueAnimator.areAnimatorsEnabled()

    private fun motions(view: View): MutableMap<DynamicAnimation.ViewProperty, SpringAnimation> {
        @Suppress("UNCHECKED_CAST")
        val existing = view.getTag(R.id.motion_state) as? MutableMap<DynamicAnimation.ViewProperty, SpringAnimation>
        if (existing != null) return existing
        val state = mutableMapOf<DynamicAnimation.ViewProperty, SpringAnimation>()
        view.setTag(R.id.motion_state, state)
        view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) {
                state.values.toList().forEach { it.cancel() }
                state.clear()
                (v.getTag(R.id.motion_bg_animator) as? ValueAnimator)?.cancel()
                v.setTag(R.id.motion_bg_animator, null)
                if (v.layerType == View.LAYER_TYPE_HARDWARE) v.setLayerType(View.LAYER_TYPE_NONE, null)
            }
        })
        return state
    }

    private fun ensureTransientHardwareLayer(view: View) {
        if (view.isAttachedToWindow && view.isHardwareAccelerated && view.layerType == View.LAYER_TYPE_NONE) {
            view.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        }
    }

    private fun releaseHardwareLayerIfIdle(view: View, state: Map<DynamicAnimation.ViewProperty, SpringAnimation>) {
        if (state.isEmpty() && view.layerType == View.LAYER_TYPE_HARDWARE) {
            view.setLayerType(View.LAYER_TYPE_NONE, null)
        }
    }

    private fun animate(
        view: View,
        property: DynamicAnimation.ViewProperty,
        target: Float,
        stiffness: Float = STIFFNESS,
        damping: Float = DAMPING,
        end: (() -> Unit)? = null,
    ) {
        val state = motions(view)
        state.remove(property)?.cancel()
        if (!enabled()) {
            property.setValue(view, target)
            releaseHardwareLayerIfIdle(view, state)
            end?.invoke()
            return
        }
        ensureTransientHardwareLayer(view)
        val animation = SpringAnimation(view, property).apply {
            spring = SpringForce(target).setStiffness(stiffness).setDampingRatio(damping)
            if (property == DynamicAnimation.ALPHA) {
                setMinValue(0f)
                setMaxValue(1f)
            }
        }
        state[property] = animation
        animation.addEndListener { _, cancelled, _, _ ->
            if (state[property] === animation) state.remove(property)
            releaseHardwareLayerIfIdle(view, state)
            if (!cancelled) end?.invoke()
        }
        animation.start()
    }

    fun springAlpha(view: View, target: Float) = animate(view, DynamicAnimation.ALPHA, target)

    fun springScale(
        view: View,
        target: Float,
        stiffness: Float = STIFFNESS,
        damping: Float = DAMPING,
    ) {
        animate(view, DynamicAnimation.SCALE_X, target, stiffness, damping)
        animate(view, DynamicAnimation.SCALE_Y, target, stiffness, damping)
    }

    fun springTranslationX(view: View, target: Float) = animate(view, DynamicAnimation.TRANSLATION_X, target)
    fun springTranslationY(view: View, target: Float) = animate(view, DynamicAnimation.TRANSLATION_Y, target)
    fun springTranslationZ(view: View, target: Float, stiffness: Float = 520f, damping: Float = 0.78f) =
        animate(view, DynamicAnimation.TRANSLATION_Z, target, stiffness, damping)
    fun springRotation(view: View, target: Float, stiffness: Float = 420f, damping: Float = 0.68f) =
        animate(view, DynamicAnimation.ROTATION, target, stiffness, damping)

    fun setRestTranslationZ(view: View, zPx: Float) {
        view.setTag(R.id.motion_rest_z, zPx)
        springTranslationZ(view, zPx)
    }

    private fun restTranslationZ(view: View): Float =
        (view.getTag(R.id.motion_rest_z) as? Float) ?: 0f

    fun showPop(view: View, settleY: Float = 0f) {
        if (!enabled()) {
            view.alpha = 1f
            view.scaleX = 1f
            view.scaleY = 1f
            view.translationY = settleY
            return
        }
        view.alpha = 0f
        view.scaleX = 0.94f
        view.scaleY = 0.94f
        springAlpha(view, 1f)
        springScale(view, 1f, stiffness = 420f, damping = 0.78f)
        springTranslationY(view, settleY)
    }

    fun showPopFromAnchor(view: View, startDx: Float, startDy: Float) {
        if (!enabled()) {
            view.alpha = 1f
            view.scaleX = 1f
            view.scaleY = 1f
            view.translationX = 0f
            view.translationY = 0f
            return
        }
        view.alpha = 0f
        view.scaleX = 0.90f
        view.scaleY = 0.90f
        view.translationX = startDx
        view.translationY = startDy
        springAlpha(view, 1f)
        springScale(view, 1f, stiffness = 450f, damping = 0.78f)
        springTranslationX(view, 0f)
        springTranslationY(view, 0f)
    }

    fun staggeredEntrance(views: List<View>, stepMs: Long = 35L, offsetDp: Float = 14f) {
        if (views.isEmpty()) return
        val density = views.first().resources.displayMetrics.density
        if (!enabled()) {
            for (v in views) {
                v.alpha = 1f
                v.translationY = 0f
                v.scaleX = 1f
                v.scaleY = 1f
            }
            return
        }
        val offsetPx = offsetDp * density
        views.forEachIndexed { idx, v ->
            v.alpha = 0f
            v.translationY = offsetPx
            v.scaleX = 0.97f
            v.scaleY = 0.97f
            v.postDelayed({
                if (v.isAttachedToWindow) {
                    springAlpha(v, 1f)
                    springTranslationY(v, 0f)
                    springScale(v, 1f, stiffness = 460f, damping = 0.80f)
                }
            }, idx * stepMs)
        }
    }

    fun pulse(view: View) {
        view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
        if (enabled()) {
            view.scaleX = 0.94f
            view.scaleY = 0.94f
        }
        springScale(view, 1f, stiffness = 500f, damping = 0.68f)
    }

    fun nudgeIcon(view: View, style: NudgeStyle) {
        if (!enabled()) {
            view.rotation = 0f
            view.scaleX = 1f
            view.scaleY = 1f
            return
        }
        when (style) {
            NudgeStyle.TILT -> {
                view.rotation = -10f
                view.scaleX = 1.08f
                view.scaleY = 1.08f
                springRotation(view, 0f, stiffness = 480f, damping = 0.64f)
                springScale(view, 1f, stiffness = 480f, damping = 0.68f)
            }
            NudgeStyle.SPIN_CCW -> {
                view.rotation = -22f
                springRotation(view, 0f, stiffness = 420f, damping = 0.72f)
            }
            NudgeStyle.SPIN_CW -> {
                view.rotation = 22f
                springRotation(view, 0f, stiffness = 420f, damping = 0.72f)
            }
            NudgeStyle.PULSE -> {
                view.scaleX = 1.08f
                view.scaleY = 1.08f
                springScale(view, 1f, stiffness = 480f, damping = 0.66f)
            }
        }
    }

    fun crossfadeTint(
        fromColor: Int,
        toColor: Int,
        owner: View,
        onColor: (Int) -> Unit,
    ) {
        (owner.getTag(R.id.motion_bg_animator) as? ValueAnimator)?.cancel()
        if (!enabled() || fromColor == toColor) {
            onColor(toColor)
            return
        }
        val anim = ValueAnimator.ofObject(ArgbEvaluator(), fromColor, toColor).apply {
            duration = 170L
            addUpdateListener { onColor(it.animatedValue as Int) }
        }
        owner.setTag(R.id.motion_bg_animator, anim)
        anim.start()
    }

    fun tick(view: View) { view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }

    fun fadeThenGone(view: View) = animate(view, DynamicAnimation.ALPHA, 0f) {
        view.visibility = View.GONE
        view.alpha = 1f
    }

    fun fadeBackIn(view: View) {
        view.visibility = View.VISIBLE
        if (enabled()) view.alpha = 0f
        springAlpha(view, 1f)
    }

    // Return false: View's normal event handling performs the accessible click exactly once.
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    fun attachPressFeedback(view: View) {
        val density = view.resources.displayMetrics.density
        view.setOnTouchListener { v, event ->
            val restZ = restTranslationZ(v)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> if (v.isEnabled) {
                    tick(v)
                    springScale(v, PRESS_SCALE, stiffness = 650f, damping = 0.78f)
                    springTranslationZ(v, restZ + PRESS_Z_DROP_DP * density, stiffness = 650f, damping = 0.78f)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    springScale(v, 1f, stiffness = 500f, damping = 0.68f)
                    springTranslationZ(v, restZ, stiffness = 500f, damping = 0.68f)
                }
            }
            false
        }
    }
}
