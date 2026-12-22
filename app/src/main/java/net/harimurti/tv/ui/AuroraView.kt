package net.harimurti.tv.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Latar belakang "aurora": tiga cahaya lembut berwarna yang bergerak pelan.
 * Hemat tenaga: ~25 fps, berhenti otomatis saat layar tidak terlihat, dan bisa dimatikan.
 */
class AuroraView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private class Blob(
        val color: Int,
        val cx: Float,
        val cy: Float,
        val ax: Float,
        val ay: Float,
        val radius: Float,
        val speed: Float,
        val phase: Float
    ) {
        var shader: Shader? = null
        var r = 0f
    }

    private val basePaint = Paint()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val blobs = arrayOf(
        Blob(0xFF7C6CF6.toInt(), 0.18f, 0.25f, 0.12f, 0.16f, 0.75f, 0.00021f, 0f),
        Blob(0xFF35A6E8.toInt(), 0.82f, 0.75f, 0.14f, 0.12f, 0.70f, 0.00017f, 2.1f),
        Blob(0xFFE8668B.toInt(), 0.55f, 0.08f, 0.10f, 0.10f, 0.50f, 0.00025f, 4.2f)
    )

    private var running = false
    private var enabledAnimation = true

    private fun withAlpha(color: Int, alpha: Int): Int = (alpha shl 24) or (color and 0x00FFFFFF)

    /** Nyalakan / matikan gerakan. Saat mati, latar tampil statis (tetap berwarna). */
    fun setAnimating(enabled: Boolean) {
        enabledAnimation = enabled
        if (enabled) start() else {
            running = false
            invalidate()
        }
    }

    fun start() {
        if (!enabledAnimation || running || !isAttachedToWindow) return
        running = true
        invalidate()
    }

    fun stop() {
        running = false
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        basePaint.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(), 0xFF101730.toInt(), 0xFF090C12.toInt(), Shader.TileMode.CLAMP
        )
        for (b in blobs) {
            b.r = max(w, h) * b.radius
            b.shader = RadialGradient(
                0f, 0f, b.r,
                intArrayOf(withAlpha(b.color, 64), withAlpha(b.color, 0)),
                null, Shader.TileMode.CLAMP
            )
        }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        canvas.drawRect(0f, 0f, w, h, basePaint)

        val t = if (enabledAnimation) SystemClock.uptimeMillis().toFloat() else 0f
        for (b in blobs) {
            val x = w * (b.cx + b.ax * sin(t * b.speed + b.phase))
            val y = h * (b.cy + b.ay * cos(t * b.speed * 1.3f + b.phase))
            paint.shader = b.shader
            canvas.save()
            canvas.translate(x, y)
            canvas.drawCircle(0f, 0f, b.r, paint)
            canvas.restore()
        }
        if (running) postInvalidateDelayed(40)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        start()
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) start() else stop()
    }
}
