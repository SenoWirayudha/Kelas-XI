package com.komputerkit.moview.ui.event

import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.komputerkit.moview.databinding.ItemEventHeaderBinding

/**
 * Single-item adapter that carries the festival header (banner, info, date tabs)
 * as the first row of the content list, so the page scrolls with ONE
 * RecyclerView instead of a RecyclerView nested inside a NestedScrollView.
 *
 * The binding is created and owned by the fragment, so the header views (and the
 * date tabs' LayoutManager) exist even while the list is hidden behind the
 * first-load skeleton — binding them lazily caused
 * "Cannot scroll to position a LayoutManager set".
 */
class EventHeaderAdapter(
    val binding: ItemEventHeaderBinding
) : RecyclerView.Adapter<EventHeaderAdapter.Holder>() {

    class Holder(val binding: ItemEventHeaderBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder = Holder(binding)

    override fun onBindViewHolder(holder: Holder, position: Int) = Unit

    override fun getItemCount(): Int = 1
}
