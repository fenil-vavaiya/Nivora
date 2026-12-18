package com.roviora.nivora

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.util.AttributeSet
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout

/**
 * Sweeps a light band across its children. Only the children's own pixels (the grey "bones")
 * are lit; the space between them stays as it is. Stops when hidden or detached.
 */
class NivoraShimmerLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
    }
    private val shaderMatrix = Matrix()
    private var band = 0f
    private var progress = 0f

    private val animator = ValueAnimator.ofFloat(0f, 1.3f).apply {
        duration = 1_400L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            progress = it.animatedValue as Float
            invalidate()
        }
    }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        band = maxOf(w * 0.5f, 80 * resources.displayMetrics.density)
        val highlight = context.getColor(R.color.nivora_skeleton_highlight)
        paint.shader = if (w == 0) null else LinearGradient(
            0f, 0f, band, 0f,
            intArrayOf(Color.TRANSPARENT, highlight, Color.TRANSPARENT),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP,
        )
    }

    override fun dispatchDraw(canvas: Canvas) {
        val shader = paint.shader
        if (shader == null) {
            super.dispatchDraw(canvas)
            return
        }
        val w = width.toFloat()
        val h = height.toFloat()
        val layer = canvas.saveLayer(0f, 0f, w, h, null)
        super.dispatchDraw(canvas)
        val start = -band - h
        val end = w + h
        shaderMatrix.setRotate(20f)
        shaderMatrix.postTranslate(start + (end - start) * progress.coerceAtMost(1f), 0f)
        shader.setLocalMatrix(shaderMatrix)
        canvas.drawRect(0f, 0f, w, h, paint)
        canvas.restoreToCount(layer)
    }

    /** Also called when the app goes to the background, or a parent is hidden. */
    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (!isVisible) animator.cancel() else if (!animator.isStarted) animator.start()
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }
}
