package com.cabgon.blackhawk.ui.adapters

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.data.SikorskyPartHit
import com.cabgon.blackhawk.databinding.ItemManualHeaderBinding
import com.cabgon.blackhawk.databinding.ItemPartHitBinding

internal fun addCatalogManualTitles(
    hits: List<SikorskyPartHit>,
    manualTitles: Map<String, String>
): List<SikorskyPartHit> = hits.map { hit ->
    if (!hit.manualTitle.isNullOrBlank()) hit
    else hit.copy(manualTitle = manualTitles[hit.assetPath]?.takeIf(String::isNotBlank))
}

class SikorskyPartHitAdapter(
    private val onClick: (SikorskyPartHit) -> Unit
) : ListAdapter<SikorskyPartHitAdapter.Row, RecyclerView.ViewHolder>(RowDiff) {

    private companion object {
        private const val VIEW_TYPE_HEADER = 1
        private const val VIEW_TYPE_HIT = 2

        private val RowDiff = object : DiffUtil.ItemCallback<Row>() {
            override fun areItemsTheSame(oldItem: Row, newItem: Row): Boolean =
                oldItem.stableId == newItem.stableId

            override fun areContentsTheSame(oldItem: Row, newItem: Row): Boolean =
                oldItem == newItem
        }
    }

    private val expandedState = LinkedHashMap<String, Boolean>()
    private var lastHits: List<SikorskyPartHit> = emptyList()

    sealed class Row {
        abstract val stableId: Long

        data class Header(
            val manualPath: String,
            val manualShort: String,
            val count: Int,
            val expanded: Boolean
        ) : Row() {
            override val stableId: Long = stableIdFor("H:$manualPath")
        }

        data class HitRow(
            val manualShort: String,
            val hit: SikorskyPartHit
        ) : Row() {
            override val stableId: Long =
                stableIdFor(hit.sourceRowId?.let { "R:${hit.assetPath}:$it" }
                    ?: "R:${hit.assetPath}:${hit.page}:${hit.partNumber ?: ""}:${hit.nsn ?: ""}:${hit.fig ?: -1}")
        }
    }

    fun submit(list: List<SikorskyPartHit>) {
        lastHits = list
        val groups = buildGroups(lastHits)
        submitList(buildRows(groups))
    }

    private data class ManualGroup(
        val manualPath: String,
        val manualShort: String,
        val hits: List<SikorskyPartHit>,
        val expanded: Boolean
    )

    private fun buildGroups(list: List<SikorskyPartHit>): List<ManualGroup> {
        val grouped = list.groupBy { hit -> hit.assetPath }

        return grouped.map { (manualPath, hitsForManual) ->
            val manualShort = hitsForManual.first().manualTitle?.takeIf(String::isNotBlank)
                ?: displayManualName(manualPath)
            val expanded = expandedState[manualPath] ?: false

            val sortedHits = hitsForManual.sortedWith(
                compareBy<SikorskyPartHit> { it.page }
                    .thenBy { it.fig ?: Int.MAX_VALUE }
            )

            ManualGroup(
                manualPath = manualPath,
                manualShort = manualShort,
                hits = sortedHits,
                expanded = expanded
            )
        }.sortedBy { it.manualShort }
    }

    private fun buildRows(groups: List<ManualGroup>): List<Row> {
        val rows = ArrayList<Row>(groups.size * 2)
        for (g in groups) {
            rows.add(Row.Header(g.manualPath, g.manualShort, g.hits.size, g.expanded))
            if (g.expanded) {
                for (hit in g.hits) {
                    rows.add(Row.HitRow(g.manualShort, hit))
                }
            }
        }
        return rows
    }

    override fun getItemViewType(position: Int): Int {
        return when (getItem(position)) {
            is Row.Header -> VIEW_TYPE_HEADER
            is Row.HitRow -> VIEW_TYPE_HIT
            null -> throw IllegalStateException("Elemento nulo en posición $position")
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            VIEW_TYPE_HEADER -> {
                val b = ItemManualHeaderBinding.inflate(inflater, parent, false)
                HeaderVH(b) { manualShort -> toggleManual(manualShort) }
            }
            VIEW_TYPE_HIT -> {
                val b = ItemPartHitBinding.inflate(inflater, parent, false)
                HitVH(b, onClick)
            }
            else -> throw IllegalArgumentException("viewType desconocido: $viewType")
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = getItem(position)) {
            is Row.Header -> (holder as HeaderVH).bind(row)
            is Row.HitRow -> (holder as HitVH).bind(row.hit, row.manualShort)
            null -> throw IllegalStateException("Elemento nulo en posición $position")
        }
    }

    private fun toggleManual(manualShort: String) {
        val current = expandedState[manualShort] ?: false
        expandedState[manualShort] = !current

        val groups = buildGroups(lastHits)
        submitList(buildRows(groups))
    }

    private class HeaderVH(
        private val b: ItemManualHeaderBinding,
        private val onHeaderClick: (String) -> Unit
    ) : RecyclerView.ViewHolder(b.root) {

        fun bind(header: Row.Header) {
            b.txtManualTitle.text = header.manualShort
            b.txtManualCount.text = b.root.context.getString(R.string.manual_result_count, header.count)
            b.txtManualArrow.text = if (header.expanded) "▼" else "▶"
            b.root.setOnClickListener { onHeaderClick(header.manualPath) }
        }
    }

    private class HitVH(
        private val b: ItemPartHitBinding,
        private val onClick: (SikorskyPartHit) -> Unit
    ) : RecyclerView.ViewHolder(b.root) {

        fun bind(h: SikorskyPartHit, manualShort: String) {
            val pn = h.partNumber ?: "-"
            val fig = h.figureLabel?.takeIf(String::isNotBlank) ?: h.fig?.toString() ?: "-"
            val nsn = h.nsn ?: "-"

            b.txtLine1.text = pn

            b.txtLine2.text = buildString {
                append("Pág ${h.page}")
                if (nsn.isNotBlank() && nsn != "-") {
                    append("  |  NSN $nsn")
                }
                append("  |  FIG $fig")
                h.item?.takeIf(String::isNotBlank)?.let { append("  |  ITEM $it") }
                append("  |  $manualShort")
            }

            b.root.setOnClickListener { onClick(h) }
        }
    }
}

private fun displayManualName(assetPath: String): String {
    val fileName = assetPath.substringAfterLast('/').substringBeforeLast('.')
    return if (fileName.equals("tm55-2835-208-23p", ignoreCase = true)) {
        "APU REPAIR PARTS"
    } else {
        fileName
    }
}

private fun stableIdFor(s: String): Long {
    var h = 1125899906842597L
    for (ch in s) h = 31L * h + ch.code
    return h
}
