package app.mica.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.palette.graphics.Palette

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
}
