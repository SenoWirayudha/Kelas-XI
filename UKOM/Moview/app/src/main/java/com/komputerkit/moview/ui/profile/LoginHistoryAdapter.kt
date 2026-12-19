package com.komputerkit.moview.ui.profile

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.komputerkit.moview.data.api.LoginHistoryDto
import com.komputerkit.moview.databinding.ItemLoginHistoryBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Rows of the "Riwayat Login" screen: device label, IP, relative time/date and
 * the "Perangkat ini" badge on the login of the device showing the screen.
 */
class LoginHistoryAdapter : ListAdapter<LoginHistoryDto, LoginHistoryAdapter.ViewHolder>(DiffCallback()) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemLoginHistoryBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    class ViewHolder(private val binding: ItemLoginHistoryBinding) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: LoginHistoryDto) {
            binding.tvDevice.text = item.device_label?.takeIf { it.isNotBlank() }
                ?: "Perangkat tidak dikenal"
            binding.tvIp.text = item.ip_address?.takeIf { it.isNotBlank() }
                ?: "IP tidak tersedia"
            binding.tvTime.text = formatTime(item)
            binding.tvCurrent.visibility = if (item.is_current) View.VISIBLE else View.GONE
        }

        /** "Baru saja" / "5 menit lalu" / "2 jam lalu" / "Kemarin, 14:20" / "11 Des 2026, 14:20". */
        private fun formatTime(item: LoginHistoryDto): String {
            val time = item.created_at_ts ?: parseIso(item.created_at) ?: return item.created_at.orEmpty()
            val diff = System.currentTimeMillis() - time
            val locale = Locale.forLanguageTag("id-ID")
            return when {
                diff in 0 until 60_000L -> "Baru saja"
                diff in 0 until 3_600_000L -> "${diff / 60_000L} menit lalu"
                diff in 0 until 86_400_000L -> "${diff / 3_600_000L} jam lalu"
                diff in 0 until 172_800_000L ->
                    "Kemarin, " + SimpleDateFormat("HH:mm", locale).format(Date(time))
                else -> SimpleDateFormat("d MMM yyyy, HH:mm", locale).format(Date(time))
            }
        }

        /** Fallback when the epoch field is missing: parse the ISO timestamp. */
        private fun parseIso(raw: String?): Long? {
            if (raw.isNullOrBlank()) return null
            val patterns = listOf(
                "yyyy-MM-dd'T'HH:mm:ssXXX",
                "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
                "yyyy-MM-dd HH:mm:ss"
            )
            for (pattern in patterns) {
                try {
                    val parser = SimpleDateFormat(pattern, Locale.US).apply { isLenient = false }
                    val date = parser.parse(raw)
                    if (date != null) return date.time
                } catch (_: Exception) {
                    // Try the next pattern.
                }
            }
            return null
        }
    }

    private class DiffCallback : DiffUtil.ItemCallback<LoginHistoryDto>() {
        override fun areItemsTheSame(oldItem: LoginHistoryDto, newItem: LoginHistoryDto) =
            oldItem.id == newItem.id

        override fun areContentsTheSame(oldItem: LoginHistoryDto, newItem: LoginHistoryDto) =
            oldItem == newItem
    }
}
