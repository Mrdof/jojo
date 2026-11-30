package com.jojo.security

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SweepGradient
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

class RadarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = Color.parseColor("#2A3B36")
    }

    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = Color.parseColor("#2EE69D")
    }

    private val sweepPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 14f
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#2EE69D")
    }

    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#2EE69D")
    }

    var progress: Float = 0.75f
        set(value) {
            field = value.coerceIn(0f, 1f)
            invalidate()
        }

    private var sweepAngle = 0f
    private var animator: ValueAnimator? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        animator = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 4000L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                sweepAngle = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val maxR = min(cx, cy) * 0.9f
        if (maxR <= 0f) return

        sweepPaint.shader = SweepGradient(
            cx,
            cy,
            intArrayOf(
                Color.TRANSPARENT,
                Color.parseColor("#182EE69D"),
                Color.parseColor("#552EE69D")
            ),
            floatArrayOf(0.65f, 0.9f, 1f)
        )

        canvas.save()
        canvas.rotate(sweepAngle, cx, cy)
        canvas.drawCircle(cx, cy, maxR, sweepPaint)
        canvas.restore()

        canvas.drawCircle(cx, cy, maxR, ringPaint)
        canvas.drawCircle(cx, cy, maxR * 0.72f, ringPaint)
        canvas.drawCircle(cx, cy, maxR * 0.45f, ringPaint)

        for (i in 0 until 60) {
            val angleRad = Math.toRadians((i * 6).toDouble())
            val inner = maxR * 0.76f
            val outer = maxR * 0.84f
            tickPaint.alpha = if (i % 5 == 0) 210 else 80
            canvas.drawLine(
                cx + (inner * cos(angleRad)).toFloat(),
                cy + (inner * sin(angleRad)).toFloat(),
                cx + (outer * cos(angleRad)).toFloat(),
                cy + (outer * sin(angleRad)).toFloat(),
                tickPaint
            )
        }

        canvas.drawCircle(cx, cy, maxR * 0.92f, ringPaint)
        canvas.drawCircle(cx, cy, maxR * 0.58f, ringPaint)
        val gaugeR = maxR * 0.34f
        canvas.drawArc(RectF(cx - gaugeR, cy - gaugeR, cx + gaugeR, cy + gaugeR), -90f, 360f * progress, false, arcPaint)

        canvas.drawCircle(cx - maxR * 0.48f, cy + maxR * 0.42f, 9f, dotPaint)
        canvas.drawCircle(cx + maxR * 0.7f, cy + maxR * 0.1f, 6f, dotPaint)
        canvas.drawCircle(cx - maxR * 0.2f, cy - maxR * 0.8f, 6f, dotPaint)
        canvas.drawCircle(cx + maxR * 0.36f, cy - maxR * 0.52f, 7f, dotPaint)
    }
}
