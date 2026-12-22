package com.cabgon.blackhawk.admin.frequencies

import android.content.Context
import android.text.format.DateFormat
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.recyclerview.widget.RecyclerView
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.databinding.ItemAdminAuditLogBinding
import com.cabgon.blackhawk.ui.compose.BhmTheme
import com.cabgon.blackhawk.ui.compose.ComposeSurfaceFlags
import com.cabgon.blackhawk.ui.util.dispatchListDiff
import java.util.Date

class AdminAuditLogAdapter(
    private val canRollback: Boolean,
    private val onDetails: (AdminFrequenciesRepository.AuditEntry) -> Unit,
    private val onRollback: (AdminFrequenciesRepository.AuditEntry) -> Unit
) : RecyclerView.Adapter<AdminAuditLogAdapter.VH>() {

    companion object {
        private const val VIEW_TYPE_LEGACY = 0
        private const val VIEW_TYPE_COMPOSE = 1
        private const val COMPOSE_SURFACE_ID = "admin_audit_log_row"
    }

    private val composeEnabled = ComposeSurfaceFlags.isEnabled(COMPOSE_SURFACE_ID)
    private var list: List<AdminFrequenciesRepository.AuditEntry> = emptyList()

    fun submit(newList: List<AdminFrequenciesRepository.AuditEntry>) {
        val oldList = list
        list = newList.toList()
        dispatchListDiff(this, oldList, list)
    }

    override fun getItemViewType(position: Int): Int =
        if (composeEnabled) VIEW_TYPE_COMPOSE else VIEW_TYPE_LEGACY

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        if (viewType == VIEW_TYPE_COMPOSE) {
            ComposeVH(parent.context)
        } else {
            LegacyVH(ItemAdminAuditLogBinding.inflate(LayoutInflater.from(parent.context), parent, false))
        }

    override fun onBindViewHolder(holder: VH, position: Int) {
        holder.bind(list[position])
    }

    override fun getItemCount(): Int = list.size

    abstract class VH(itemView: View) : RecyclerView.ViewHolder(itemView) {
        abstract fun bind(entry: AdminFrequenciesRepository.AuditEntry)
    }

    private inner class LegacyVH(
        private val binding: ItemAdminAuditLogBinding,
    ) : VH(binding.root) {

        override fun bind(entry: AdminFrequenciesRepository.AuditEntry) {
            val ts = DateFormat.format("yyyy-MM-dd HH:mm", Date(entry.ts)).toString()
            binding.txtTitle.text =
                binding.root.context.getString(R.string.admin_audit_item_title, entry.action, entry.version)
            binding.txtSub.text =
                binding.root.context.getString(R.string.admin_audit_item_detail, ts, entry.shaShort, entry.bytes)
            binding.txtPath.text = entry.releasePath ?: (entry.stablePath ?: "-")

            binding.btnDetails.setOnClickListener { onDetails(entry) }

            val isRollbackCandidate =
                canRollback && entry.action == "publish_frequencies" && !entry.releasePath.isNullOrBlank()
            binding.btnRollback.visibility = if (isRollbackCandidate) View.VISIBLE else View.GONE
            binding.btnRollback.setOnClickListener { onRollback(entry) }
        }
    }

    private inner class ComposeVH(context: Context) : VH(
        ComposeView(context).apply {
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            setViewCompositionStrategy(
                ViewCompositionStrategy.DisposeOnDetachedFromWindowOrReleasedFromPool,
            )
        },
    ) {
        private val composeView: ComposeView = itemView as ComposeView

        override fun bind(entry: AdminFrequenciesRepository.AuditEntry) {
            val ts = DateFormat.format("yyyy-MM-dd HH:mm", Date(entry.ts)).toString()
            val isRollbackCandidate =
                canRollback && entry.action == "publish_frequencies" && !entry.releasePath.isNullOrBlank()
            val uiState = AdminAuditLogRowUiState(
                title = composeView.context.getString(
                    R.string.admin_audit_item_title,
                    entry.action,
                    entry.version,
                ),
                subtitle = composeView.context.getString(
                    R.string.admin_audit_item_detail,
                    ts,
                    entry.shaShort,
                    entry.bytes,
                ),
                path = entry.releasePath ?: (entry.stablePath ?: "-"),
                detailsLabel = composeView.context.getString(R.string.detalle),
                rollbackLabel = composeView.context.getString(R.string.layout_rollback),
                showRollback = isRollbackCandidate,
            )

            composeView.setContent {
                BhmTheme {
                    AdminAuditLogRow(
                        uiState = uiState,
                        onDetails = { onDetails(entry) },
                        onRollback = { onRollback(entry) },
                    )
                }
            }
        }
    }
}
