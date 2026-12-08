package com.ibrata2.ibratube

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.view.View

/** Previous / next icons drawn by the app: the ⏮ ⏭ symbols are missing from the fonts of old car screens. */
class SkipIcon(private val next: Boolean) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.FILL }

    override fun draw(c: Canvas) {
        val b = bounds
        val s = minOf(b.width(), b.height()) * 0.34f
        val cx = b.exactCenterX(); val cy = b.exactCenterY()
        val bar = s * 0.22f
        c.save()
        if (!next) c.scale(-1f, 1f, cx, cy)
        // two triangles pointing right, then a bar
        val left = cx - s; val mid = cx - bar / 2
        val p = Path().apply {
            moveTo(left, cy - s * 0.8f); lineTo(left + (mid - left) / 2 + s * 0.1f, cy); lineTo(left, cy + s * 0.8f); close()
            val l2 = left + (mid - left) / 2
            moveTo(l2, cy - s * 0.8f); lineTo(mid + s * 0.15f, cy); lineTo(l2, cy + s * 0.8f); close()
        }
        c.drawPath(p, paint)
        c.drawRect(mid + s * 0.25f, cy - s * 0.8f, mid + s * 0.25f + bar, cy + s * 0.8f, paint)
        c.restore()
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(cf: ColorFilter?) { paint.colorFilter = cf }
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT

    companion object {
        /** Puts the icon over the view's round background. */
        fun on(v: View, next: Boolean) {
            val bg = v.background
            v.background = android.graphics.drawable.LayerDrawable(if (bg != null) arrayOf(bg, SkipIcon(next)) else arrayOf(SkipIcon(next)))
            (v as? android.widget.TextView)?.text = ""
        }
    }
}
