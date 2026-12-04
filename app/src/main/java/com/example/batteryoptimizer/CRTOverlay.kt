package com.example.batteryoptimizer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import kotlin.random.Random

/**
 * Independent CRT / Glitch visual overlay rendering:
 * scanlines, RGB split bands, horizontal glitch distortion, noise, flicker,
 * static interference, CRT vignette, and green/blue phosphor tint.
 */
class CRTOverlay @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    enum class ColorMode { GREEN, BLUE }

    var intensity: Float = 0.75f
        set(value) {
            field = value.coerceIn(0f, 1f)
            invalidate()
        }

    var colorMode: ColorMode = ColorMode.GREEN
        set(value) {
            field = value
            invalidate()
        }

    var isRunning: Boolean = false
        private set

    private val scanlinePaint = Paint()
    private val tintPaint = Paint()
    private val rgbPaint = Paint()
    private val noisePaint = Paint()
    private val vignettePaint = Paint()
    private var vignetteShader: RadialGradient? = null

    private val random = Random(System.currentTimeMillis())
    private var frameTick = 0

    private val frameRunnable = object : Runnable {
        override fun run() {
            if (!isRunning) return
            frameTick++
            invalidate()
            postDelayed(this, 33L) // ~30 FPS independent animation loop
        }
    }

    fun startEffect() {
        if (isRunning) return
        isRunning = true
        visibility = VISIBLE
        removeCallbacks(frameRunnable)
        post(frameRunnable)
    }

    fun stopEffect() {
        isRunning = false
        removeCallbacks(frameRunnable)
        visibility = GONE
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(frameRunnable)
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            val radius = maxOf(w, h) * 0.72f
            vignetteShader = RadialGradient(
                w / 2f,
                h / 2f,
                radius,
                intArrayOf(Color.TRANSPARENT, Color.argb(140, 0, 0, 0)),
                floatArrayOf(0.55f, 1f),
                Shader.TileMode.CLAMP
            )
            vignettePaint.shader = vignetteShader
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f || intensity <= 0.01f) return

        // 1. Phosphor tint + subtle flicker
        val flickerAlpha = ((0.06f + random.nextFloat() * 0.08f) * intensity * 255).toInt()
        tintPaint.color = when (colorMode) {
            ColorMode.GREEN -> Color.argb(flickerAlpha, 0, 255, 110)
            ColorMode.BLUE -> Color.argb(flickerAlpha, 30, 144, 255)
        }
        canvas.drawRect(0f, 0f, w, h, tintPaint)

        // 2. Scanlines
        val scanAlpha = (75 * intensity).toInt().coerceIn(0, 120)
        scanlinePaint.color = Color.argb(scanAlpha, 0, 0, 0)
        scanlinePaint.strokeWidth = 2f
        var y = 0f
        while (y < h) {
            canvas.drawLine(0f, y, w, y, scanlinePaint)
            y += 6f
        }

        // 3. Glitch distortion & RGB split bands
        val bandCount = (1 + (intensity * 5).toInt())
        if (random.nextFloat() < 0.35f + intensity * 0.5f) {
            for (i in 0 until bandCount) {
                val bandY = random.nextFloat() * h
                val bandH = 6f + random.nextFloat() * 28f * intensity
                val shift = (random.nextFloat() - 0.5f) * 32f * intensity

                rgbPaint.color = Color.argb((70 * intensity).toInt(), 255, 0, 60)
                canvas.drawRect(shift, bandY, w + shift, bandY + bandH, rgbPaint)

                rgbPaint.color = Color.argb((70 * intensity).toInt(), 0, 240, 255)
                canvas.drawRect(-shift, bandY + 2f, w - shift, bandY + bandH + 2f, rgbPaint)
            }
        }

        // 4. Static interference horizontal tear lines
        val staticLines = (2 + intensity * 10).toInt()
        noisePaint.strokeWidth = 2f
        for (i in 0 until staticLines) {
            val lineY = random.nextFloat() * h
            val startX = random.nextFloat() * (w * 0.5f)
            val endX = startX + random.nextFloat() * (w * 0.6f)
            noisePaint.color = Color.argb((90 * intensity).toInt(), 220, 255, 240)
            canvas.drawLine(startX, lineY, endX.coerceAtMost(w), lineY, noisePaint)
        }

        // 5. Noise speckles
        val dotCount = (25 * intensity).toInt()
        for (i in 0 until dotCount) {
            val nx = random.nextFloat() * w
            val ny = random.nextFloat() * h
            val bright = if (random.nextBoolean()) 255 else 30
            noisePaint.color = Color.argb((80 * intensity).toInt(), bright, bright, bright)
            canvas.drawRect(nx, ny, nx + 3f, ny + 3f, noisePaint)
        }

        // 6. CRT Vignette
        vignettePaint.alpha = (255 * intensity).toInt().coerceIn(40, 255)
        canvas.drawRect(0f, 0f, w, h, vignettePaint)
    }
}
