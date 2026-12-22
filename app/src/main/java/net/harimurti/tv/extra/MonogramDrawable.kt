package net.harimurti.tv.extra

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable

/**
 * Pengganti logo: lingkaran bergradasi berisi inisial nama channel (contoh "BN" untuk BBC News).
 * Dipakai saat logo sedang dimuat (samar) atau jika channel tidak punya logo / gagal dimuat.
 */
class MonogramDrawable(name: String?, private val baseAlpha: Int = 255) : Drawable() {
    private val initials: String = initialsOf(name)
    private val baseColor: Int = PALETTE[((name ?: "").hashCode() and 0x7fffffff) % PALETTE.size]
    private var drawAlpha = baseAlpha

    private val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }

    companion object {
        private val PALETTE = intArrayOf(
            0xFF7C6CF6.toInt(), 0xFF35A6E8.toInt(), 0xFFE8668B.toInt(), 0xFFF2A33A.toInt(),
            0xFF3DC6A0.toInt(), 0xFFA06CE8.toInt(), 0xFFE86C4B.toInt(), 0xFF4C8DF6.toInt()
        )
        private val SPLIT = Regex("[^\\p{L}\\p{N}]+")

        fun initialsOf(name: String?): String {
            val words = (name ?: "").trim().split(SPLIT).filter { it.isNotEmpty() }
            return when {
                words.isEmpty() -> "TV"
                words.size == 1 -> words[0].take(2).uppercase()
                else -> (words[0].take(1) + words[1].take(1)).uppercase()
            }
        }

        private fun lighten(color: Int): Int {
            return Color.rgb(
                minOf(255, Color.red(color) + 45),
                minOf(255, Color.green(color) + 45),
                minOf(255, Color.blue(color) + 45)
            )
        }
    }

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        circlePaint.shader = LinearGradient(
            bounds.left.toFloat(), bounds.top.toFloat(),
            bounds.right.toFloat(), bounds.bottom.toFloat(),
            lighten(baseColor), baseColor, Shader.TileMode.CLAMP
        )
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val diameter = minOf(b.width(), b.height()) * 0.8f
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()

        circlePaint.alpha = drawAlpha
        canvas.drawCircle(cx, cy, diameter / 2f, circlePaint)

        textPaint.textSize = diameter * (if (initials.length > 1) 0.42f else 0.5f)
        textPaint.alpha = drawAlpha
        val y = cy - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(initials, cx, y, textPaint)
    }

    override fun setAlpha(alpha: Int) {
        drawAlpha = alpha * baseAlpha / 255
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        circlePaint.colorFilter = colorFilter
        textPaint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
