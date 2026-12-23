package com.aether.chat.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View

/**
 * Small deterministic waveform used inside voice-note bubbles.
 * Bars are pseudo-random per message id; [progress] (0..1) paints the
 * played portion in the accent colour.
 */
class WaveformView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var progress = 0f
    private val barCount = 30
    private var heights = FloatArray(barCount) { 0.3f + 0.6f * hash01(it * 31 + 7) }

    private val density = resources.displayMetrics.density
    private val inactivePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFB0BEC5.toInt()
        style = Paint.Style.FILL
    }
    private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF008069.toInt()
        style = Paint.Style.FILL
    }

    fun setSeed(seed: Int) {
        heights = FloatArray(barCount) { i -> 0.3f + 0.6f * hash01(seed + i * 31) }
        invalidate()
    }

    fun setProgress(value: Float) {
        val clamped = value.coerceIn(0f, 1f)
        if (clamped != progress) {
            progress = clamped
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val gap = 2f * density
        val barW = (w - gap * (barCount - 1)) / barCount
        if (barW <= 0f) return

        val minBar = 2f * density
        for (i in 0 until barCount) {
            val bh = (h * heights[i]).coerceAtLeast(minBar)
            val left = i * (barW + gap)
            val top = (h - bh) / 2f
            val active = i.toFloat() / barCount < progress
            canvas.drawRoundRect(
                left, top, left + barW, top + bh,
                barW / 2f, barW / 2f,
                if (active) activePaint else inactivePaint
            )
        }
    }

    private fun hash01(x: Int): Float {
        var h = x.toLong() * 0x9E3779B1L
        h = h xor (h shr 16)
        h *= 0x85EBCA6BL
        h = h xor (h shr 13)
        h *= 0xC2B2AE35L
        h = h xor (h shr 16)
        return ((h and 0xFFFF).toFloat()) / 65535f
    }
}
