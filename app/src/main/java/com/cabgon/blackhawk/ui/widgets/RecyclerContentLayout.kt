package com.cabgon.blackhawk.ui.widgets

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.view.isNotEmpty
import androidx.core.view.isVisible
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

/** A single scrolling list with the existing form as a header, preserving binding IDs.
 * Conversion waits until binding and the fragment's adapter setup have completed.
 */
class RecyclerContentLayout @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {
    private var sourceList: RecyclerView? = null
    private var body: RecyclerView.Adapter<*>? = null
    private var combined: ConcatAdapter? = null
    private var bodyVisible = false
    private val listener = ViewTreeObserver.OnPreDrawListener {
        if (combined == null) install()
        val visible = sourceList?.let(::contentVisible) == true
        if (visible != bodyVisible) {
            val adapter = body
            val concat = combined
            if (adapter != null && concat != null) {
                if (visible) concat.addAdapter(1, adapter) else concat.removeAdapter(adapter)
                bodyVisible = visible
            }
        }
        true
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnPreDrawListener(listener)
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnPreDrawListener(listener)
        super.onDetachedFromWindow()
    }

    private fun install() {
        val content = getChildAt(0) as? ViewGroup ?: return
        val list = findList(content) ?: return
        val adapter = list.adapter ?: return
        val listParent = list.parent as ViewGroup
        val footer = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        // Collect trailing controls from each ancestor, preserving document order.
        // This also handles a list inside a card followed by another form card.
        var branch: View = list
        var parent: ViewGroup? = listParent
        while (parent != null) {
            val index = parent.indexOfChild(branch)
            while (parent.childCount > index + 1) {
                val next = parent.getChildAt(index + 1)
                parent.removeView(next)
                footer.addView(next)
            }
            if (parent === content) break
            branch = parent
            parent = parent.parent as? ViewGroup
        }
        removeView(content)
        sourceList = list
        body = adapter
        bodyVisible = list.isVisible
        val manager = list.layoutManager
        list.adapter = null
        list.layoutManager = null
        // Keep the binding's original view as a zero-size visibility placeholder.
        list.layoutParams = list.layoutParams.apply { width = 0; height = 0 }
        val concat = ConcatAdapter(StaticAdapter(content))
        if (bodyVisible) concat.addAdapter(adapter)
        if (footer.isNotEmpty()) concat.addAdapter(StaticAdapter(footer))
        combined = concat
        addView(RecyclerView(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
            layoutManager = manager ?: LinearLayoutManager(context)
            isNestedScrollingEnabled = true
            this.adapter = concat
            clipToPadding = false
        })
    }

    private fun contentVisible(view: View): Boolean {
        var current: View? = view
        while (current != null && current !== this) {
            if (current.visibility != View.VISIBLE) return false
            current = current.parent as? View
        }
        return true
    }

    private fun findList(group: ViewGroup): RecyclerView? {
        for (index in 0 until group.childCount) {
            val child = group.getChildAt(index)
            if (child is RecyclerView) return child
            if (child is ViewGroup) findList(child)?.let { return it }
        }
        return null
    }

    private class StaticAdapter(private val view: View) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = 1
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            (view.parent as? ViewGroup)?.removeView(view)
            view.layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            return object : RecyclerView.ViewHolder(view) { }
        }
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) = Unit
    }
}
