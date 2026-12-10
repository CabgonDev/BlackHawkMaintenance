package com.cabgon.blackhawk.ui.widgets

import android.app.Activity
import android.os.Bundle
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.cabgon.blackhawk.R

class RecyclerContentTestActivity : Activity() {
    lateinit var content: RecyclerContentLayout
    lateinit var placeholder: RecyclerView
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        content = RecyclerContentLayout(this)
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        column.addView(TextView(this).apply { text = getString(R.string.qa_recycler_header); minimumHeight = 120 })
        placeholder = RecyclerView(this).apply {
            adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
                override fun getItemCount() = 800
                override fun onCreateViewHolder(parent: ViewGroup, type: Int): RecyclerView.ViewHolder =
                    object : RecyclerView.ViewHolder(TextView(parent.context).apply {
                        layoutParams = RecyclerView.LayoutParams(-1, 100)
                    }) {}
                override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                    (holder.itemView as TextView).text = getString(R.string.qa_recycler_item, position)
                }
            }
        }
        column.addView(placeholder)
        column.addView(TextView(this).apply { text = getString(R.string.qa_recycler_footer); minimumHeight = 120 })
        content.addView(column)
        setContentView(content)
    }
}
