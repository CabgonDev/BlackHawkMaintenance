package com.cabgon.blackhawk.admin.generalities

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.ai.await
import com.cabgon.blackhawk.databinding.FragmentAdminGeneralitiesRollbackBinding
import com.cabgon.blackhawk.util.AppLog
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.cabgon.blackhawk.admin.restoreContentRelease
import com.cabgon.blackhawk.content.ContentOtaPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class AdminGeneralitiesRollbackFragment : Fragment() {

    private var _b: FragmentAdminGeneralitiesRollbackBinding? = null
    private val b get() = _b!!

    private val db = FirebaseFirestore.getInstance()
    private val auth = FirebaseAuth.getInstance()

    private lateinit var adapter: RollbackAdapter

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _b = FragmentAdminGeneralitiesRollbackBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        adapter = RollbackAdapter { item -> rollback(item) }

        b.recycler.layoutManager = LinearLayoutManager(requireContext())
        b.recycler.adapter = adapter

        load()
    }

    private fun load() {
        b.txtStatus.text = getString(R.string.admin_generalities_audit_loading)
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val snap = db.collection("content_admin")
                    .document("audit_root")
                    .collection("audit_logs")
                    .whereEqualTo("module", "generalities")
                    .whereEqualTo("action", "publish_stable")
                    .get()
                    .await()

                val items = snap.documents.mapNotNull { document ->
                    val version = document.getLong("version") ?: return@mapNotNull null
                    val stablePath = document.getString("stablePath").orEmpty()
                    val releasePath = document.getString("releasePath").orEmpty()
                    val sha256 = document.getString("sha256").orEmpty()
                    val bytes = document.getLong("bytes") ?: 0L
                    RollbackItem(version, stablePath, releasePath, sha256, bytes)
                }.sortedByDescending { it.version }

                val binding = _b ?: return@launch
                adapter.submit(items)
                binding.txtStatus.text = getString(R.string.admin_generalities_publication_count, items.size)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                AppLog.e(TAG, "No se pudieron cargar los audit logs de Generalidades", error)
                _b?.txtStatus?.text = getString(R.string.admin_generalities_publication_error)
                toast("No se pudieron cargar las publicaciones.")
            }
        }
    }

    private fun rollback(item: RollbackItem) {
        val uid = auth.currentUser?.uid ?: return toast("No autenticado.")

        viewLifecycleOwner.lifecycleScope.launch {
            try {
                _b?.txtStatus?.text = getString(R.string.admin_generalities_rollback_running, item.version)

                val channelsRef = db.collection("content_ota").document("channels")
                val audit = db.collection("content_admin").document("audit_root")
                    .collection("audit_logs").document()
                val published = restoreContentRelease(
                    channelsRef, "stable.generalities", ContentOtaPolicy.GENERALITIES_PREFIX,
                    ContentOtaPolicy.ArtifactMetadata(item.version, item.releasePath, item.bytes, item.sha256),
                    audit, mapOf(
                        "module" to "generalities", "action" to "rollback_stable", "byUid" to uid,
                        "createdAt" to System.currentTimeMillis(), "storagePath" to item.releasePath,
                        "sha256" to item.sha256, "bytes" to item.bytes
                    )
                )
                val message = "Contenido de v${item.version} publicado como v$published."
                _b?.txtStatus?.text = message
                toast(message)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                AppLog.e(TAG, "No se pudo aplicar rollback de Generalidades", error)
                _b?.txtStatus?.text = getString(R.string.admin_generalities_rollback_error)
                toast("No se pudo aplicar el rollback.")
            }
        }
    }

    private fun toast(message: String) {
        if (!isAdded || _b == null) return
        Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }

    data class RollbackItem(
        val version: Long,
        val stablePath: String,
        val releasePath: String,
        val sha256: String,
        val bytes: Long
    )

    companion object {
        private const val TAG = "AdminGenRollback"
    }
}
