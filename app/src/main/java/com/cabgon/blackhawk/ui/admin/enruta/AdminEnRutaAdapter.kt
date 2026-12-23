package com.cabgon.blackhawk.ui.admin.enruta

import android.content.Context
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.recyclerview.widget.RecyclerView
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.databinding.ItemAdminEnrutaBinding
import com.cabgon.blackhawk.ui.compose.BhmTheme
import com.cabgon.blackhawk.ui.compose.ComposeSurfaceFlags
import com.cabgon.blackhawk.ui.util.dispatchListDiff
import java.util.Date
import kotlin.math.roundToInt

class AdminEnRutaAdapter(
    private val canDelete: Boolean,
    private val onOpen: (String) -> Unit,
    private val onDelete: (AdminEnRutaItem) -> Unit
) : RecyclerView.Adapter<AdminEnRutaAdapter.VH>() {

    companion object {
        private const val VIEW_TYPE_LEGACY = 0
        private const val VIEW_TYPE_COMPOSE = 1
        private const val COMPOSE_SURFACE_ID = "admin_enruta_row"
    }

    private val composeEnabled = ComposeSurfaceFlags.isEnabled(COMPOSE_SURFACE_ID)
    private var list: List<AdminEnRutaItem> = emptyList()

    fun submit(newList: List<AdminEnRutaItem>) {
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
            LegacyVH(ItemAdminEnrutaBinding.inflate(LayoutInflater.from(parent.context), parent, false))
        }

    override fun getItemCount(): Int = list.size

    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(list[position])

    abstract class VH(itemView: View) : RecyclerView.ViewHolder(itemView) {
        abstract fun bind(item: AdminEnRutaItem)
    }

    private inner class LegacyVH(
        private val binding: ItemAdminEnrutaBinding,
    ) : VH(binding.root) {
        override fun bind(item: AdminEnRutaItem) {
            val state = item.toRowUiState(binding.root.context, canDelete)
            binding.txtMat.text = state.title
            binding.txtSub.text = state.subtitle
            binding.btnOpen.setOnClickListener { onOpen(item.matAeronave) }
            binding.btnDelete.visibility = if (state.showDelete) View.VISIBLE else View.GONE
            binding.btnDelete.setOnClickListener { onDelete(item) }
        }
    }

    private inner class ComposeVH(context: Context) : VH(
        ComposeView(context).apply {
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                bottomMargin = TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_DIP,
                    10f,
                    context.resources.displayMetrics,
                ).roundToInt()
            }
            setViewCompositionStrategy(
                ViewCompositionStrategy.DisposeOnDetachedFromWindowOrReleasedFromPool,
            )
        },
    ) {
        private val composeView: ComposeView = itemView as ComposeView

        override fun bind(item: AdminEnRutaItem) {
            val state = item.toRowUiState(composeView.context, canDelete)
            composeView.setContent {
                BhmTheme {
                    AdminEnRutaRow(
                        uiState = state,
                        onOpen = { onOpen(item.matAeronave) },
                        onDelete = { onDelete(item) },
                    )
                }
            }
        }
    }
}

private fun AdminEnRutaItem.toRowUiState(
    context: Context,
    canDelete: Boolean,
): AdminEnRutaRowUiState {
    val timestamp = if (lastEditTimestamp > 0L) {
        DateFormat.format("yyyy-MM-dd HH:mm", Date(lastEditTimestamp)).toString()
    } else {
        "—"
    }
    return AdminEnRutaRowUiState(
        title = context.getString(
            R.string.admin_en_ruta_aircraft,
            matAeronave,
            categoria.ifBlank { "—" },
        ),
        subtitle = context.getString(
            R.string.admin_en_ruta_row_detail,
            ubicacion.ifBlank { "—" },
            timestamp,
        ),
        openLabel = context.getString(R.string.admin_enruta_open),
        deleteLabel = context.getString(R.string.admin_enruta_delete),
        showDelete = canDelete,
    )
}
