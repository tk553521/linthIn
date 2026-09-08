package com.linthin.pinyinime.keyboard

import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.TextView
import android.graphics.Typeface
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.linthin.pinyinime.R
import com.linthin.pinyinime.engine.Candidate

class CandidateAdapter(
    private val grid: Boolean = false,
    private val onClick: (Candidate) -> Unit
) : ListAdapter<Candidate, CandidateAdapter.VH>(CandidateDiff) {

    fun submit(list: List<Candidate>, onCommitted: (() -> Unit)? = null) {
        submitList(list.toList()) { onCommitted?.invoke() }
    }

    // The first candidate has a different visual role. Keeping it as its own
    // view type also refreshes that role when a diff moves an existing word.
    override fun getItemViewType(position: Int): Int = if (position == 0) 1 else 0

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val layout = if (grid) R.layout.keyboard_candidate_grid else R.layout.keyboard_candidate
        val tv = LayoutInflater.from(parent.context).inflate(layout, parent, false) as TextView
        return VH(tv)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = getItem(position)
        val first = position == 0
        holder.tv.text = item.word
        holder.tv.isActivated = first
        holder.tv.typeface = Typeface.create(if (first) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
        holder.tv.setTextColor(holder.tv.context.getColor(if (first) R.color.primary else R.color.candidate_text))
        holder.tv.contentDescription = if (first) item.word + "，首选词" else item.word
        holder.tv.setOnClickListener {
            val currentPosition = holder.bindingAdapterPosition
            if (currentPosition != RecyclerView.NO_POSITION) onClick(getItem(currentPosition))
        }
    }

    class VH(val tv: TextView) : RecyclerView.ViewHolder(tv)

    private object CandidateDiff : DiffUtil.ItemCallback<Candidate>() {
        override fun areItemsTheSame(oldItem: Candidate, newItem: Candidate): Boolean =
            oldItem.word == newItem.word && oldItem.pinyin == newItem.pinyin

        override fun areContentsTheSame(oldItem: Candidate, newItem: Candidate): Boolean = oldItem == newItem
    }
}
