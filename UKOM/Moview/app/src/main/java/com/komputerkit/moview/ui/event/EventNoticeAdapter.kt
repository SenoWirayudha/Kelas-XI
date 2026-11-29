package com.komputerkit.moview.ui.event

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.komputerkit.moview.databinding.ItemEventNoticeBinding
import com.komputerkit.moview.util.SkeletonLoader

/**
 * The row between the header and the session cards.
 *
 * One item with two states, so switching a date never re-creates the list
 * adapter: SKELETON while that date is being fetched (shimmer cards, reusing
 * [SkeletonLoader]) and EMPTY when the date really has no session.
 */
class EventNoticeAdapter : RecyclerView.Adapter<EventNoticeAdapter.Holder>() {

    enum class Mode { NONE, SKELETON, EMPTY }

    private var mode = Mode.NONE

    class Holder(val binding: ItemEventNoticeBinding) : RecyclerView.ViewHolder(binding.root)

    val isEmptyMode: Boolean get() = mode == Mode.EMPTY

    fun setMode(newMode: Mode) {
        if (newMode == mode) return
        val hadItem = mode != Mode.NONE
        val hasItem = newMode != Mode.NONE
        mode = newMode
        when {
            !hadItem && hasItem -> notifyItemInserted(0)
            hadItem && !hasItem -> notifyItemRemoved(0)
            hadItem && hasItem -> notifyItemChanged(0)
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemEventNoticeBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val binding = holder.binding
        val skeleton = mode == Mode.SKELETON

        binding.layoutSkeletonCards.visibility = if (skeleton) View.VISIBLE else View.GONE
        binding.tvNotice.visibility = if (skeleton) View.GONE else View.VISIBLE

        if (skeleton) {
            // Same shimmer component as the full-page skeleton.
            SkeletonLoader.show(binding.layoutNotice)
        } else {
            SkeletonLoader.stop(binding.layoutNotice)
        }
    }

    override fun onViewRecycled(holder: Holder) {
        SkeletonLoader.stop(holder.binding.layoutNotice)
        super.onViewRecycled(holder)
    }

    override fun getItemCount(): Int = if (mode == Mode.NONE) 0 else 1
}
