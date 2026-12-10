package com.cabgon.blackhawk.ui.fragments

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cabgon.blackhawk.ai.LocalRetriever
import com.cabgon.blackhawk.ai.TechnicalQueryPlanner
import com.cabgon.blackhawk.ai.Translator
import com.cabgon.blackhawk.data.PackageManager
import com.cabgon.blackhawk.data.RAGIndex
import com.cabgon.blackhawk.manuals.update.ManualCatalogStore
import com.cabgon.blackhawk.util.AppLog
import com.cabgon.blackhawk.util.Prefs
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AiQueryViewModel(application: Application) : AndroidViewModel(application) {

    sealed interface UiState {
        data object CheckingIndex : UiState
        data object IndexUnavailable : UiState
        data object Ready : UiState
        data object Searching : UiState
        data object SearchFailed : UiState
        data class Results(
            val hits: List<RAGIndex.Hit>,
            val manualTitles: Map<String, String> = emptyMap()
        ) : UiState
    }

    val pkg = Prefs.getPackage(application).let { saved ->
        PackageManager.Pkg.entries.firstOrNull { it.name == saved } ?: PackageManager.Pkg.IADS
    }
    private val indexPath = PackageManager.indexAssetPath(pkg)
    private val _state = MutableStateFlow<UiState>(UiState.CheckingIndex)
    val state = _state.asStateFlow()
    var queryDraft: String = ""
    var expandedManuals: Set<String> = emptySet()
    private var manualTitles: Map<String, String> = emptyMap()

    init {
        viewModelScope.launch {
            val (available, titles) = try {
                withContext(Dispatchers.IO) {
                    val resolvedTitles = try {
                        ManualCatalogStore.resolveManualTitles(application, pkg)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        AppLog.w(TAG, "Could not resolve manual titles", error)
                        emptyMap()
                    }
                    val indexAvailable = RAGIndex.openFromFilesOrNull(application, indexPath)?.use { true } ?: false
                    indexAvailable to resolvedTitles
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                AppLog.w(TAG, "Could not open the local search index", error)
                false to emptyMap()
            }
            manualTitles = titles
            _state.value = if (available) UiState.Ready else UiState.IndexUnavailable
        }
    }

    fun search() {
        val query = queryDraft.trim()
        if (query.isBlank() || !state.value.canSearch()) return
        expandedManuals = emptySet()
        _state.value = UiState.Searching

        viewModelScope.launch {
            val result = try {
                withContext(Dispatchers.IO) { searchIndex(query) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                AppLog.w(TAG, "Local manual search failed", error)
                UiState.SearchFailed
            }
            _state.value = result
        }
    }

    private suspend fun searchIndex(query: String): UiState {
        val index = RAGIndex.openFromFilesOrNull(getApplication(), indexPath)
            ?: return UiState.IndexUnavailable
        return index.use { localIndex ->
            val translator = Translator(getApplication())
            try {
                val plan = buildSearchPlan(query, translator)
                UiState.Results(retrieveWithPlan(plan, LocalRetriever(localIndex)), manualTitles)
            } finally {
                translator.close()
            }
        }
    }

    private suspend fun buildSearchPlan(query: String, translator: Translator): TechnicalQueryPlanner.Plan {
        val translated = try {
            translator.ensureModels()
            translator.esToEn(query)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            query
        }
        return TechnicalQueryPlanner.build(original = query, translated = translated)
    }

    private suspend fun retrieveWithPlan(
        plan: TechnicalQueryPlanner.Plan,
        retriever: LocalRetriever
    ): List<RAGIndex.Hit> {
        data class Candidate(val hit: RAGIndex.Hit, val queryOrder: Int)

        val candidates = ArrayList<Candidate>()
        plan.queries.forEachIndexed { index, query ->
            coroutineContext.ensureActive()
            retriever.retrieve(query, limit = 60).forEach { candidates += Candidate(it, index) }
        }

        val filteredCandidates = candidates.filterNot { isPartsManual(it.hit.manual) }
        if (filteredCandidates.isEmpty()) return emptyList()

        fun normalizedScore(hit: RAGIndex.Hit): Double = if (hit.score == 0.0) 1e9 else hit.score
        fun tokenBoost(hit: RAGIndex.Hit): Int {
            val text = (hit.snippet + " " + hit.manual).lowercase()
            return plan.keywords.count { token -> token.length >= 3 && text.contains(token.lowercase()) }
        }

        return filteredCandidates
            .groupBy { "${it.hit.manual}:${it.hit.page}" }
            .map { (_, group) ->
                group.minWith(compareBy<Candidate> { normalizedScore(it.hit) }.thenBy { it.queryOrder })
            }
            .sortedWith(
                compareBy<Candidate> { normalizedScore(it.hit) }
                    .thenByDescending { tokenBoost(it.hit) }
                    .thenBy { it.queryOrder }
            )
            .map { it.hit }
            .take(100)
    }

    private fun isPartsManual(manual: String): Boolean {
        val normalized = manual.lowercase().replace('\\', '/')
        val fileName = normalized.substringAfterLast('/')

        if (Regex("""(^|[/_\s.-])23p($|[/_\s.-])""").containsMatchIn(normalized)) return true
        if (Regex("""(^|[/_\s.-])ipc($|[/_\s.-])""").containsMatchIn(normalized)) return true

        val partsTerms = listOf(
            "repair parts",
            "parts and special tools",
            "special tools list",
            "illustrated parts",
            "parts catalog",
            "parts catalogue",
            "catalogo de partes",
            "catalogo ilustrado",
            "catalogue of parts",
            "manual de partes",
            "parts manual"
        )

        if (partsTerms.any { normalized.contains(it) }) return true

        return fileName.contains("parts") &&
            (fileName.contains("catalog") || fileName.contains("ipc") || fileName.contains("repair") || fileName.contains("rpstl"))
    }

    private companion object {
        const val TAG = "AiQueryViewModel"
    }
}

internal fun AiQueryViewModel.UiState.canSearch(): Boolean = when (this) {
    AiQueryViewModel.UiState.Ready,
    AiQueryViewModel.UiState.SearchFailed,
    is AiQueryViewModel.UiState.Results -> true
    else -> false
}
