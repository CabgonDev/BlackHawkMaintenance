package com.cabgon.blackhawk.ui.fragments

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import com.cabgon.blackhawk.R
import kotlin.math.roundToInt

/** Draw the tree in the leading gutter, leaving the entire card available for touch. */
internal class ManualTreeDecoration(context: Context) : RecyclerView.ItemDecoration() {
    private val density = context.resources.displayMetrics.density
    private val step = (12 * density).roundToInt()
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.bhm_outline)
        alpha = 110
        strokeWidth = density
    }
    private var rows: List<IadsManualTree.Row> = emptyList()
    private var guides = IntArray(0)

    fun setRows(visible: List<IadsManualTree.Row>) {
        rows = visible
        guides = IntArray(rows.size)
        // One bit per level. A line continues past a row only if a sibling follows
        // at that level, even when that sibling is outside the viewport.
        var following = 0
        for (i in rows.indices.reversed()) {
            val level = 1 shl rows[i].depth
            guides[i] = following
            following = (following and (level - 1)) or level
        }
    }

    override fun getItemOffsets(outRect: Rect, view: View, parent: RecyclerView, state: RecyclerView.State) {
        val depth = rows.getOrNull(parent.getChildAdapterPosition(view))?.depth ?: 0
        outRect.setEmpty()
        if (parent.layoutDirection == View.LAYOUT_DIRECTION_RTL) outRect.right = depth * step
        else outRect.left = depth * step
    }

    override fun onDraw(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        if (rows.isEmpty()) return
        val rtl = parent.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val start = if (rtl) parent.width - parent.paddingRight else parent.paddingLeft
        val dx = if (rtl) -step else step
        for (i in 0 until parent.childCount) {
            val view = parent.getChildAt(i)
            val position = parent.getChildAdapterPosition(view)
            val depth = rows.getOrNull(position)?.depth ?: continue
            val top = view.top - (view.layoutParams as RecyclerView.LayoutParams).topMargin.toFloat()
            val middle = (view.top + view.bottom) / 2f
            for (level in 1..depth) {
                val x = start + (level - 0.5f) * dx
                val continues = guides[position] and (1 shl level) != 0
                if (level == depth) canvas.drawLine(x, middle, x + dx / 2f, middle, line)
                if (continues || level == depth) {
                    canvas.drawLine(x, top, x, if (continues) view.bottom.toFloat() else middle, line)
                }
            }
        }
    }
}
