package com.komputerkit.moview.ui.cinema

import android.os.Bundle
import android.os.CountDownTimer
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import android.view.View
import android.content.Intent
import com.bumptech.glide.Glide
import com.komputerkit.moview.BuildConfig
import com.komputerkit.moview.R
import com.komputerkit.moview.databinding.ActivityOrderSummaryBinding
import com.komputerkit.moview.ui.cinema.model.BookingData
import com.komputerkit.moview.ui.ticket.TicketHistoryActivity
import com.komputerkit.moview.util.ServerConfig
import com.komputerkit.moview.util.SnackbarType
import com.komputerkit.moview.util.WindowInsetsHelper
import com.komputerkit.moview.util.showSnackbar
import com.midtrans.sdk.corekit.callback.TransactionFinishedCallback
import com.midtrans.sdk.corekit.core.MidtransSDK
import com.midtrans.sdk.corekit.core.themes.CustomColorTheme
import com.midtrans.sdk.corekit.models.snap.TransactionResult
import com.midtrans.sdk.uikit.SdkUIFlowBuilder
import java.text.NumberFormat
import java.util.Locale

class OrderSummaryActivity : AppCompatActivity() {

    private lateinit var binding: ActivityOrderSummaryBinding
    private val viewModel: OrderSummaryViewModel by viewModels()
    private var countDownTimer: CountDownTimer? = null
    private lateinit var bookingData: BookingData
    private var selectedSeatLabel: String = ""
    private var latestOrderCode: String? = null
    private var shouldSyncOnResume: Boolean = false
    private var baseTotal: Int = 0

    private val appPrefs by lazy {
        getSharedPreferences("MoviewPrefs", MODE_PRIVATE)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityOrderSummaryBinding.inflate(layoutInflater)
        setContentView(binding.root)
        WindowInsetsHelper.applyActivityInsets(this, binding.root)

        bookingData = (intent.getSerializableExtra(EXTRA_BOOKING) as? BookingData)
            ?: BookingData(
                movieTitle = "HOPPERS", moviePosterUrl = "", movieRating = 9.6,
                movieAgeRating = "SU", cinemaName = "CIPLAZ SIDOARJO XXI",
                studioName = "STUDIO 4", studioType = "REGULAR 2D",
                showDate = "11 Mar", showTime = "13:15", ticketPrice = 35000
            )
        selectedSeatLabel = intent.getStringExtra(EXTRA_SEATS)
            ?: bookingData.selectedSeatIds.joinToString(",")
        val extraTotal = intent.getIntExtra(EXTRA_TOTAL, 0)
        latestOrderCode = null
        shouldSyncOnResume = false

        val seatCount = calculateSeatCount(selectedSeatLabel, bookingData.selectedSeatIds)
        populateMovieInfo(bookingData, selectedSeatLabel, seatCount, extraTotal)
        initializeMidtransSdk()
        observeViewModel()
        startCountdown(7 * 60 * 1000L)

        binding.btnBack.setOnClickListener { finish() }
        binding.btnApplyPromo.setOnClickListener {
            val currentUserId = appPrefs.getInt("userId", 0)
            viewModel.applyPromo(
                userId = currentUserId,
                scheduleId = bookingData.scheduleId,
                selectedSeats = bookingData.selectedSeatIds,
                code = binding.etPromoCode.text.toString()
            )
        }
        binding.btnClearPromo.setOnClickListener {
            viewModel.clearPromo()
            binding.etPromoCode.setText("")
        }
        binding.btnPay.setOnClickListener {
            val userId = appPrefs.getInt("userId", 0)
            val selectedSeats = bookingData.selectedSeatIds
            shouldSyncOnResume = false
            viewModel.createPayment(
                userId = userId,
                scheduleId = bookingData.scheduleId,
                selectedSeats = selectedSeats,
                promoCode = viewModel.uiState.value?.promoCode
            )
        }
    }

