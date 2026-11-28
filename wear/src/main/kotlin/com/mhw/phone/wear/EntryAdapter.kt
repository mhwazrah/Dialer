package com.mhw.phone.wear

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.mhw.phone.wear.databinding.ItemEntryBinding

class EntryAdapter(private val onClick: (Entry) -> Unit) : RecyclerView.Adapter<EntryAdapter.Holder>() {
    var entries: List<Entry> = emptyList()
        set(value) {
            field = value
            @Suppress("NotifyDataSetChanged") // whole list replaced on every load
            notifyDataSetChanged()
        }

    class Holder(val binding: ItemEntryBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(ItemEntryBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun getItemCount() = entries.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val entry = entries[position]
        holder.binding.entryName.text = entry.name
        holder.binding.entryDetail.text = entry.detail
        holder.binding.root.setOnClickListener { onClick(entry) }
    }
}
