package com.cabgon.blackhawk.admin.frequencies

import android.text.format.DateFormat
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.databinding.ItemAdminAuditLogBinding
import com.cabgon.blackhawk.ui.util.dispatchListDiff
import java.util.Date

class AdminAuditLogAdapter(
    private val canRollback: Boolean,
    private val onDetails: (AdminFrequenciesRepository.AuditEntry) -> Unit,
    private val onRollback: (AdminFrequenciesRepository.AuditEntry) -> Unit
) : RecyclerView.Adapter<AdminAuditLogAdapter.VH>() {

    private var list: List<AdminFrequenciesRepository.AuditEntry> = emptyList()

    fun submit(newList: List<AdminFrequenciesRepository.AuditEntry>) {
        val oldList = list
        list = newList.toList()
        dispatchListDiff(this, oldList, list)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val b = ItemAdminAuditLogBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(b)
    }

    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(list[position])

    override fun getItemCount(): Int = list.size

    inner class VH(private val b: ItemAdminAuditLogBinding) : RecyclerView.ViewHolder(b.root) {

        fun bind(e: AdminFrequenciesRepository.AuditEntry) {
            val ts = DateFormat.format("yyyy-MM-dd HH:mm", Date(e.ts)).toString()
            b.txtTitle.text = b.root.context.getString(R.string.admin_audit_item_title, e.action, e.version)
            b.txtSub.text = b.root.context.getString(R.string.admin_audit_item_detail, ts, e.shaShort, e.bytes)
            b.txtPath.text = e.releasePath ?: (e.stablePath ?: "-")

            b.btnDetails.setOnClickListener { onDetails(e) }

            val isRollbackCandidate = canRollback && e.action == "publish_frequencies" && !e.releasePath.isNullOrBlank()
            b.btnRollback.visibility = if (isRollbackCandidate) View.VISIBLE else View.GONE
            b.btnRollback.setOnClickListener { onRollback(e) }
        }
    }
}
