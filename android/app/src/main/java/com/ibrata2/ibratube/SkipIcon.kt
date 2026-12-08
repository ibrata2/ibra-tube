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

/** The power symbol, drawn by the app (⏻ is missing from the fonts of the head units). */
class PowerIcon : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    override fun draw(c: Canvas) {
        val b = bounds
        val r = minOf(b.width(), b.height()) * 0.22f
        val cx = b.exactCenterX(); val cy = b.exactCenterY() + r * 0.08f
        paint.strokeWidth = r * 0.26f
        c.drawArc(android.graphics.RectF(cx - r, cy - r, cx + r, cy + r), -60f, 300f, false, paint)
        c.drawLine(cx, cy - r * 1.25f, cx, cy - r * 0.15f, paint)
    }
    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(cf: ColorFilter?) { paint.colorFilter = cf }
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** Full screen (four corners pointing out) / small screen (four corners pointing in), drawn by the app. */
class FullIcon(private val expand: Boolean) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    override fun draw(c: Canvas) {
        val b = bounds
        val s = minOf(b.width(), b.height()) * 0.24f
        val cx = b.exactCenterX(); val cy = b.exactCenterY()
        val arm = s * 0.55f
        paint.strokeWidth = s * 0.2f
        for (sx in intArrayOf(-1, 1)) for (sy in intArrayOf(-1, 1)) {
            // the corner point; its two arms point to the middle (full screen) or away from it (small)
            val x = cx + sx * (if (expand) s else s * 0.35f)
            val y = cy + sy * (if (expand) s else s * 0.35f)
            val dx = if (expand) -sx * arm else sx * arm
            val dy = if (expand) -sy * arm else sy * arm
            val p = Path().apply { moveTo(x + dx, y); lineTo(x, y); lineTo(x, y + dy) }
            c.drawPath(p, paint)
        }
    }
    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(cf: ColorFilter?) { paint.colorFilter = cf }
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT

    companion object {
        fun on(v: View, expand: Boolean) {
            val bg = v.background
            v.background = android.graphics.drawable.LayerDrawable(if (bg != null) arrayOf(bg, FullIcon(expand)) else arrayOf(FullIcon(expand)))
            (v as? android.widget.TextView)?.text = ""
        }
    }
}
