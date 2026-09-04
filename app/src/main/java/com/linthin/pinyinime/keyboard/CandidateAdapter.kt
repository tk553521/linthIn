package com.linthin.pinyinime.keyboard

import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.linthin.pinyinime.R
import com.linthin.pinyinime.engine.Candidate

class CandidateAdapter(
    private val grid: Boolean = false,
    private val onClick: (Candidate) -> Unit
) : RecyclerView.Adapter<CandidateAdapter.VH>() {

    private val items = mutableListOf<Candidate>()

    fun submit(list: List<Candidate>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val layout = if (grid) R.layout.item_candidate_grid else R.layout.item_candidate
        val tv = LayoutInflater.from(parent.context).inflate(layout, parent, false) as TextView
        return VH(tv)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        holder.tv.text = item.word
        holder.tv.setOnClickListener { onClick(item) }
    }

    override fun getItemCount(): Int = items.size

    class VH(val tv: TextView) : RecyclerView.ViewHolder(tv)
}
