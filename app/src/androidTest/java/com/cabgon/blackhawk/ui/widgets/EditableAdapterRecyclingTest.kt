package com.cabgon.blackhawk.ui.widgets

import android.widget.EditText
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cabgon.blackhawk.R
import com.cabgon.blackhawk.admin.generalities.AdminGeneralitiesRowsAdapter
import com.cabgon.blackhawk.ui.enruta.EnRutaRecargaAdapter
import com.cabgon.blackhawk.ui.enruta.EnRutaViewModel.RecargaUi
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EditableAdapterRecyclingTest {
    @Test fun recargaRebindingDoesNotWritePreviousRowsAndAnEditUsesTheCurrentRow() {
        ActivityScenario.launch(RecyclerContentTestActivity::class.java).use { scenario ->
            val changes = mutableListOf<Pair<Int, String>>()
            lateinit var recycler: RecyclerView
            lateinit var adapter: EnRutaRecargaAdapter
            scenario.onActivity { activity ->
                adapter = EnRutaRecargaAdapter(
                    onFolioChange = { index, value -> changes += index to value },
                    onLitrosChange = { index, value -> changes += index to value },
                    onUbicacionChange = { index, value -> changes += index to value },
                    onEliminar = {}
                )
                adapter.submitList(listOf(RecargaUi(1, "100", "10", "A"), RecargaUi(2, "200", "20", "B")))
                recycler = RecyclerView(activity).apply {
                    layoutManager = LinearLayoutManager(activity)
                    this.adapter = adapter
                }
                // Reuse exactly the same real EditTexts for another row.
                val recycled = adapter.onCreateViewHolder(recycler, 0)
                adapter.onBindViewHolder(recycled, 0)
                adapter.onBindViewHolder(recycled, 1)
                assertTrue("Binding must not emit edits for either row", changes.isEmpty())
                activity.setContentView(recycler)
            }
            Thread.sleep(250)
            scenario.onActivity {
                val holder = recycler.findViewHolderForAdapterPosition(0)!!
                holder.itemView.findViewById<EditText>(R.id.edtFolioItem).setText("999")
                assertEquals(listOf(0 to "999"), changes)
                changes.clear()
                adapter.notifyDataSetChanged()
            }
            Thread.sleep(150)
            scenario.onActivity {
                assertTrue("A model refresh must not be sent back as user edits", changes.isEmpty())
            }
        }
    }

    @Test fun twoAndThreeColumnGeneralitiesKeepTheirValuesWhenAHolderIsReused() {
        ActivityScenario.launch(RecyclerContentTestActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                for (columns in listOf(2, 3)) {
                    val original = listOf("original-a", "original-b", "original-c").take(columns)
                    val next = listOf("next-a", "next-b", "next-c").take(columns)
                    val adapter = AdminGeneralitiesRowsAdapter(columns, canEdit = true, onDeleteRow = {})
                    adapter.setRows(listOf(original, next), columns)
                    val parent = RecyclerView(activity).apply { layoutManager = LinearLayoutManager(activity) }
                    val recycled = adapter.onCreateViewHolder(parent, columns)
                    adapter.onBindViewHolder(recycled, 0)
                    adapter.onBindViewHolder(recycled, 1)
                    assertEquals(listOf(original, next), adapter.getRowsNormalized(columns))
                    recycled.itemView.findViewById<EditText>(R.id.edt1).setText("edited-current-row")
                    assertEquals(original, adapter.getRowsNormalized(columns)[0])
                    assertEquals("edited-current-row", adapter.getRowsNormalized(columns)[1][0])
                }
            }
        }
    }
}
