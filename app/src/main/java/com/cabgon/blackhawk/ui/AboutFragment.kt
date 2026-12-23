package com.cabgon.blackhawk.ui

import android.os.Bundle
import android.os.StatFs
import android.text.format.Formatter
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.annotation.StringRes
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.cabgon.blackhawk.BuildConfig
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.content.OfflineArtifact
import com.cabgon.blackhawk.content.OfflineInventory
import com.cabgon.blackhawk.content.OfflineSource
import com.cabgon.blackhawk.content.PackageInventory
import com.cabgon.blackhawk.content.frequencies.FrequenciesUpdateManager
import com.cabgon.blackhawk.content.frequencies.availableCounts
import com.cabgon.blackhawk.content.generalities.GeneralitiesUpdateManager
import com.cabgon.blackhawk.data.PackageManager.Pkg
import com.cabgon.blackhawk.data.user.UserSessionStore
import com.cabgon.blackhawk.ui.compose.AboutCardIconKey
import com.cabgon.blackhawk.ui.compose.AboutCardUiState
import com.cabgon.blackhawk.ui.compose.AboutInfoRowUiState
import com.cabgon.blackhawk.ui.compose.AboutScreen
import com.cabgon.blackhawk.ui.compose.AboutScreenUiState
import com.cabgon.blackhawk.ui.compose.BhmTheme
import com.cabgon.blackhawk.util.Prefs
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AboutFragment : Fragment() {
    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = ComposeView(requireContext()).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val screenState = mutableStateOf(
            AboutScreenUiState(
                versionText = getString(R.string.about_version, BuildConfig.VERSION_NAME),
                buildText = getString(R.string.about_build, BuildConfig.VERSION_CODE)
            )
        )
        (view as ComposeView).setContent {
            BhmTheme {
                AboutScreen(
                    uiState = screenState.value,
                    onRefresh = { refresh(screenState) }
                )
            }
        }
        refresh(screenState)
    }

    private fun refresh(screenState: MutableState<AboutScreenUiState>) {
        if (screenState.value.isRefreshing) return
        screenState.value = screenState.value.copy(
            cards = emptyList(),
            statusMessage = getString(R.string.about_fetching),
            statusIsLive = true,
            isRefreshing = true
        )

        val context = requireContext().applicationContext
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        val profile = uid?.let {
            UserSessionStore(context).getProfile()?.takeIf { profile -> profile.uid == it }
        }
        fun display(value: String): String = value.ifBlank { getString(R.string.about_no_value) }

        val account = profile?.let {
            listOf(
                Row(R.string.about_name, display(it.nombre)),
                Row(R.string.about_grade, display(it.grado)),
                Row(R.string.about_registration, display(it.matricula)),
                Row(R.string.about_specialty, display(it.especialidad))
            )
        }.orEmpty()
        addCard(
            screenState,
            getString(R.string.about_account),
            AboutCardIconKey.ACCOUNT,
            rows = account,
            note = getString(R.string.about_profile_unavailable).takeIf { profile == null }
        )

        val selected = Prefs.getPackage(context)
        val transfer = uid?.let { ManualDownloadService.find(it, null) }
        val plan = (transfer?.work as? ManualDownloadWork.Release)?.plan

        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val generalities = withContext(Dispatchers.IO) {
                    GeneralitiesUpdateManager.loadLocalManifest(context)?.let {
                        Triple(
                            GeneralitiesUpdateManager.localVersion(context),
                            it.sections.size,
                            GeneralitiesUpdateManager.generalitiesFile(context).length()
                        )
                    }
                }
                val generalitiesRows = generalities?.let {
                    listOf(
                        Row(R.string.about_ota_version, it.first.toString()),
                        Row(R.string.about_sections, it.second.toString()),
                        Row(R.string.about_space_used, size(it.third))
                    )
                }.orEmpty()
                addCard(
                    screenState,
                    getString(R.string.generalidades),
                    AboutCardIconKey.GENERALITIES,
                    rows = generalitiesRows,
                    note = getString(R.string.about_generalities_missing)
                        .takeIf { generalities == null }
                )

                val frequencies = withContext(Dispatchers.IO) {
                    FrequenciesUpdateManager.loadLocalCatalog(context)?.let { catalog ->
                        catalog.version to catalog.manifest.availableCounts()
                    }
                }
                val frequenciesRows = frequencies?.let { (version, counts) ->
                    listOf(
                        Row(
                            R.string.about_ota_version,
                            version.takeIf { it > 0L }?.toString()
                                ?: getString(R.string.about_no_value)
                        ),
                        Row(
                            R.string.about_available_frequencies,
                            counts.frequencies.toString()
                        ),
                        Row(
                            R.string.about_distinct_airports,
                            counts.airports.toString()
                        )
                    )
                }.orEmpty()
                addCard(
                    screenState,
                    getString(R.string.frecuencias),
                    AboutCardIconKey.FREQUENCIES,
                    rows = frequenciesRows,
                    note = getString(R.string.about_frequencies_missing)
                        .takeIf { frequencies == null }
                )
                addCard(
                    screenState,
                    getString(R.string.about_packages),
                    AboutCardIconKey.PACKAGES,
                    rows = listOf(
                        Row(
                            R.string.about_free_storage,
                            size(StatFs(context.filesDir.absolutePath).availableBytes)
                        )
                    )
                )
                for (entry in Pkg.entries.sortedBy { it.name != selected }) {
                    val pkg = withContext(Dispatchers.IO) {
                        OfflineInventory.read(context, entry, plan)
                    }
                    val note = getString(R.string.about_selected_package)
                        .takeIf { pkg.pkg.name == selected }
                    addCard(
                        screenState,
                        pkg.pkg.name,
                        AboutCardIconKey.MANUALS,
                        packageRows(pkg),
                        note,
                        available = pkg.manualAvailable,
                        total = pkg.manualTotal
                    )
                }
                screenState.value = screenState.value.copy(
                    statusMessage = null,
                    statusIsLive = false
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                screenState.value = screenState.value.copy(
                    statusMessage = getString(R.string.about_display_error),
                    statusIsLive = true
                )
            } finally {
                screenState.value = screenState.value.copy(isRefreshing = false)
            }
        }
    }

    private fun packageRows(pkg: PackageInventory): List<Row> = buildList {
        val catalog = if (pkg.releaseVersion != null) {
            getString(
                if (pkg.releaseVerified) {
                    R.string.about_release_verified
                } else {
                    R.string.about_release_repair
                },
                pkg.releaseVersion
            )
        } else {
            pkg.catalogVersion?.let { getString(R.string.about_catalog_version, it) }
                ?: getString(
                    if (pkg.manualTotal == null) {
                        R.string.about_catalog_missing
                    } else {
                        R.string.about_catalog_builtin
                    }
                )
        }
        add(Row(R.string.about_catalog, catalog))
        pkg.pendingReleaseVersion?.let {
            add(Row(R.string.about_pending_update, getString(R.string.about_release_pending, it)))
        }
        add(Row(R.string.about_query_index, artifactDetail(pkg.queryIndex)))
        pkg.indexVersion?.let {
            add(Row(R.string.about_query_index_version, it.toString()))
        }
        add(Row(R.string.about_parts_index, artifactDetail(pkg.partsIndex)))
        pkg.manualTotal?.let { total ->
            add(
                Row(
                    R.string.about_manuals_label,
                    getString(R.string.about_manuals_count, pkg.manualAvailable, total)
                )
            )
            val missing = total - pkg.manualAvailable
            val status = when {
                missing == 0 && total > 0 -> getString(R.string.about_manuals_complete)
                pkg.pendingBytes != null && missing > 0 ->
                    resources.getQuantityString(
                        R.plurals.about_manuals_pending_size,
                        missing,
                        missing,
                        size(pkg.pendingBytes)
                    )

                else -> resources.getQuantityString(
                    R.plurals.about_manuals_missing,
                    missing,
                    missing
                )
            }
            add(Row(R.string.about_manuals_status, status))
        }
        add(Row(R.string.about_space_used, size(pkg.localBytes)))
    }

    private fun artifactDetail(artifact: OfflineArtifact): String = when (artifact.source) {
        OfflineSource.DOWNLOADED -> getString(R.string.about_item_downloaded, size(artifact.bytes))
        OfflineSource.BUNDLED -> getString(R.string.about_item_builtin)
        OfflineSource.MISSING -> getString(R.string.about_item_missing)
        OfflineSource.REPAIR -> getString(R.string.about_item_repair, size(artifact.bytes))
    }

    private data class Row(@StringRes val label: Int, val value: String)

    private fun addCard(
        screenState: MutableState<AboutScreenUiState>,
        title: String,
        iconKey: AboutCardIconKey,
        rows: List<Row>,
        note: String? = null,
        available: Int = 0,
        total: Int? = null
    ) {
        val cardState = AboutCardUiState(
            title = title,
            iconKey = iconKey,
            note = note,
            rows = rows.map { row ->
                AboutInfoRowUiState(getString(row.label), row.value)
            },
            available = available,
            total = total
        )
        screenState.value = screenState.value.copy(
            cards = screenState.value.cards + cardState
        )
    }

    private fun size(bytes: Long) = Formatter.formatFileSize(requireContext(), bytes)
}