    private fun populateMovieInfo(
        booking: BookingData,
        seatsLabel: String,
        seatCount: Int,
        extraTotal: Int
    ) {
        val fmt = NumberFormat.getNumberInstance(Locale("id", "ID"))

        binding.tvMovieTitle.text = booking.movieTitle
        val ageRating = booking.movieAgeRating?.trim().orEmpty()
        binding.cardAgeRating.visibility = if (ageRating.isEmpty()) View.GONE else View.VISIBLE
        binding.tvAgeRating.text = ageRating
        // Venue, then studio when the session knows it (festival sessions used to
        // arrive without one, which left a dangling comma).
        val venueParts = listOf(booking.cinemaName, booking.studioName)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        binding.tvCinemaStudio.text = venueParts.joinToString(", ")
        binding.tvShowDatetime.text = "${booking.showDate}, ${booking.showTime}"
        applyBrandBadge(booking.serviceName.ifBlank { booking.cinemaName })

        val seatLabel = if (seatCount > 1) "$seatCount TIKET" else "1 TIKET"
        binding.tvTicketCount.text = seatLabel
        // "KURSI A6" — the type suffix only when it is known (no empty "( )").
        val studioType = booking.studioType.trim()
        binding.tvSeatLabel.text =
            if (studioType.isEmpty()) "KURSI $seatsLabel" else "KURSI $seatsLabel ($studioType)"
        binding.tvTicketPrice.text = "Rp${fmt.format(extraTotal)}"
        binding.tvServiceCharge.text = "Rp${fmt.format(booking.serviceCharge)} x $seatCount"

        val total = extraTotal + (booking.serviceCharge * seatCount)
        baseTotal = total
        binding.tvTotalPrice.text = "Rp${fmt.format(total)}"

        if (booking.moviePosterUrl.isNotBlank()) {
            Glide.with(this).load(ServerConfig.fixUrl(booking.moviePosterUrl))
                .placeholder(com.komputerkit.moview.util.PosterFallbackDrawable(this, booking.movieTitle))
                .error(com.komputerkit.moview.util.PosterFallbackDrawable(this, booking.movieTitle))
                .into(binding.ivPoster)
        } else {
            binding.ivPoster.setImageDrawable(com.komputerkit.moview.util.PosterFallbackDrawable(this, booking.movieTitle))
        }
    }

