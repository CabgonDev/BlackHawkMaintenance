package com.cabgon.blackhawk.ui.util

import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView

/**
 * Dispatches the minimal RecyclerView update for a replaced list.
 *
 * Equality is intentionally used as the identity and content contract. The
 * affected adapters receive immutable snapshots from their repositories, so
 * an unequal value is safely rebound as a replacement.
 */
internal fun <T> dispatchListDiff(
    adapter: RecyclerView.Adapter<*>,
    oldItems: List<T>,
    newItems: List<T>
) {
    if (oldItems == newItems) return

    DiffUtil.calculateDiff(object : DiffUtil.Callback() {
        override fun getOldListSize(): Int = oldItems.size
        override fun getNewListSize(): Int = newItems.size

        override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean =
            oldItems[oldItemPosition] == newItems[newItemPosition]

        override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean =
            oldItems[oldItemPosition] == newItems[newItemPosition]
    }).dispatchUpdatesTo(adapter)
}
