package com.cabgon.blackhawk.ui

import android.content.Context
import androidx.core.view.isVisible
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.ai.update.AiUpdateManager
import com.cabgon.blackhawk.databinding.ActivityStartupBinding

internal data class DownloadPlan(
    val indexBytes: Long?,
    val manualBytes: Long?,
    val contentReleaseBytes: Long = 0L,
    private val confirmedUnknownSize: Boolean = false
) {
    val totalBytes: Long?
        get() = if (indexBytes == null || manualBytes == null) null
        else indexBytes + manualBytes + contentReleaseBytes

    val needsIadsConsent: Boolean
        get() = confirmedUnknownSize || (indexBytes ?: 0L) > 0L ||
            (manualBytes ?: 0L) > 0L || contentReleaseBytes > 0L

    fun iadsConfirmationMessage(context: Context, formatSize: (Long) -> String): String? {
        if (!needsIadsConsent) return null
        if (manualBytes == 0L && contentReleaseBytes == 0L) {
            return if (indexBytes == null) context.getString(R.string.startup_iads_offline_index_unknown)
            else context.getString(R.string.startup_iads_offline_index_message, formatSize(indexBytes))
        }
        val total = totalBytes
        return when {
            total != null -> context.getString(R.string.startup_iads_offline_download_message, formatSize(total))
            manualBytes != null && manualBytes > 0L ->
                context.getString(R.string.startup_iads_offline_download_partial, formatSize(manualBytes))
            else -> context.getString(R.string.startup_iads_offline_download_unknown)
        }
    }

    companion object {
        /** Only called after checking the index. A missing size here refers to a
         * confirmed transfer. A failed verification throws instead of returning a plan. */
        suspend fun verifiedIads(
            pendingIndex: AiUpdateManager.PendingIndex?,
            verifyManuals: suspend () -> Long?
        ): DownloadPlan {
            val index = if (pendingIndex == null) 0L else pendingIndex.bytes
            val manuals = verifyManuals()
            return DownloadPlan(index, manuals, confirmedUnknownSize = index == null || manuals == null)
        }
    }
}

/** An estimate is advisory. Only a successful check and a complete inventory allow entry. */
internal sealed interface ManualStartup {
    data object Ready : ManualStartup
    data object Incomplete : ManualStartup
    data class Download(val bytes: Long?) : ManualStartup

    companion object {
        suspend fun resolve(
            estimate: Long?,
            indexesFailed: Boolean,
            verify: suspend () -> Long?,
            inventoryComplete: suspend () -> Boolean
        ): ManualStartup {
            // Missing files of unknown size still require a transfer. A timeout during
            // the earlier estimate, on the other hand, does not prove anything is missing.
            val pending = estimate?.takeIf { it > 0L } ?: verify()
            return when {
                pending != 0L -> Download(pending)
                indexesFailed || !inventoryComplete() -> Incomplete
                else -> Ready
            }
        }
    }
}

internal fun ActivityStartupBinding.renderManualTransfer(
    state: ManualDownloadState,
    formatSize: (Long) -> String
) {
    val context = root.context
    val downloading = state.downloading
    btnDownloadInBackground.isVisible = downloading
    btnCancelManualDownload.isVisible = downloading
    manualProgressBlock.isVisible = downloading
    pbOta.isVisible = !downloading
    txtOtaStatus.isVisible = true
    if (!downloading) {
        txtOtaStatus.setText(
            if (state.cancelRequested) R.string.manual_background_cancelling
            else R.string.startup_checking_updates
        )
        return
    }

    txtOtaStatus.text = state.title ?: context.getString(R.string.manual_background_preparing)
    txtManualTotalProgress.isVisible = state.percent != null
    progressManualTotal.isVisible = state.percent != null
    state.percent?.let {
        txtManualTotalProgress.text = context.getString(R.string.startup_manual_total_progress, it)
        progressManualTotal.setProgressCompat(it, true)
    }
    txtManualItemProgress.text = when {
        state.transferred != null && state.total != null && state.total > 0 -> context.getString(
            R.string.manual_background_bytes, state.title.orEmpty(),
            formatSize(state.transferred), formatSize(state.total)
        )
        state.itemPercent != null -> context.getString(
            R.string.startup_manual_item_progress, state.title.orEmpty(), state.itemPercent
        )
        else -> ""
    }
    progressManualItem.isVisible = state.itemPercent != null
    progressManualItem.setProgressCompat(state.itemPercent ?: 0, true)
}
