package com.komputerkit.moview.ui.event

import android.os.Bundle
import android.text.TextUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.LinearLayoutManager
import com.bumptech.glide.Glide
import com.komputerkit.moview.data.model.EventDetail
import com.komputerkit.moview.data.model.EventSession
import com.komputerkit.moview.data.repository.MovieRepository
import com.komputerkit.moview.databinding.FragmentEventDetailBinding
import com.komputerkit.moview.databinding.ItemEventHeaderBinding
import com.komputerkit.moview.ui.cinema.adapter.DateTabAdapter
import com.komputerkit.moview.ui.cinema.model.ShowDate
import com.komputerkit.moview.ui.common.AppBottomSheet
import com.komputerkit.moview.util.SkeletonLoader
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Event detail: banner, info, date filter, sessions and the buy bar.
 *
 * The header is the first row of a single content RecyclerView (no nested
 * scrolling), sessions are fetched one date at a time and cached in memory, and
 * the neighbour date is prefetched so switching dates is instant.
 */
class EventDetailFragment : Fragment() {

    private var _binding: FragmentEventDetailBinding? = null
    private val binding get() = _binding!!

    private val args: EventDetailFragmentArgs by navArgs()
    private val repository = MovieRepository()

    private lateinit var headerAdapter: EventHeaderAdapter
    private lateinit var noticeAdapter: EventNoticeAdapter
    private lateinit var sessionAdapter: EventSessionAdapter

    /** Inflated up-front (not lazily by the adapter), so its views always exist. */
    private lateinit var headerBinding: ItemEventHeaderBinding

    private var detail: EventDetail? = null
    private var selectedDate: String? = null
    private var selectedSession: EventSession? = null
    private var dateAdapter: DateTabAdapter? = null
    private var dates: List<ShowDate> = emptyList()
    private var bottomBarShown = false

    /** Fetched sessions per date (ISO) — switching back to a date is instant. */
    private val sessionsByDate = mutableMapOf<String, List<EventSession>>()

    /** Date currently being fetched (used to ignore stale responses). */
    private var loadingDate: String? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentEventDetailBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.btnBack.setOnClickListener { findNavController().navigateUp() }
        binding.btnBuy.setOnClickListener { buyTicket() }
        binding.rvContent.clipToPadding = true
        binding.btnRetry.setOnClickListener { loadDetail() }

        sessionAdapter = EventSessionAdapter { session -> toggleSession(session) }
        noticeAdapter = EventNoticeAdapter()
        headerBinding = ItemEventHeaderBinding.inflate(layoutInflater)
        headerAdapter = EventHeaderAdapter(headerBinding)

        binding.rvContent.layoutManager = LinearLayoutManager(requireContext())
        // Header (1 item) + skeleton/empty notice + session rows.
        binding.rvContent.adapter = ConcatAdapter(headerAdapter, noticeAdapter, sessionAdapter)
        binding.rvContent.setHasFixedSize(false)