    private fun observeViewModel() {
        viewModel.uiState.observe(this) { state ->
            binding.btnPay.isEnabled = !state.isCreatingPayment
            binding.btnPay.text = if (state.isCreatingPayment) "MEMPROSES..." else "SELESAIKAN PEMBAYARAN"
            binding.layoutSyncStatus.visibility = if (state.isSyncingPayment && shouldSyncOnResume) View.VISIBLE else View.GONE

            binding.btnApplyPromo.isEnabled = !state.isApplyingPromo && !state.isCreatingPayment
            binding.btnApplyPromo.text = "PAKAI"
            binding.btnApplyPromo.alpha = if (state.isApplyingPromo) 0f else 1f
            binding.pbApplyPromo.visibility = if (state.isApplyingPromo) View.VISIBLE else View.GONE
            binding.btnClearPromo.visibility =
                if (!state.promoCode.isNullOrBlank()) View.VISIBLE else View.GONE
            binding.etPromoCode.isEnabled = !state.isApplyingPromo

            val promoMessage = state.promoMessage
            binding.tvPromoMessage.visibility =
                if (promoMessage.isNullOrBlank()) View.GONE else View.VISIBLE
            binding.tvPromoMessage.text = promoMessage

            renderDiscount(state.promoCode, state.promoDiscount)

            if (state.promoCode != null && binding.etPromoCode.text.toString() != state.promoCode) {
                binding.etPromoCode.setText(state.promoCode)
            }

            state.error?.let {
                showSnackbar(it, SnackbarType.ERROR)
                viewModel.clearError()
            }

            state.paymentResult?.let { result ->
                latestOrderCode = result.order_code
                appPrefs.edit().putString(KEY_PENDING_ORDER_CODE, result.order_code).apply()
                shouldSyncOnResume = true
                launchSnapPayment(result.snap_token)
                viewModel.clearPaymentResult()
            }

            state.syncMessage?.let {
                showSnackbar(it, SnackbarType.INFO)
                viewModel.clearSyncMessage()
            }

            if (state.paymentCompleted) {
                clearPendingOrderCode()
                viewModel.clearPaymentCompleted()
                navigateToActiveTickets()
                return@observe
            }

            val syncedOrderStatus = state.syncedOrderStatus
            if (!syncedOrderStatus.isNullOrBlank()) {
                if (syncedOrderStatus == "paid" || syncedOrderStatus == "cancelled") {
                    clearPendingOrderCode()
                }
                viewModel.clearSyncedOrderStatus()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (!shouldSyncOnResume) {
            return
        }

        val pendingOrderCode = latestOrderCode
        if (!pendingOrderCode.isNullOrBlank()) {
            binding.tvSyncStatus.text = "Menunggu pembayaran selesai..."
            viewModel.syncPaymentStatus(pendingOrderCode)
        }
    }

    private fun renderDiscount(code: String?, discount: Int) {
        val fmt = NumberFormat.getNumberInstance(Locale("id", "ID"))
        val applied = discount.coerceAtLeast(0).coerceAtMost(baseTotal)
        val hasPromo = !code.isNullOrBlank() && applied > 0

        binding.layoutSubtotal.visibility = if (hasPromo) View.VISIBLE else View.GONE
        binding.tvSubtotalAmount.text = "Rp${fmt.format(baseTotal)}"

        binding.layoutDiscount.visibility = if (hasPromo) View.VISIBLE else View.GONE
        binding.tvDiscountLabel.text = if (code.isNullOrBlank()) "DISKON PROMO" else "DISKON $code"
        binding.tvDiscountAmount.text = "-Rp${fmt.format(applied)}"
        binding.tvTotalPrice.text = "Rp${fmt.format((baseTotal - applied).coerceAtLeast(0))}"
    }

    private fun clearPendingOrderCode() {
        latestOrderCode = null
        appPrefs.edit().remove(KEY_PENDING_ORDER_CODE).apply()
    }

    private fun initializeMidtransSdk() {
        val clientKey = BuildConfig.MIDTRANS_CLIENT_KEY
        if (clientKey.isBlank()) return

        val merchantBaseUrl = if (BuildConfig.MIDTRANS_MERCHANT_BASE_URL.isNotBlank()) {
            BuildConfig.MIDTRANS_MERCHANT_BASE_URL
        } else {
            "http://${ServerConfig.HOST}:8000/api/"
        }

        val accentHex = String.format(
            "#%06X",
            0xFFFFFF and ContextCompat.getColor(this, R.color.accent_blue)
        )
        SdkUIFlowBuilder.init()
            .setClientKey(clientKey)
            .setContext(applicationContext)
            .setMerchantBaseUrl(merchantBaseUrl)
            .setTransactionFinishedCallback(TransactionFinishedCallback { result: TransactionResult? ->
                runOnUiThread {
                    handleTransactionResult(result)
                }
            })
            .setColorTheme(
                CustomColorTheme(
                    accentHex,
                    accentHex,
                    accentHex
                )
            )
            .enableLog(true)
            .buildSDK()
    }

    private fun launchSnapPayment(snapToken: String) {
        val clientKey = BuildConfig.MIDTRANS_CLIENT_KEY
        if (clientKey.isBlank()) {
            showSnackbar("MIDTRANS_CLIENT_KEY belum diisi", SnackbarType.ERROR)
            return
        }

        runCatching {
            MidtransSDK.getInstance().startPaymentUiFlow(this, snapToken)
        }.onFailure {
            showSnackbar("Gagal membuka Snap UI", SnackbarType.ERROR)
        }
    }

    private fun handleTransactionResult(result: TransactionResult?) {
        if (result == null) {
            showSnackbar("Pembayaran dibatalkan", SnackbarType.ERROR)
            return
        }

        val status = result.status ?: ""
        val orderCode = latestOrderCode

        if (!orderCode.isNullOrBlank()) {
            when (status) {
                TransactionResult.STATUS_SUCCESS,
                TransactionResult.STATUS_PENDING,
                TransactionResult.STATUS_FAILED,
                TransactionResult.STATUS_INVALID -> {
                    shouldSyncOnResume = true
                    viewModel.syncPaymentStatus(orderCode)
                    return
                }
            }
        }

        when (status) {
            TransactionResult.STATUS_SUCCESS -> {
                showSnackbar("Pembayaran berhasil", SnackbarType.SUCCESS)
            }
            TransactionResult.STATUS_PENDING -> {
                showSnackbar("Pembayaran pending", SnackbarType.INFO)
            }
            TransactionResult.STATUS_FAILED -> {
                showSnackbar("Pembayaran gagal", SnackbarType.ERROR)
            }
            TransactionResult.STATUS_INVALID -> {
                showSnackbar("Transaksi tidak valid", SnackbarType.ERROR)
            }
            else -> {
                showSnackbar("Status transaksi: $status", SnackbarType.INFO)
            }
        }
    }

    private fun navigateToActiveTickets() {
        // Payment succeeded: collapse the whole checkout flow (schedule → seats →
        // summary) by bringing the main screen back to the front, then open the
        // ticket screen on top. Back from there returns to the screen the user
        // was on before checkout instead of re-entering the payment summary.
        startActivity(Intent(this, com.komputerkit.moview.MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        })
        startActivity(Intent(this, TicketHistoryActivity::class.java).apply {
            putExtra(TicketHistoryActivity.EXTRA_INITIAL_TAB, TicketHistoryActivity.TAB_ACTIVE)
        })
        finish()
    }

    private fun calculateSeatCount(seatsLabel: String, selectedSeatIds: List<Int>): Int {
        val labelCount = seatsLabel
            .split(",")
            .map { it.trim() }
            .count { it.isNotBlank() }
        return when {
            labelCount > 0 -> labelCount
            selectedSeatIds.isNotEmpty() -> selectedSeatIds.size
            else -> 1
        }
    }

    private fun applyBrandBadge(source: String) {
        val normalized = source.uppercase(Locale.getDefault())
        val brandText: String
        val colorRes: Int

        when {
            normalized.contains("XXI") -> {
                brandText = "XXI"
                colorRes = R.color.brand_xxi
            }
            normalized.contains("CGV") -> {
                brandText = "CGV"
                colorRes = R.color.brand_cgv
            }
            normalized.contains("CINEPOLIS") -> {
                brandText = "CINEPOLIS"
                colorRes = R.color.brand_cinepolis
            }
            else -> {
                brandText = if (bookingData.serviceName.isNotBlank()) bookingData.serviceName else "BIOSKOP"
                colorRes = R.color.accent_blue
            }
        }

        binding.tvBrand.text = brandText
        val background = binding.tvBrand.background.mutate()
        val color = ContextCompat.getColor(this, colorRes)
        if (background is android.graphics.drawable.GradientDrawable) {
            background.setColor(color)
        } else {
            binding.tvBrand.setBackgroundColor(color)
        }
    }

    private fun startCountdown(millisTotal: Long) {
        countDownTimer = object : CountDownTimer(millisTotal, 1000) {
            override fun onTick(remaining: Long) {
                val min = remaining / 60000
                val sec = (remaining % 60000) / 1000
                binding.tvCountdown.text =
                    "Selesaikan pembayaran Anda dalam %02d : %02d".format(min, sec)
            }
            override fun onFinish() {
                binding.tvCountdown.text = "Waktu pembayaran habis"
                binding.btnPay.isEnabled = false
            }
        }.start()
    }

    override fun onDestroy() {
        countDownTimer?.cancel()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_BOOKING = "extra_booking"
        const val EXTRA_SEATS = "extra_seats"
        const val EXTRA_TOTAL = "extra_total"
        private const val KEY_PENDING_ORDER_CODE = "pending_order_code"
    }
}
