package com.browserpro.app

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class TabAdapter(
    private val tabs: List<BrowserTab>,
    private val onSelect: (Int) -> Unit,
    private val onClose: (Int) -> Unit
) : RecyclerView.Adapter<TabAdapter.VH>() {

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val title: TextView = view.findViewById(R.id.tvTabTitle)
        val url: TextView = view.findViewById(R.id.tvTabUrl)
        val close: TextView = view.findViewById(R.id.btnTabClose)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_tab, parent, false)
        return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val tab = tabs[position]
        holder.title.text = if (tab.isIncognito) "\uD83D\uDD76 ${tab.title}" else tab.title
        holder.url.text = tab.url
        holder.itemView.setOnClickListener { onSelect(position) }
        holder.close.setOnClickListener { onClose(position) }
    }

    override fun getItemCount(): Int = tabs.size
}
