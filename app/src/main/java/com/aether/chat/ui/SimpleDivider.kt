package com.aether.chat.ui

import android.graphics.Canvas
import android.graphics.Paint
import androidx.recyclerview.widget.RecyclerView

/** WhatsApp-style hairline divider that starts to the right of the avatar. */
class SimpleDivider(private val insetDp: Float = 76f) : RecyclerView.ItemDecoration() {

    private val density = android.content.res.Resources.getSystem().displayMetrics.density
    private val inset = (insetDp * density).toInt()
    private val paint = Paint().apply { color = 0xFFE0E0E0.toInt() }
    private val thickness = (1 * density).toInt().coerceAtLeast(1)

    override fun onDraw(c: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        val childCount = parent.childCount
        for (i in 0 until childCount - 1) {
            val child = parent.getChildAt(i)
            val top = child.bottom
            val left = parent.paddingLeft + inset
            val right = parent.width - parent.paddingRight
            c.drawRect(left.toFloat(), top.toFloat(), right.toFloat(), (top + thickness).toFloat(), paint)
        }
    }
}
