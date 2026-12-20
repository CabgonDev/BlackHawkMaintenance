package com.cabgon.blackhawk.ui.fragments

import com.cabgon.blackhawk.data.PackageManager.ManualMeta
import java.io.BufferedReader

/** The index supplies ordering and labels only. Only the active catalog can supply a PDF. */
internal class IadsManualTree private constructor(
    private val roots: List<Row>,
    private val documents: List<Document>
) {
    sealed interface Row {
        val depth: Int
    }

    class Folder(val id: Int, val name: String, override val depth: Int) : Row {
        val children = mutableListOf<Row>()
        var count = 0
    }

    class Document(
        val manual: ManualMeta,
        override val depth: Int = 0,
        val wp: String? = null,
        val title: String = manual.title
    ) : Row {
        // Build once on the catalog dispatcher instead of case-folding every title on each keystroke.
        val searchText = buildString {
            appendLine(title)
            if (manual.title != title) appendLine(manual.title)
            append(manual.remotePath)
        }.lowercase()
    }

    fun visible(expanded: Set<Int>): List<Row> = buildList {
        fun appendRows(rows: List<Row>) {
            for (row in rows) {
                if (row is Folder && row.count == 0) continue
                add(row)
                if (row is Folder && row.id in expanded) appendRows(row.children)
            }
        }
        appendRows(roots)
    }

    fun search(query: String): List<Document> {
        val term = query.trim().lowercase()
        val wp = term.takeIf { it.startsWith("wp") }?.drop(2)?.trim()
        return documents.filter { doc ->
            term in doc.searchText || (wp != null && doc.wp?.startsWith(wp) == true)
        }
    }

    companion object {
        const val ASSET = "iads/manuals_tree.tsv"
        const val ROOT = 0

        fun read(reader: BufferedReader, manuals: List<ManualMeta>, otherLabel: String): IadsManualTree {
            val available = manuals.associateBy { it.remotePath }
            val indexed = mutableMapOf<String, Document>()
            val stack = mutableListOf<Folder>()
            val roots = mutableListOf<Row>()
            reader.lineSequence().forEachIndexed { index, line ->
                val fields = line.split('\t')
                val depth = fields[0].toInt()
                require(depth in 0..stack.size && (depth == 0) == (index == ROOT))
                while (stack.size > depth) stack.removeAt(stack.lastIndex)
                val siblings = stack.lastOrNull()?.children ?: roots
                if (fields.size == 2) {
                    val folder = Folder(index, fields[1], depth)
                    siblings.add(folder)
                    stack.add(folder)
                } else {
                    require(depth > 0 && (fields.size == 3 || fields.size == 5))
                    val manual = available[fields[2]] ?: return@forEachIndexed
                    // Restore a title split on '/' during export, but respect later catalog edits.
                    val title = if (fields.getOrNull(3) == manual.title) fields[4] else manual.title
                    val doc = Document(manual, depth, fields[1], title)
                    require(indexed.put(manual.remotePath, doc) == null)
                    siblings.add(doc)
                    stack.forEach { it.count++ }
                }
            }
            // New release entries have no source branch yet. Keep them accessible even
            // when the installed catalog completely replaces the bundled one.
            val other = Folder(-1, otherLabel, 0)
            val documents = manuals.map { manual ->
                indexed[manual.remotePath] ?: Document(manual, if (indexed.isEmpty()) 0 else 1).also {
                    other.children.add(it)
                    other.count++
                }
            }
            if (indexed.isEmpty()) return IadsManualTree(documents, documents)
            if (other.count > 0) roots.add(other)
            return IadsManualTree(roots, documents)
        }
    }
}
