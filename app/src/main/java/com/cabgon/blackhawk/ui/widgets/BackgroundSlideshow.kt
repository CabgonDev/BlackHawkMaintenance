package com.cabgon.blackhawk.ui.widgets

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.Matrix
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.widget.ImageView
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.cabgon.blackhawk.R

internal class BackgroundSlideshow(
    private val bottom: ImageView,
    private val top: ImageView
) : DefaultLifecycleObserver {
    private var currentIndex = 0
    private var topIsCurrent = false
    private var resumed = false
    private var animator: ValueAnimator? = null
    private var fraction = 0f
    private val matrix = Matrix()
    private val easing = AccelerateDecelerateInterpolator()
    private val sizeListener = View.OnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
        if (r - l != oldR - oldL || b - t != oldB - oldT) {
            render()
            if (resumed && animator == null) startIfReady()
        }
    }

    init {
        bottom.setImageResource(slides.first().imageRes)
        bottom.scaleType = ImageView.ScaleType.CENTER_CROP
        top.scaleType = ImageView.ScaleType.CENTER_CROP
        top.alpha = 0f
        bottom.addOnLayoutChangeListener(sizeListener)
        top.addOnLayoutChangeListener(sizeListener)
    }

    override fun onResume(owner: LifecycleOwner) {
        resumed = true
        startIfReady()
    }

    override fun onPause(owner: LifecycleOwner) {
        resumed = false
        animator?.pause()
    }

    override fun onDestroy(owner: LifecycleOwner) {
        resumed = false
        cancelAnimation()
        bottom.removeOnLayoutChangeListener(sizeListener)
        top.removeOnLayoutChangeListener(sizeListener)
    }

    private fun startIfReady() {
        if (!ValueAnimator.areAnimatorsEnabled()) {
            cancelAnimation()
            render()
            return
        }
        if (bottom.width == 0 || bottom.height == 0 || top.width == 0 || top.height == 0) return
        val active = animator
        if (active != null) {
            if (active.isPaused) active.resume()
            return
        }
        val incoming = if (topIsCurrent) bottom else top
        incoming.setImageResource(slides[(currentIndex + 1) % slides.size].imageRes)
        fraction = 0f

        val slideAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = slides[currentIndex].motion.durationMs
            interpolator = LinearInterpolator()
            addUpdateListener {
                fraction = it.animatedFraction
                render()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    animator = null
                    currentIndex = (currentIndex + 1) % slides.size
                    topIsCurrent = !topIsCurrent
                    fraction = 0f
                    if (resumed) startIfReady()
                }
            })
        }
        animator = slideAnimator
        render()
        slideAnimator.start()
    }

    private fun cancelAnimation() {
        animator?.apply {
            removeAllListeners()
            removeAllUpdateListeners()
            cancel()
        }
        animator = null
        fraction = 0f
    }

    private fun render() {
        val visible = if (topIsCurrent) top else bottom
        if (animator == null) {
            visible.scaleType = ImageView.ScaleType.CENTER_CROP
            top.alpha = if (topIsCurrent) 1f else 0f
            return
        }
        val incoming = if (topIsCurrent) bottom else top
        val slide = slides[currentIndex]
        renderCrop(visible, slide.motion, fraction)
        renderCrop(incoming, slides[(currentIndex + 1) % slides.size].motion, 0f)

        // The bottom layer stays opaque throughout the transition.
        val fade = (1f - (1f - fraction) * slide.motion.durationMs / FADE_DURATION_MS)
            .coerceIn(0f, 1f)
        val opacity = easing.getInterpolation(fade)
        top.alpha = if (topIsCurrent) 1f - opacity else opacity
    }

    private fun renderCrop(view: ImageView, motion: Motion, progress: Float) {
        val drawable = view.drawable ?: return
        val width = view.width.toFloat()
        val height = view.height.toFloat()
        if (width <= 0f || height <= 0f) return
        val imageWidth = drawable.intrinsicWidth.toFloat()
        val imageHeight = drawable.intrinsicHeight.toFloat()
        if (imageWidth <= 0f || imageHeight <= 0f) return

        val cover = maxOf(width / imageWidth, height / imageHeight)
        val travel = if (motion.reversed) 1f - progress else progress
        val scale: Float
        val horizontalPosition: Float
        val verticalPosition: Float
        if (motion.diagonal) {
            val zoom = easing.getInterpolation(progress)
            scale = cover * (1.04f + 0.14f * zoom)
            horizontalPosition = 0.24f + 0.52f * travel
            verticalPosition = 0.76f - 0.52f * travel
        } else {
            // Keep some horizontal travel when a wide window would crop only vertically.
            scale = maxOf(cover, width * 1.10f / imageWidth)
            horizontalPosition = travel
            verticalPosition = 0.5f
        }
        val x = -(imageWidth * scale - width).coerceAtLeast(0f) * horizontalPosition
        val y = -(imageHeight * scale - height).coerceAtLeast(0f) * verticalPosition

        view.scaleType = ImageView.ScaleType.MATRIX
        matrix.setScale(scale, scale)
        matrix.postTranslate(x, y)
        view.imageMatrix = matrix
    }

    private data class Slide(val imageRes: Int, val motion: Motion)

    private enum class Motion(val durationMs: Long, val diagonal: Boolean, val reversed: Boolean) {
        PAN_RIGHT(6_000L, diagonal = false, reversed = false),
        PAN_LEFT(6_000L, diagonal = false, reversed = true),
        DIAGONAL_UP(4_375L, diagonal = true, reversed = false),
        DIAGONAL_DOWN(4_375L, diagonal = true, reversed = true)
    }

    private companion object {
        const val FADE_DURATION_MS = 480L
        val slides = listOf(
            Slide(R.drawable.startup_01, Motion.PAN_RIGHT),
            Slide(R.drawable.startup_02, Motion.DIAGONAL_UP),
            Slide(R.drawable.startup_03, Motion.PAN_LEFT),
            Slide(R.drawable.startup_04, Motion.DIAGONAL_DOWN),
            Slide(R.drawable.startup_05, Motion.PAN_RIGHT),
            Slide(R.drawable.startup_06, Motion.PAN_LEFT),
            Slide(R.drawable.startup_07, Motion.PAN_RIGHT)
        )
    }
}
