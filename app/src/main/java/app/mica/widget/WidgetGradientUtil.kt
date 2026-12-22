package app.mica.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import androidx.palette.graphics.Palette
import kotlin.math.max

object WidgetGradientUtil {
    /**
     * Generates a vibrant 2-stop diagonal gradient bitmap from the album cover
     * via Palette, falling back to a rich violet/midnight gradient when idle.
     */
    fun createAlbumGradientBitmap(
        coverBitmap: Bitmap?,
        width: Int = 240,
        height: Int = 120,
        midnightFallback: Boolean = false,
    ): Bitmap {
        val defaultStart = if (midnightFallback) 0xFF1E3A8A.toInt() else 0xFF9C27B0.toInt()
        val defaultEnd = if (midnightFallback) 0xFF0D1B4C.toInt() else 0xFF311B92.toInt()
        val palette = coverBitmap?.let { runCatching { Palette.from(it).generate() }.getOrNull() }
        val startColor = palette?.getVibrantColor(defaultStart) ?: defaultStart
        val endColor = palette?.getDarkVibrantColor(defaultEnd)
            ?: palette?.getDominantColor(defaultEnd)
            ?: defaultEnd

        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, width.toFloat(), height.toFloat(),
                startColor, endColor, Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        return output
    }

    /**
     * Center-crops the cover bitmap to strictly match [width]x[height] aspect ratio
     * and applies a subtle dark scrim so minimal controls stay crisp and legible.
     */
    fun createCroppedCoverWithScrim(
        coverBitmap: Bitmap?,
        width: Int,
        height: Int,
        scrimBottomAlpha: Int = 185,
        midnightFallback: Boolean = false,
    ): Bitmap {
        val base = if (coverBitmap != null && coverBitmap.width > 0 && coverBitmap.height > 0) {
            val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val scale = max(width.toFloat() / coverBitmap.width, height.toFloat() / coverBitmap.height)
            val scaledW = coverBitmap.width * scale
            val scaledH = coverBitmap.height * scale
            val left = (width - scaledW) / 2f
            val top = (height - scaledH) / 2f
            val dst = RectF(left, top, left + scaledW, top + scaledH)
            canvas.drawBitmap(coverBitmap, null, dst, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            out
        } else {
            createAlbumGradientBitmap(null, width, height, midnightFallback)
        }

        val canvas = Canvas(base)
        val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, height.toFloat(),
                intArrayOf(
                    Color.argb(24, 0, 0, 0),
                    Color.argb((scrimBottomAlpha * 0.45f).toInt(), 0, 0, 0),
                    Color.argb(scrimBottomAlpha, 0, 0, 0),
                ),
                floatArrayOf(0f, 0.48f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), scrimPaint)
        return base
    }
}
