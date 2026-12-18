package com.komputerkit.moview.ui.cinema

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.komputerkit.moview.R
import com.komputerkit.moview.databinding.ActivitySeatSelectionBinding
import com.komputerkit.moview.ui.cinema.adapter.SeatAdapter
import com.komputerkit.moview.ui.cinema.model.BookingData
import com.komputerkit.moview.ui.cinema.model.Seat
import com.komputerkit.moview.ui.cinema.model.SeatStatus
import com.komputerkit.moview.ui.cinema.model.SeatType
import com.komputerkit.moview.util.WindowInsetsHelper
import java.text.NumberFormat
import java.util.Locale

class SeatSelectionActivity : AppCompatActivity() {

    private val logTag = "SeatSelectionActivity"

    private lateinit var binding: ActivitySeatSelectionBinding
    private lateinit var seatAdapter: SeatAdapter
    private lateinit var viewModel: SeatSelectionViewModel
    private lateinit var bookingData: BookingData
    private var gridLayoutManager: GridLayoutManager? = null
    private val sharedPool = RecyclerView.RecycledViewPool()
    private var currentColumns: Int = 1
    private var currentRows: Int = 1
    private var currentRowReverse: Boolean = false
    private val miniMapHandler = Handler(Looper.getMainLooper())
    private val miniMapHideRunnable = Runnable { fadeOutMiniMap() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySeatSelectionBinding.inflate(layoutInflater)
        setContentView(binding.root)
        WindowInsetsHelper.applyActivityInsets(this, binding.root)
        viewModel = ViewModelProvider(this)[SeatSelectionViewModel::class.java]

        bookingData = (intent.getSerializableExtra(EXTRA_BOOKING) as? BookingData)
            ?: BookingData(
                movieTitle = "HOPPERS", moviePosterUrl = "", movieRating = 9.6,
                movieAgeRating = "SU", cinemaName = "CIPLAZ SIDOARJO XXI",
                studioName = "STUDIO 4", studioType = "REGULAR 2D",
                showDate = "11 Mar", showTime = "13:15", ticketPrice = 35000
            )

        binding.tvCinemaName.text = bookingData.cinemaName
        binding.tvShowInfo.text = "${bookingData.showDate} | ${bookingData.showTime}"

        setupSeats()
        setupClickListeners()
        observeViewModel()

        if (bookingData.scheduleId > 0) {
            viewModel.loadSeatLayout(bookingData.scheduleId)
        } else {
            binding.tvSelectedSeats.text = "Schedule tidak valid"
            Log.e(logTag, "Missing scheduleId in booking payload")
        }
    }

