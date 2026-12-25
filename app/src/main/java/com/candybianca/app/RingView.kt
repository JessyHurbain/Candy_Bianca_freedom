package com.candybianca.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View

/** Anneau de progression circulaire de l'écran d'accueil (style des maquettes). */
class RingView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    var progress: Float? = null
        set(value) {
            field = value
            invalidate()
        }
    var ringColor: Int = Color.parseColor("#38BDF8")
        set(value) {
            field = value
            invalidate()
        }
    var title: String = "—"
        set(value) {
            field = value
            invalidate()
        }
    var line2: String = ""
        set(value) {
            field = value
            invalidate()
        }
    var line3: String = ""
        set(value) {
            field = value
            invalidate()
        }
    var titleColor: Int = Color.parseColor("#F1F5F9")
        set(value) {
            field = value
            invalidate()
        }

    private val density = resources.displayMetrics.density
    private fun dp(v: Float): Float = v * density

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(11f)
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#1B2B45")
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(17f)
        strokeCap = Paint.Cap.ROUND
    }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(11f)
        strokeCap = Paint.Cap.ROUND
    }
    private val discPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
    }
    private val line2Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        textSize = dp(17f)
    }
    private val line3Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = dp(13f)
        color = Color.parseColor("#8FA3BF")
    }
    private val oval = RectF()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cy = h / 2f
        val radius = minOf(w, h) / 2f - dp(26f)
        if (radius <= 0f) return

        // Disque intérieur doux
        discPaint.color = Color.parseColor("#0D1A2E")
        canvas.drawCircle(cx, cy, radius + dp(2f), discPaint)
        discPaint.color = Color.parseColor("#111F36")
        canvas.drawCircle(cx, cy, radius - dp(8f), discPaint)

        oval.set(cx - radius, cy - radius, cx + radius, cy + radius)

        // Piste complète
        canvas.drawArc(oval, -90f, 360f, false, trackPaint)

        val p = (progress ?: 0f).coerceIn(0f, 1f)
        if (progress != null) {
            val sweep = 360f * p
            if (sweep > 0.5f) {
                val shader: Shader = SweepGradient(
                    cx, cy,
                    intArrayOf(ringColor, Color.parseColor("#3B82F6"), ringColor),
                    floatArrayOf(0f, 0.5f, 1f),
                )
                val matrix = android.graphics.Matrix().apply {
                    postRotate(-90f, cx, cy)
                }
                shader.setLocalMatrix(matrix)
                arcPaint.shader = shader
                glowPaint.shader = shader
                glowPaint.alpha = 48
                canvas.drawArc(oval, -90f, sweep, false, glowPaint)
                canvas.drawArc(oval, -90f, sweep, false, arcPaint)

                val angle = Math.toRadians((-90f + sweep).toDouble())
                val dx = cx + radius * Math.cos(angle).toFloat()
                val dy = cy + radius * Math.sin(angle).toFloat()
                dotPaint.color = Color.parseColor("#E0F2FE")
                canvas.drawCircle(dx, dy, dp(5f), dotPaint)
            }
        } else {
            // Anneau « prêt » : arc décoratif de 300° en dégradé
            val shader = SweepGradient(
                cx, cy,
                intArrayOf(ringColor, Color.parseColor("#3B82F6"), Color.parseColor("#1B2B45"), ringColor),
                floatArrayOf(0f, 0.45f, 0.75f, 1f),
            )
            shader.setLocalMatrix(android.graphics.Matrix().apply { postRotate(-90f, cx, cy) })
            arcPaint.shader = shader
            canvas.drawArc(oval, -90f, 300f, false, arcPaint)
        }

        // Titre
        val compact = title.length <= 6
        titlePaint.textSize = dp(if (compact) 54f else 34f)
        titlePaint.color = titleColor
        val titleY = if (line2.isEmpty() && line3.isEmpty()) cy + titlePaint.textSize / 3f else cy - dp(4f)
        canvas.drawText(title, cx, titleY, titlePaint)

        if (line2.isNotEmpty()) {
            line2Paint.color = ringColor
            canvas.drawText(line2, cx, titleY + dp(30f), line2Paint)
        }
        if (line3.isNotEmpty()) {
            canvas.drawText(line3, cx, titleY + dp(54f), line3Paint)
        }
    }
}
