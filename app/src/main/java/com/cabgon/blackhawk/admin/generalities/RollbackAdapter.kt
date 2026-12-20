package com.cabgon.blackhawk.admin.generalities

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.admin.generalities.AdminGeneralitiesRollbackFragment.RollbackItem
import com.cabgon.blackhawk.databinding.ItemAdminGeneralitiesRollbackBinding
import com.cabgon.blackhawk.ui.util.dispatchListDiff

class RollbackAdapter(
    private val onRollback: (RollbackItem) -> Unit
) : RecyclerView.Adapter<RollbackAdapter.VH>() {

    private val items = mutableListOf<RollbackItem>()

    fun submit(list: List<RollbackItem>) {
        val oldItems = items.toList()
        items.clear()
        items.addAll(list)
        dispatchListDiff(this, oldItems, items.toList())
    }

    inner class VH(private val b: ItemAdminGeneralitiesRollbackBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(item: RollbackItem) {
            b.txtMain.text = b.root.context.getString(
                R.string.admin_generalities_rollback_summary, item.version, item.bytes, item.sha256.take(8)
            )
            b.txtMeta.text = b.root.context.getString(R.string.admin_generalities_rollback_path, item.releasePath)

            // ✅ Evitar sombra de 'it' (en click listener 'it' es View)
            b.btnRollback.setOnClickListener { onRollback(item) }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val b = ItemAdminGeneralitiesRollbackBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(b)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size
}
