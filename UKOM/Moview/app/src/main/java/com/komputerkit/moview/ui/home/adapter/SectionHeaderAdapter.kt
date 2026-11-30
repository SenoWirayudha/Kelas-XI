package com.komputerkit.moview.ui.home.adapter

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.komputerkit.moview.databinding.ItemReviewSectionHeaderBinding

/**
 * One section title on the Home > Review tab ("Popular this week",
 * "New from friends"). Bold, left aligned, no action button.
 */
class SectionHeaderAdapter : ListAdapter<String, SectionHeaderAdapter.SectionHeaderViewHolder>(
    SectionHeaderDiffCallback()
) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SectionHeaderViewHolder {
        val binding = ItemReviewSectionHeaderBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return SectionHeaderViewHolder(binding)
    }

    override fun onBindViewHolder(holder: SectionHeaderViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    class SectionHeaderViewHolder(
        private val binding: ItemReviewSectionHeaderBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(title: String) {
            binding.tvSectionTitle.text = title
        }
    }

    private class SectionHeaderDiffCallback : DiffUtil.ItemCallback<String>() {
        override fun areItemsTheSame(oldItem: String, newItem: String): Boolean = oldItem == newItem
        override fun areContentsTheSame(oldItem: String, newItem: String): Boolean = oldItem == newItem
    }
}
