package com.cabgon.blackhawk.ui.enruta

import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.EditText
import androidx.recyclerview.widget.RecyclerView
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.databinding.ItemEnRutaRecargaBinding
import com.cabgon.blackhawk.ui.enruta.EnRutaViewModel.RecargaUi
import com.cabgon.blackhawk.ui.util.dispatchListDiff

class EnRutaRecargaAdapter(
    private val onFolioChange: (index: Int, value: String) -> Unit,
    private val onLitrosChange: (index: Int, value: String) -> Unit,
    private val onUbicacionChange: (index: Int, value: String) -> Unit,
    private val onEliminar: (index: Int) -> Unit
) : RecyclerView.Adapter<EnRutaRecargaAdapter.RecargaViewHolder>() {

    private var items: List<RecargaUi> = emptyList()

    fun submitList(newItems: List<RecargaUi>) {
        val oldItems = items
        items = newItems.toList()
        dispatchListDiff(this, oldItems, items)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecargaViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        val binding = ItemEnRutaRecargaBinding.inflate(inflater, parent, false)
        return RecargaViewHolder(binding)
    }

    override fun onBindViewHolder(holder: RecargaViewHolder, position: Int) {
        holder.bind(items[position], position)
    }

    override fun getItemCount(): Int = items.size

    inner class RecargaViewHolder(
        binding: ItemEnRutaRecargaBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        private val b = binding

        private val watchers = mutableListOf<Pair<EditText, TextWatcher>>()

        private fun watch(edit: EditText, update: (Int, String) -> Unit) {
            val watcher = makeWatcher { value ->
                val position = bindingAdapterPosition
                if (position != RecyclerView.NO_POSITION && position in items.indices) update(position, value)
            }
            edit.addTextChangedListener(watcher)
            watchers += edit to watcher
        }

        private fun EditText.showValue(value: String) {
            if (text?.toString() != value) {
                setText(value)
                setSelection(text?.length ?: 0)
            }
        }

        private fun makeWatcher(onAfter: (String) -> Unit) = object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                onAfter(s?.toString() ?: "")
            }
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        }

        fun bind(item: RecargaUi, index: Int) {
            // A recycled holder must never send programmatic values to its previous row.
            watchers.forEach { (edit, watcher) -> edit.removeTextChangedListener(watcher) }
            watchers.clear()
            // Título "Recarga #n"
            b.txtTituloRecarga.text = b.root.context.getString(R.string.en_ruta_refill_title, index + 1)

            // FOLIO
            b.edtFolioItem.showValue(item.folio)
            watch(b.edtFolioItem, onFolioChange)

            // LITROS
            b.edtLitrosItem.showValue(item.litros)
            watch(b.edtLitrosItem, onLitrosChange)

            // UBICACIÓN
            b.edtUbicacionItem.showValue(item.ubicacion)
            watch(b.edtUbicacionItem, onUbicacionChange)

            // ELIMINAR
            b.btnEliminarRecarga.setOnClickListener {
                val position = bindingAdapterPosition
                if (position != RecyclerView.NO_POSITION && position in items.indices) onEliminar(position)
            }
        }
    }
}