        loadDetail()
    }

    private fun loadDetail() {
        SkeletonLoader.show(binding.layoutSkeleton, binding.rvContent)
        binding.layoutError.visibility = View.GONE

        lifecycleScope.launch {
            val data = repository.getEventDetail(args.eventId)
            if (_binding == null) return@launch

            if (data == null) {
                SkeletonLoader.hide(binding.layoutSkeleton, binding.rvContent)
                binding.rvContent.visibility = View.GONE
                binding.layoutError.visibility = View.VISIBLE
                return@launch
            }

            detail = data
            bindHeader(data)
            buildDateTabs(data)

            // A finished festival never shows the buy bar.
            if (data.isFinished) {
                selectedSession = null
                sessionAdapter.setSelected(-1)
                hideBottomBar()
            }

            SkeletonLoader.hide(binding.layoutSkeleton, binding.rvContent)
            binding.rvContent.visibility = View.VISIBLE

            // Default date: today when the festival runs today, otherwise the next
            // date that has a session, or the last session date of a past festival.
            val defaultIso = defaultDateFor(data)
            val index = dates.indexOfFirst { it.isoDate == defaultIso }.coerceAtLeast(0)
            dateAdapter?.select(index)
            selectedDate = dates.getOrNull(index)?.isoDate
            binding.rvContent.post { scrollDateTabsTo(index) }
            selectedDate?.let { loadDate(it) }
        }
    }

    private fun bindHeader(data: EventDetail) {
        val header = headerBinding
        header.tvTitle.text = data.title

        // Finished festival: badge in the header + dimmed date box.
        header.tvStatus.visibility =
            if (data.isFinished) android.view.View.VISIBLE else android.view.View.GONE
        header.layoutDateBox.alpha = if (data.isFinished) 0.6f else 1f

        // No description: hide the view outright (GONE removes its margin too,
        // so no empty gap is left under the title).
        val description = data.description.orEmpty().trim()
        header.tvDescription.text = description
        header.tvDescription.visibility = if (description.isEmpty()) View.GONE else View.VISIBLE
        setupDescriptionToggle(description)

        header.tvDateRange.text = "${formatLong(data.startDate)} - ${formatLong(data.endDate)}"
        // Venue name is the main line, its street address sits underneath.
        header.tvCinema.text = data.cinemaName.orEmpty()
        header.tvCinema.visibility = if (data.cinemaName.isNullOrBlank()) View.GONE else View.VISIBLE
        val address = data.cinemaAddress.orEmpty().trim()
        header.tvAddress.text = address
        header.tvAddress.visibility = if (address.isEmpty()) View.GONE else View.VISIBLE

        // Same wording as the event card; hidden once sales are open.
        val saleNotice = if (data.salesOpen) null else EventCardAdapter.formatSaleStart(data.saleStartsAt)
        header.tvSaleBanner.text = saleNotice.orEmpty()
        header.tvSaleBanner.visibility = if (saleNotice == null) View.GONE else View.VISIBLE

        Glide.with(requireContext()).load(data.bannerUrl).centerCrop().into(header.ivBanner)
    }

    /** Shows "Show"/"Hide" only when the description really overflows 3 lines. */
    private fun setupDescriptionToggle(text: String) {
        val header = headerBinding
        var expanded = false
        header.tvDescription.maxLines = 3
        header.tvDescription.ellipsize = TextUtils.TruncateAt.END
        header.tvDescToggle.text = "Show"
        header.tvDescToggle.visibility = View.GONE

        // Nothing to expand when the festival has no description.
        if (text.isBlank()) return

        header.tvDescription.post {
            if (_binding == null) return@post
            val current = headerBinding
            val layout = current.tvDescription.layout ?: return@post
            val overflows = layout.lineCount > 3 ||
                (layout.lineCount == 3 && layout.getEllipsisCount(2) > 0)
            current.tvDescToggle.visibility = if (overflows) View.VISIBLE else View.GONE
        }

        header.tvDescToggle.setOnClickListener {
            val current = headerBinding
            expanded = !expanded
            current.tvDescription.maxLines = if (expanded) Int.MAX_VALUE else 3
            current.tvDescription.ellipsize = if (expanded) null else TextUtils.TruncateAt.END
            current.tvDescToggle.text = if (expanded) "Hide" else "Show"
        }
    }

    /** Date tabs come from the festival range; only dates with sessions are enabled. */
    private fun buildDateTabs(event: EventDetail) {
        val header = headerBinding
        val start = parseDate(event.startDate) ?: return
        val end = parseDate(event.endDate) ?: return

        val cursor = start.clone() as Calendar
        val list = mutableListOf<ShowDate>()
        while (!cursor.after(end) && list.size < 60) {
            val iso = formatIso(cursor)
            list.add(
                ShowDate(
                    day = cursor.get(Calendar.DAY_OF_MONTH),
                    month = SimpleDateFormat("MMM", Locale("id", "ID")).format(cursor.time),
                    label = SimpleDateFormat("EEE", Locale("id", "ID"))
                        .format(cursor.time).uppercase(Locale("id", "ID")),
                    isoDate = iso
                )
            )
            cursor.add(Calendar.DAY_OF_MONTH, 1)
        }

        if (list.isEmpty()) return
        dates = list

        val initialIndex = list.indexOfFirst { it.isoDate == defaultDateFor(event) }.coerceAtLeast(0)
        val adapter = DateTabAdapter(list, initialIndex) { position -> onDateSelected(position) }
        dateAdapter = adapter
        header.rvDates.layoutManager = LinearLayoutManager(
            requireContext(), LinearLayoutManager.HORIZONTAL, false
        )
        header.rvDates.adapter = adapter
        scrollDateTabsTo(initialIndex)
    }

    /**
     * Scrolls the date tabs to [index]. Guarded: LayoutManager can still be null
     * when the tabs are not attached yet (list hidden behind the skeleton).
     */
    private fun scrollDateTabsTo(index: Int) {
        val tabs = headerBinding.rvDates
        val manager = tabs.layoutManager as? LinearLayoutManager ?: return
        manager.scrollToPositionWithOffset(index.coerceAtLeast(0), 0)
    }

    /** Today when it has a session, else the next date with one, else the last. */
    private fun defaultDateFor(event: EventDetail): String? {
        val withSessions = event.availableDates.sorted()
        val today = formatIso(Calendar.getInstance())

        if (withSessions.isEmpty()) {
            return event.startDate.take(10)
        }
        return when {
            withSessions.contains(today) -> today
            withSessions.any { it > today } -> withSessions.first { it > today }
            else -> withSessions.last()
        }
    }

    private fun onDateSelected(position: Int) {
        val iso = dates.getOrNull(position)?.isoDate ?: return
        if (iso == selectedDate && !sessionsByDate.containsKey(iso)) return

        selectedDate = iso
        clearSelection()

        val cached = sessionsByDate[iso]
        if (cached != null) {
            showSessions(cached)
            prefetchNeighbour(iso)
        } else {
            loadDate(iso)
        }
    }

    /** One date at a time: skeleton in the list while it is being fetched. */
    private fun loadDate(iso: String) {
        loadingDate = iso
        noticeAdapter.setMode(EventNoticeAdapter.Mode.SKELETON)
        sessionAdapter.submitList(emptyList())

        lifecycleScope.launch {
            val sessions = repository.getEventSessions(args.eventId, iso)
            if (_binding == null) return@launch

            val list = sessions ?: emptyList()
            sessionsByDate[iso] = list
            if (loadingDate == iso) loadingDate = null

            // Only paint when this response still belongs to the selected date.
            if (selectedDate == iso) {
                showSessions(list)
                prefetchNeighbour(iso)
            }
        }
    }

    /** Silently warms the closest other date that has sessions. */
    private fun prefetchNeighbour(iso: String) {
        val available = detail?.availableDates?.sorted().orEmpty()
        val next = available.firstOrNull { it > iso && !sessionsByDate.containsKey(it) } ?: return

        lifecycleScope.launch {
            val sessions = repository.getEventSessions(args.eventId, next) ?: return@launch
            sessionsByDate[next] = sessions
        }
    }

    private fun showSessions(sessions: List<EventSession>) {
        noticeAdapter.setMode(
            if (sessions.isEmpty()) EventNoticeAdapter.Mode.EMPTY else EventNoticeAdapter.Mode.NONE
        )
        sessionAdapter.submitList(sessions)
    }

    private fun clearSelection() {
        selectedSession = null
        hideBottomBar()
        sessionAdapter.setSelected(-1)
    }

    /**
     * Re-checks the session on the server (WIB clock) before opening the existing seat flow.
     * The seat picker works off a schedule id, which festival sessions already are.
     */
    private fun buyTicket() {
        val session = selectedSession ?: return
        val event = detail ?: return

        if (event.isFinished) return

        binding.btnBuy.isEnabled = false
        lifecycleScope.launch {
            val check = repository.getEventSessionStatus(session.id)
            if (_binding == null) return@launch
            binding.btnBuy.isEnabled = true

            if (check == null) {
                android.widget.Toast.makeText(
                    requireContext(), "Gagal memeriksa status sesi.", android.widget.Toast.LENGTH_SHORT
                ).show()
                loadDetail()
                return@launch
            }

            if (!check.tersedia) {
                val label = when (check.status) {
                    EventSessionAdapter.STATUS_SOLD_OUT -> "Sold out"
                    EventSessionAdapter.STATUS_NOT_OPEN -> "Belum Dibuka"
                    EventSessionAdapter.STATUS_CLOSED -> "Penjualan Ditutup"
                    else -> "Selesai"
                }
                android.widget.Toast.makeText(
                    requireContext(), "Sesi tidak tersedia: $label", android.widget.Toast.LENGTH_SHORT
                ).show()
                loadDetail()
                return@launch
            }

            if (session.ageRating?.trim() == "21+") {
                showAgeWarning { openSeatPicker(session, event) }
            } else {
                openSeatPicker(session, event)
            }
        }
    }

    /**
     * 21+ sessions need an ID check at the door. Shown every time the buyer proceeds;
     * cancelling keeps the session selected.
     */
    private fun showAgeWarning(onConfirm: () -> Unit) {
        AppBottomSheet.confirm(
            context = requireContext(),
            title = "Film 21+",
            message = "Akan ada pengecekan KTP sebelum masuk teater. Pastikan kamu berusia " +
                "minimal 21 tahun dan membawa KTP/identitas asli.",
            confirmText = "Saya Mengerti",
            cancelText = "Batal"
        ) { onConfirm() }
    }

    /** Reuses the existing seat-selection flow with this session's schedule id. */
    private fun openSeatPicker(session: EventSession, event: EventDetail) {
        val firstFilm = session.films.firstOrNull()
        val booking = com.komputerkit.moview.ui.cinema.model.BookingData(
            scheduleId = session.id,
            movieTitle = session.sessionTitle ?: firstFilm?.title ?: event.title,
            moviePosterUrl = session.posterUrl ?: firstFilm?.posterUrl.orEmpty(),
            movieRating = 0.0,
            movieAgeRating = session.ageRating ?: "SU",
            cinemaName = event.cinemaName.orEmpty(),
            // Festival sessions do know their studio; the order summary shows it.
            studioName = session.studioName.orEmpty(),
            studioType = session.studioType.orEmpty(),
            showDate = formatShort(session.startsAt),
            showTime = formatTime(session.startsAt),
            ticketPrice = (session.minPrice ?: 0.0).toInt()
        )

        val intent = android.content.Intent(
            requireContext(), com.komputerkit.moview.ui.cinema.SeatSelectionActivity::class.java
        ).apply {
            putExtra(com.komputerkit.moview.ui.cinema.SeatSelectionActivity.EXTRA_BOOKING, booking)
        }
        startActivity(intent)
    }

    /** "HH:mm" from the session timestamp (the seat/order screens show this verbatim). */
    private fun formatTime(dateTime: String): String = try {
        val date = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).parse(dateTime)
        SimpleDateFormat("HH:mm", Locale.US).format(date!!)
    } catch (_: Exception) {
        if (dateTime.length >= 16) dateTime.substring(11, 16) else dateTime
    }

    private fun formatShort(dateTime: String): String = try {
        val date = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).parse(dateTime)
        SimpleDateFormat("d MMM", Locale("id", "ID")).format(date!!)
    } catch (_: Exception) {
        dateTime.take(10)
    }

    /** Only one session at a time; tapping the same one clears it. */
    private fun toggleSession(session: EventSession) {
        val wasShown = bottomBarShown
        selectedSession = if (selectedSession?.id == session.id) null else session
        val current = selectedSession
        sessionAdapter.setSelected(current?.id ?: -1)

        if (current == null) {
            hideBottomBar()
            return
        }

        val title = "1 Ticket Selected"
        val price = EventSessionAdapter.formatRange(current.minPrice, current.minPrice)

        if (wasShown) {
            // Bar is already on screen: only the texts swap, with a crossfade.
            crossfadeBottomBar(title, price)
        } else {
            binding.tvTicketSelected.text = title
            binding.tvBottomPrice.text = price
            binding.tvTicketSelected.alpha = 1f
            binding.tvBottomPrice.alpha = 1f
            showBottomBar()
        }
    }

    // --- Buy bar animation (same 300ms decelerate spec used across the app) ---

    private fun showBottomBar() {
        val bar = binding.layoutBottomBar
        bar.animate().cancel()
        bar.visibility = View.VISIBLE
        // Invisible until the post-layout pass positions it below the screen.
        bar.alpha = 0f

        bar.post {
            if (_binding == null) return@post
            // Deselected before the first layout pass: undo the temporary visibility.
            if (!bottomBarShown) {
                bar.visibility = View.GONE
                return@post
            }
            val height = bar.height
            if (height <= 0) {
                bar.alpha = 1f
                return@post
            }

            bar.translationY = height.toFloat()
            bar.alpha = 0f
            bar.animate()
                .translationY(0f)
                .alpha(1f)
                .setDuration(BAR_DURATION)
                .setInterpolator(DecelerateInterpolator())
                .start()

            // Padding is applied once (not per frame): animating RecyclerView
            // padding re-lays-out every card on each frame and made taps heavy.
            setBottomSpacer(height)
        }

        bottomBarShown = true
    }

    private fun hideBottomBar() {
        val bar = binding.layoutBottomBar
        bar.animate().cancel()
        bottomBarShown = false

        if (bar.visibility != View.VISIBLE) {
            setBottomSpacer(0)
            return
        }

        bar.animate()
            .translationY(bar.height.toFloat())
            .alpha(0f)
            .setDuration(BAR_DURATION)
            .setInterpolator(AccelerateInterpolator())
            .withEndAction {
                if (_binding == null || bottomBarShown) return@withEndAction
                bar.visibility = View.GONE
                bar.translationY = 0f
                bar.alpha = 1f
            }
            .start()

        setBottomSpacer(0)
    }

    /** Default list padding (12dp from the layout), restored when the bar hides. */
    private var baseBottomPadding = -1

    /** Extra space so the last card is not hidden behind the buy bar. */
    private fun setBottomSpacer(extra: Int) {
        val list = binding.rvContent
        if (baseBottomPadding < 0) baseBottomPadding = list.paddingBottom
        list.clipToPadding = extra == 0
        list.setPadding(
            list.paddingLeft,
            list.paddingTop,
            list.paddingRight,
            baseBottomPadding + extra
        )
    }

    private fun crossfadeBottomBar(title: String, price: String) {
        val half = CROSSFADE_DURATION / 2
        binding.tvTicketSelected.animate().cancel()
        binding.tvBottomPrice.animate().cancel()

        binding.tvTicketSelected.animate()
            .alpha(0f)
            .setDuration(half)
            .start()

        binding.tvBottomPrice.animate()
            .alpha(0f)
            .setDuration(half)
            .withEndAction {
                if (_binding == null) return@withEndAction
                binding.tvTicketSelected.text = title
                binding.tvBottomPrice.text = price
                binding.tvTicketSelected.animate().alpha(1f).setDuration(half).start()
                binding.tvBottomPrice.animate().alpha(1f).setDuration(half).start()
            }
            .start()
    }

    private fun parseDate(iso: String): Calendar? = try {
        val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(iso)
        Calendar.getInstance().apply { time = date }
    } catch (_: Exception) {
        null
    }

    private fun formatIso(calendar: Calendar): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(calendar.time)

    private fun formatLong(iso: String): String = try {
        val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(iso)
        SimpleDateFormat("d MMMM yyyy", Locale("id", "ID")).format(date!!)
    } catch (_: Exception) {
        iso
    }

    override fun onDestroyView() {
        binding.layoutBottomBar.animate().cancel()
        binding.tvTicketSelected.animate().cancel()
        binding.tvBottomPrice.animate().cancel()
        SkeletonLoader.stop(binding.layoutSkeleton)
        super.onDestroyView()
        _binding = null
    }

    private companion object {
        /** Same motion spec as the rest of the app: short, decelerating. */
        const val BAR_DURATION = 300L
        const val CROSSFADE_DURATION = 180L
    }
}