    private fun setupSeats() {
        seatAdapter = SeatAdapter(mutableListOf()) { selected, total ->
            onSeatsChanged(selected, total)
        }

        gridLayoutManager = GridLayoutManager(this, 1)
        gridLayoutManager?.initialPrefetchItemCount = 20
        binding.rvSeats.layoutManager = gridLayoutManager
        binding.rvSeats.adapter = seatAdapter
        binding.rvSeats.setHasFixedSize(true)
        binding.rvSeats.setItemViewCacheSize(160)
        binding.rvSeats.setRecycledViewPool(sharedPool)
        sharedPool.setMaxRecycledViews(0, 500)
        binding.rvSeats.itemAnimator = null

        binding.rvSeats.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                super.onScrolled(recyclerView, dx, dy)
                updateMiniMapViewport()
                showMiniMap()
            }
        })

        binding.hsvSeats.viewTreeObserver.addOnScrollChangedListener {
            updateMiniMapViewport()
            showMiniMap()
        }

        binding.rvSeats.post {
            updateMiniMapViewport()
        }
    }

    private fun observeViewModel() {
        viewModel.uiState.observe(this) { state ->
            binding.btnOrderSummary.isEnabled = !state.isLoading && seatAdapter.getSelectedSeats().isNotEmpty()
            binding.btnOrderSummary.alpha = if (binding.btnOrderSummary.isEnabled) 1f else 0.5f
            binding.progressBar.visibility = if (state.isLoading) View.VISIBLE else View.GONE
            binding.tvEmpty.visibility =
                if (!state.isLoading && state.error == null && state.seats.isEmpty()) View.VISIBLE else View.GONE

            if (state.error != null) {
                binding.tvSelectedSeats.text = state.error
                binding.tvEmpty.text = state.error
                binding.tvEmpty.visibility = View.VISIBLE
                Log.e(logTag, "seatLayoutError=${state.error}")
                // Say it out loud: this screen is usually reached from a show that
                // just closed, and an empty grid alone reads like a bug.
                android.widget.Toast.makeText(this, state.error, android.widget.Toast.LENGTH_LONG).show()
                return@observe
            }

            if (state.seats.isNotEmpty()) {
                val spanCount = state.columns.coerceAtLeast(1)
                if (gridLayoutManager?.spanCount != spanCount) {
                    gridLayoutManager = GridLayoutManager(this, spanCount)
                    gridLayoutManager?.initialPrefetchItemCount = 20
                    binding.rvSeats.layoutManager = gridLayoutManager
                    binding.rvSeats.adapter = seatAdapter
                }
                currentColumns = spanCount
                currentRows = state.rows.coerceAtLeast(1)
                currentRowReverse = state.rowDirection == "front_to_back"
                seatAdapter.submitSeats(state.seats)
                buildLegend(state.seatTypes, state.seats)
                updateMiniMapSeats()
                binding.seatMiniMap.alpha = 1f
                binding.seatMiniMap.visibility = View.VISIBLE
                binding.rvSeats.post {
                    updateMiniMapViewport()
                    showMiniMap()
                }
            }
        }
    }

    private fun onSeatsChanged(selected: List<Seat>, total: Int) {
        val fmt = NumberFormat.getNumberInstance(Locale("id","ID"))
        if (selected.isEmpty()) {
            binding.tvTotalPrice.text = "Rp -"
            binding.tvSelectedSeats.text = "Kursi belum dipilih"
            binding.btnOrderSummary.isEnabled = false
            binding.btnOrderSummary.alpha = 0.5f
        } else {
            binding.tvTotalPrice.text = "Rp ${fmt.format(total)}"
            binding.tvSelectedSeats.text = selected.joinToString(", ") { it.id }
            binding.btnOrderSummary.isEnabled = true
            binding.btnOrderSummary.alpha = 1f
        }
        updateOrderButtonStyle(selected.isNotEmpty())
        updateMiniMapSeats()
        updateMiniMapViewport()
        showMiniMap()
    }

    /**
     * Builds the legend dynamically from the studio's seat type definitions:
     * one entry per sellable type actually present in the layout (e.g. Regular,
     * Magnify), with a swatch in the type's color. "Tidak Tersedia" and
     * "Pilihanmu" stay static in the XML.
     */
    private fun buildLegend(seatTypes: List<SeatType>, seats: List<Seat>) {
        val container = binding.legendTypes
        container.removeAllViews()

        // Types that are sellable AND actually appear as available seats in this layout.
        val presentKeys = seats
            .filter { it.type.isSellable && it.status != SeatStatus.UNAVAILABLE }
            .map { it.type.key.lowercase(Locale.ENGLISH) }
            .toSet()
        val typesToShow = seatTypes.filter { it.isSellable && it.key.lowercase(Locale.ENGLISH) in presentKeys }

        val density = resources.displayMetrics.density
        val swatchSize = (16 * density).toInt()
        val swatchMarginEnd = (4 * density).toInt()
        val labelMarginEnd = (12 * density).toInt()
        val textColor = ContextCompat.getColor(this, R.color.text_secondary)

        typesToShow.forEach { type ->
            val swatch = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 5 * density
                    val base = parseHexColor(type.color)
                    setColor(lighten(base, 0.78f))
                    setStroke((2 * density).toInt(), base)
                }
                layoutParams = LinearLayout.LayoutParams(swatchSize, swatchSize).apply {
                    marginEnd = swatchMarginEnd
                }
            }
            val label = TextView(this).apply {
                text = type.label
                textSize = 11f
                setTextColor(textColor)
                setPadding(0, 0, labelMarginEnd, 0)
            }
            container.addView(swatch)
            container.addView(label)
        }
    }

    private fun parseHexColor(hex: String): Int {
        val value = hex.removePrefix("#")
        return if (value.length == 6) {
            try {
                Color.parseColor("#$value")
            } catch (_: IllegalArgumentException) {
                ContextCompat.getColor(this, R.color.text_secondary)
            }
        } else {
            ContextCompat.getColor(this, R.color.text_secondary)
        }
    }

    private fun lighten(color: Int, amount: Float): Int {
        val r = Color.red(color) + ((255 - Color.red(color)) * amount).toInt()
        val g = Color.green(color) + ((255 - Color.green(color)) * amount).toInt()
        val b = Color.blue(color) + ((255 - Color.blue(color)) * amount).toInt()
        return Color.rgb(r.coerceIn(0, 255), g.coerceIn(0, 255), b.coerceIn(0, 255))
    }

    private fun updateMiniMapViewport() {
        val seatContent = binding.hsvSeats.getChildAt(0) ?: return
        val horizontalRange = seatContent.width.coerceAtLeast(binding.hsvSeats.width)
        val horizontalExtent = binding.hsvSeats.width
        val horizontalOffset = binding.hsvSeats.scrollX

        val verticalRange = binding.rvSeats.computeVerticalScrollRange().coerceAtLeast(binding.rvSeats.height)
        val verticalExtent = binding.rvSeats.computeVerticalScrollExtent().coerceAtLeast(1)
        val verticalOffset = binding.rvSeats.computeVerticalScrollOffset().coerceAtLeast(0)

        binding.seatMiniMap.updateViewport(
            horizontalOffsetPx = horizontalOffset,
            horizontalRangePx = horizontalRange,
            horizontalExtentPx = horizontalExtent,
            verticalOffsetPx = verticalOffset,
            verticalRangePx = verticalRange,
            verticalExtentPx = verticalExtent
        )
    }

    private fun updateMiniMapSeats() {
        val seatsSnapshot = seatAdapter.getRealSeatsSnapshot()
        if (seatsSnapshot.isEmpty()) {
            Log.d(logTag, "minimap: seat list is empty")
        }
        binding.seatMiniMap.updateSeats(
            rows = currentRows,
            columns = currentColumns,
            seats = seatsSnapshot,
            reverseRows = currentRowReverse
        )
    }

    private fun showMiniMap() {
        if (binding.seatMiniMap.visibility != View.VISIBLE) {
            binding.seatMiniMap.visibility = View.VISIBLE
        }
        if (binding.seatMiniMap.alpha != 1f) {
            binding.seatMiniMap.animate().cancel()
            binding.seatMiniMap.alpha = 1f
        }
        miniMapHandler.removeCallbacks(miniMapHideRunnable)
        miniMapHandler.postDelayed(miniMapHideRunnable, 2000L)
    }

    private fun fadeOutMiniMap() {
        if (binding.seatMiniMap.visibility != View.VISIBLE) return
        binding.seatMiniMap.animate()
            .alpha(0f)
            .setDuration(250L)
            .withEndAction {
                binding.seatMiniMap.visibility = View.GONE
            }
            .start()
    }

    override fun onDestroy() {
        super.onDestroy()
        miniMapHandler.removeCallbacks(miniMapHideRunnable)
    }

    private fun updateOrderButtonStyle(active: Boolean) {
        binding.btnOrderSummary.setTextColor(
            getColor(if (active) android.R.color.white else com.komputerkit.moview.R.color.text_secondary)
        )
        binding.btnOrderSummary.backgroundTintList =
            android.content.res.ColorStateList.valueOf(
                if (active) ContextCompat.getColor(this, R.color.accent_blue)
                else ContextCompat.getColor(this, R.color.dark_surface)
            )
    }

    private fun setupClickListeners() {
        binding.btnBack.setOnClickListener { finish() }

        binding.btnCloseBanner.setOnClickListener {
            binding.bannerInfo.visibility = View.GONE
        }

        binding.btnOrderSummary.setOnClickListener {
            navigateToOrderSummary()
        }
    }

    private fun navigateToOrderSummary() {
        val selected = seatAdapter.getSelectedSeats()
        val seatsLabel = selected.joinToString(", ") { it.id }
        val total = selected.sumOf { it.price }
        val selectedSeatIds = selected.mapNotNull { it.seatId }
        val bookingPayload = bookingData.copy(selectedSeatIds = selectedSeatIds)

        val intent = Intent(this, OrderSummaryActivity::class.java)
        intent.putExtra(OrderSummaryActivity.EXTRA_BOOKING, bookingPayload)
        intent.putExtra(OrderSummaryActivity.EXTRA_SEATS, seatsLabel)
        intent.putExtra(OrderSummaryActivity.EXTRA_TOTAL, total)
        startActivity(intent)
    }

    companion object {
        const val EXTRA_BOOKING = "extra_booking"
    }
}
