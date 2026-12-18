package com.komputerkit.moview.ui.cinema

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.Manifest
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.bumptech.glide.Glide
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.komputerkit.moview.R
import com.komputerkit.moview.databinding.ActivityMovieScheduleBinding
import com.komputerkit.moview.data.api.RetrofitClient
import com.komputerkit.moview.ui.cinema.adapter.CinemaScheduleAdapter
import com.komputerkit.moview.ui.cinema.adapter.DateTabAdapter
import com.komputerkit.moview.ui.cinema.model.*
import com.komputerkit.moview.ui.common.AgeRatingWarning
import com.komputerkit.moview.util.AgeRating
import com.komputerkit.moview.util.CityLocator
import com.komputerkit.moview.util.ServerConfig
import com.komputerkit.moview.util.showSnackbar
import com.komputerkit.moview.util.SnackbarType
import com.komputerkit.moview.util.WindowInsetsHelper
import kotlinx.coroutines.launch
import java.util.Locale

class MovieScheduleActivity : AppCompatActivity() {

    private val logTag: String = "MovieScheduleActivity"

    private lateinit var binding: ActivityMovieScheduleBinding
    private lateinit var viewModel: MovieScheduleViewModel
    private lateinit var dateAdapter: DateTabAdapter
    private lateinit var cinemaAdapter: CinemaScheduleAdapter

    private var allCinemas: List<CinemaSchedule> = emptyList()
    private var movieTitle: String = ""
    private var moviePosterUrl: String = ""
    private var movieBackdropUrl: String = ""
    private var movieRating: Double = 0.0
    private var movieAgeRating: String? = null
    private var movieLsfRating: String? = null
    private var movieGenre: String = ""
    private var movieDuration: String = ""
    private var movieDirector: String = ""
    private var selectedDate: ShowDate? = null
    private var selectedCinema: CinemaSchedule? = null
    private var selectedTime: ShowTime? = null
    private var movieId = 0
    private var movieTrailerUrl = ""
    private var cities: List<String> = emptyList()
    private var isPreorderMovie: Boolean = false

    /** Runs once the location permission is granted (set when the icon is tapped). */
    private var pendingCityDetect: (() -> Unit)? = null

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val action = pendingCityDetect
        pendingCityDetect = null
        if (granted) {
            action?.invoke()
        } else {
            showSnackbar("Izin lokasi ditolak, pilih kota manual", SnackbarType.INFO)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMovieScheduleBinding.inflate(layoutInflater)
        setContentView(binding.root)
        viewModel = ViewModelProvider(this)[MovieScheduleViewModel::class.java]

        // Read intent extras
        movieTitle = intent.getStringExtra(EXTRA_MOVIE_TITLE) ?: "HOPPERS"
        moviePosterUrl = intent.getStringExtra(EXTRA_POSTER_URL) ?: ""
        movieBackdropUrl = intent.getStringExtra(EXTRA_BACKDROP_URL) ?: ""
        movieRating = intent.getDoubleExtra(EXTRA_RATING, 0.0)
        movieAgeRating = intent.getStringExtra(EXTRA_AGE_RATING)
        movieLsfRating = intent.getStringExtra(EXTRA_LSF_RATING)
        movieGenre = intent.getStringExtra(EXTRA_GENRE) ?: ""
        movieDuration = intent.getStringExtra(EXTRA_DURATION) ?: ""
        movieDirector = intent.getStringExtra(EXTRA_DIRECTOR) ?: ""
        movieId = intent.getIntExtra(EXTRA_MOVIE_ID, 0)
        isPreorderMovie = intent.getBooleanExtra(EXTRA_IS_PREORDER, false)
        Log.d(logTag, "onCreate() movieId=$movieId title='$movieTitle'")
        viewModel.setPreorderMode(isPreorderMovie)

        populateMovieInfo()
        setupBackdropParallax()
        setupImmersiveStatusBar()
        updateBuyButton()  // start disabled
        if (movieId > 0) fetchMovieDetails(movieId)
        setupDates()
        setupCinemas()
        setupSearchFilter()
        setupClickListeners()
        observeViewModel()
        viewModel.loadCities()
        restoreSelectedCity()
    }

    /** Backdrop parallax on scroll, same implementation as film detail (no zoom). */
    private fun setupBackdropParallax() {
        binding.scrollView.setOnScrollChangeListener { _, _, scrollY, _, _ ->
            val backdropHeight = binding.frameBackdrop.height
            if (backdropHeight <= 0) return@setOnScrollChangeListener
            val progress = (scrollY.toFloat() / backdropHeight).coerceIn(0f, 1f)
            binding.frameBackdrop.translationY = scrollY * 0.35f
            binding.frameBackdrop.alpha = 1f - progress * 0.35f
        }
    }

    // Edge-to-edge: let the backdrop bleed behind the status bar (transparent).
    // The top of the backdrop already has a dark scrim (gradient_backdrop_top),
    // so the default light status bar icons stay readable over it.
    private fun setupImmersiveStatusBar() {
        // Push the sticky back button below the status bar so it isn't overlapped
        // by the clock/icons, and keep the buy button above the navigation bar.
        // This composes with the sticky-header fix: the button stays pinned at the
        // top of the screen, just offset below the insets.
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val top = insets.getInsets(WindowInsetsCompat.Type.systemBars()).top
            val bottom = insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom

            val backLp = binding.btnBackContainer.layoutParams as ViewGroup.MarginLayoutParams
            backLp.topMargin = top + resources.getDimensionPixelSize(R.dimen.back_button_margin)
            binding.btnBackContainer.layoutParams = backLp

            val buyLp = binding.btnBuyTicket.layoutParams as ViewGroup.MarginLayoutParams
            buyLp.bottomMargin = bottom + resources.getDimensionPixelSize(R.dimen.back_button_margin)
            binding.btnBuyTicket.layoutParams = buyLp

            insets
        }
        applyImmersiveStatusBar(true)
    }

    // Applied on onResume and restored on onPause, because restoring in onDestroy would
    // run after the next window's onResume and clobber its edge-to-edge state.
    private fun applyImmersiveStatusBar(immersive: Boolean) {
        WindowInsetsHelper.applyImmersiveWindow(
            this,
            immersive = immersive,
            darkStatusBarIcons = false,
            includeNavigationBar = false
        )
    }

    override fun onResume() {
        super.onResume()
        applyImmersiveStatusBar(true)

        // Showtimes close 10 minutes before the show starts, so a list loaded earlier can
        // contain slots that have just expired. Re-fetch when returning to this screen
        // (e.g. after backing out of seat selection) instead of trusting the cached list.
        val state = viewModel.uiState.value
        if (state != null && !state.city.isNullOrBlank() && movieId > 0) {
            viewModel.loadSchedules(movieId)
        }
    }

    override fun onPause() {
        applyImmersiveStatusBar(false)
        super.onPause()
    }

    private fun populateMovieInfo() {
        binding.tvMovieTitle.text = movieTitle
        binding.tvGenre.text = movieGenre
        binding.tvDuration.text = movieDuration
        binding.tvDirector.text = movieDirector
        val displayAgeRating = AgeRating.display(movieLsfRating, movieAgeRating)
        binding.layoutAgeRating.visibility =
            if (displayAgeRating == null) View.GONE else View.VISIBLE
        binding.tvAgeRating.text = displayAgeRating.orEmpty()
        if (movieRating > 0) {
            binding.tvRating.text = String.format("%.1f", movieRating)
            binding.tvStars.text = ratingToStars(movieRating)
        }
        binding.btnTrailer.root.visibility = View.GONE

        if (moviePosterUrl.isNotBlank()) {
            Glide.with(this).load(ServerConfig.fixUrl(moviePosterUrl))
                .placeholder(com.komputerkit.moview.util.PosterFallbackDrawable(this, movieTitle))
                .error(com.komputerkit.moview.util.PosterFallbackDrawable(this, movieTitle))
                .into(binding.ivPoster)
        } else {
            binding.ivPoster.setImageDrawable(com.komputerkit.moview.util.PosterFallbackDrawable(this, movieTitle))
        }
        if (movieBackdropUrl.isNotBlank()) {
            Glide.with(this).load(ServerConfig.fixUrl(movieBackdropUrl)).into(binding.ivBackdrop)
        }
    }

    private fun ratingToStars(rating: Double): String {
        val filled = rating.toInt().coerceIn(0, 5)
        val half = if (rating - filled.toDouble() >= 0.5) 1 else 0
        val empty = 5 - filled - half
        return "★".repeat(filled) + (if (half == 1) "⭑" else "") + "☆".repeat(empty)
    }

    private fun setupDates() {
        dateAdapter = DateTabAdapter(emptyList()) { pos ->
            clearSelectedSchedule()
            viewModel.setDateByIndex(pos)
        }
        binding.rvDates.layoutManager =
            LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        binding.rvDates.adapter = dateAdapter
    }

    private fun setupCinemas() {
        cinemaAdapter = CinemaScheduleAdapter(emptyList()) { cinema, time ->
            selectedCinema = cinema
            selectedTime = time
            updateBuyButton()
        }
        binding.rvCinemas.layoutManager = LinearLayoutManager(this)
        binding.rvCinemas.adapter = cinemaAdapter
    }

    private fun updateBuyButton() {
        val hasSelection = selectedCinema != null && selectedTime != null
        binding.btnBuyTicket.isEnabled = hasSelection
        binding.btnBuyTicket.alpha = if (hasSelection) 1f else 0.45f
    }

    private fun clearSelectedSchedule() {
        selectedCinema = null
        selectedTime = null
        updateBuyButton()
    }

    private fun setupSearchFilter() {
        binding.etSearchCinema.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                // Explicit filtering is triggered by Filter button.
            }
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        })
    }

    private fun setupClickListeners() {
        binding.btnBack.setOnClickListener { finish() }
        binding.btnCityPicker.setOnClickListener { showCityBottomSheet() }
        binding.btnFilter.setOnClickListener { applyCinemaFilter() }

        binding.ivPoster.setOnClickListener {
            if (movieId > 0) {
                val intent = Intent(this, com.komputerkit.moview.MainActivity::class.java).apply {
                    putExtra("navigate_to_movie_id", movieId)
                    addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                startActivity(intent)
            }
        }

        binding.btnTrailer.root.setOnClickListener {
            if (movieTrailerUrl.isNotBlank()) {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(movieTrailerUrl)))
            }
        }

        binding.btnBuyTicket.setOnClickListener {
            val cinema = selectedCinema ?: allCinemas.firstOrNull() ?: return@setOnClickListener
            val time = selectedTime?.time ?: cinema.showTimes.firstOrNull()?.time ?: "13:00"
            val dateStr = selectedDate?.let { "${it.day} ${it.month}" } ?: "Hari ini"

            val bookingData = BookingData(
                scheduleId = selectedTime?.scheduleId ?: 0,
                movieTitle = movieTitle,
                moviePosterUrl = moviePosterUrl,
                movieRating = movieRating,
                movieAgeRating = AgeRating.display(movieLsfRating, movieAgeRating),
                serviceName = cinema.serviceName,
                cinemaName = cinema.cinemaName,
                studioName = cinema.studioName,
                studioType = cinema.studioType,
                showDate = dateStr,
                showTime = time,
                ticketPrice = extractPrice(cinema.priceRange)
            )
            AgeRatingWarning.showIfLsf21Plus(this, movieLsfRating) {
                val intent = Intent(this, SeatSelectionActivity::class.java)
                intent.putExtra(SeatSelectionActivity.EXTRA_BOOKING, bookingData)
                startActivity(intent)
            }
        }
    }

    private fun observeViewModel() {
        viewModel.uiState.observe(this) { state ->
            Log.d(
                logTag,
                "observeState city=${state.city} loading=${state.isLoading} cinemas=${state.filteredCinemas.size} error=${state.error}"
            )
            selectedDate = state.selectedDate
            cities = state.availableCities

            if (state.dates.isNotEmpty()) {
                val selectedIndex = state.dates.indexOfFirst { it.isoDate == state.selectedDate?.isoDate }
                dateAdapter = DateTabAdapter(state.dates, if (selectedIndex >= 0) selectedIndex else 0) { pos ->
                    clearSelectedSchedule()
                    viewModel.setDateByIndex(pos)
                }
                binding.rvDates.adapter = dateAdapter
            }

            if (state.city.isNullOrBlank()) {
                binding.tvSelectedCity.text = "Pilih Kota"
                binding.tvSelectedCity.setTextColor(getColor(com.komputerkit.moview.R.color.text_secondary))
            } else {
                binding.tvSelectedCity.text = state.city
                binding.tvSelectedCity.setTextColor(getColor(com.komputerkit.moview.R.color.text_primary))
            }

            binding.tvCityRequired.visibility = if (state.city.isNullOrBlank()) View.VISIBLE else View.GONE
            binding.layoutScheduleContent.visibility = if (state.city.isNullOrBlank()) View.GONE else View.VISIBLE
            binding.progressSchedules.visibility = if (state.isLoading) View.VISIBLE else View.GONE

            val noData = !state.isLoading && state.city != null && state.error.isNullOrBlank() && state.filteredCinemas.isEmpty()
            if (!state.error.isNullOrBlank()) {
                binding.tvScheduleError.visibility = View.VISIBLE
                binding.tvScheduleError.text = state.error
                binding.tvScheduleError.setTextColor(getColor(com.komputerkit.moview.R.color.red))
                Log.e(logTag, "uiError='${state.error}' movieId=$movieId city=${state.city}")
            } else if (noData) {
                binding.tvScheduleError.visibility = View.VISIBLE
                binding.tvScheduleError.text = "Jadwal tidak ditemukan untuk kota/tanggal/filter ini"
                binding.tvScheduleError.setTextColor(getColor(com.komputerkit.moview.R.color.text_secondary))
                Log.w(logTag, "noDataState movieId=$movieId city=${state.city} query='${state.searchQuery}'")
            } else {
                binding.tvScheduleError.visibility = View.GONE
            }

            allCinemas = state.filteredCinemas
            cinemaAdapter.updateList(allCinemas)
            if (selectedTime != null) {
                val stillExists = allCinemas.any { cinema ->
                    cinema.showTimes.any { it.scheduleId == selectedTime?.scheduleId }
                }
                if (!stillExists) {
                    clearSelectedSchedule()
                }
            }
        }
    }

    private fun applyCinemaFilter() {
        val query = binding.etSearchCinema.text?.toString().orEmpty().trim()
        Log.d(logTag, "applyCinemaFilter() query='$query'")
        viewModel.setSearchQuery(query)
        if (query.isBlank()) {
            showSnackbar("Menampilkan semua bioskop", SnackbarType.INFO)
        }
    }

    private fun showCityBottomSheet() {
        if (cities.isEmpty()) {
            binding.tvScheduleError.visibility = View.VISIBLE
            binding.tvScheduleError.text = "Daftar kota belum tersedia, coba lagi"
            return
        }

        val dialog = BottomSheetDialog(this)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 24, 32, 8)
        }

        val titleTypeface = androidx.core.content.res.ResourcesCompat.getFont(
            this, R.font.inter_semibold
        )
        val cityTypeface = androidx.core.content.res.ResourcesCompat.getFont(
            this, R.font.font_family_inter
        )

        // Header: "Pilih Kota" on the left, the location shortcut on the right.
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }

        val title = TextView(this).apply {
            text = "Pilih Kota"
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            typeface = titleTypeface
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        headerRow.addView(title)

        val status = TextView(this).apply {
            textSize = 12f
            setTextColor(getColor(R.color.text_secondary))
            typeface = cityTypeface
            visibility = View.GONE
        }

        var detectAction: (() -> Unit)? = null

        val locationIcon = ImageView(this).apply {
            setImageResource(R.drawable.ic_location)
            imageTintList = android.content.res.ColorStateList.valueOf(getColor(R.color.accent_blue))
            contentDescription = "Pakai lokasi saya"
            val pad = (resources.displayMetrics.density * 8).toInt()
            setPadding(pad, pad, pad, pad)
            // Borderless ripple from the theme (same as other icon buttons).
            run {
                val out = android.util.TypedValue()
                if (theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, out, true)) {
                    background = androidx.core.content.ContextCompat.getDrawable(this@MovieScheduleActivity, out.resourceId)
                }
            }
            setOnClickListener { detectAction?.invoke() }
        }
        headerRow.addView(
            locationIcon,
            LinearLayout.LayoutParams(
                (resources.displayMetrics.density * 40).toInt(),
                (resources.displayMetrics.density * 40).toInt()
            ).apply { marginStart = (resources.displayMetrics.density * 8).toInt() }
        )

        container.addView(headerRow)
        container.addView(
            status,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (resources.displayMetrics.density * 4).toInt() }
        )

        // "Pakai lokasi saya": detect → match against the backend city list → apply.
        detectAction = detect@{
            if (cities.isEmpty()) {
                status.visibility = View.VISIBLE
                status.text = "Daftar kota belum dimuat, coba lagi sebentar"
                return@detect
            }
            status.visibility = View.VISIBLE
            status.text = "Mendeteksi lokasi…"
            lifecycleScope.launch {
                val result = CityLocator.detect(this@MovieScheduleActivity)
                if (isFinishing || isDestroyed) return@launch

                val matched = matchCity(result.candidates)
                when {
                    matched != null -> {
                        applyCity(matched, manual = false)
                        dialog.dismiss()
                        showSnackbar("Kota terdeteksi: $matched", SnackbarType.SUCCESS)
                    }
                    result.noPermission -> status.text = "Izin lokasi diperlukan untuk deteksi otomatis"
                    result.candidates.isEmpty() ->
                        status.text = "Lokasi tidak terdeteksi, pilih kota manual"
                    else -> status.text =
                        "Kota ${result.candidates.first()} belum tersedia di daftar"
                }
            }
        }

        locationIcon.setOnClickListener {
            val action = detectAction
            if (action == null) return@setOnClickListener
            if (CityLocator.hasPermission(this)) {
                action()
            } else {
                // Detect right after the user grants the permission.
                pendingCityDetect = action
                locationPermissionLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
            }
        }

        // City rows are plain clickable TextViews (button-role) — the theme's
        // fontFamily does not reach programmatically-created TextViews reliably,
        // so pin Inter directly.
        cities.forEach { city ->
            val item = TextView(this).apply {
                text = city.toString().trim()
                textSize = 14f
                typeface = cityTypeface
                setTextColor(getColor(R.color.text_primary))
                setPadding(8, 20, 8, 20)
                setOnClickListener {
                    clearSelectedSchedule()
                    applyCity(city.toString().trim(), manual = true)
                    Log.d(logTag, "citySelected=$city -> loadSchedules(movieId=$movieId)")
                    dialog.dismiss()
                }
            }
            container.addView(item)
        }

        dialog.setContentView(container)
        dialog.show()
    }

    /** City chosen earlier (auto or manual) is reused for this and later sessions. */
    private fun restoreSelectedCity() {
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val saved = prefs.getString(KEY_CITY, null)?.trim().orEmpty()
        if (saved.isEmpty()) return
        if (cities.isNotEmpty() && cities.none { it.equals(saved, ignoreCase = true) }) return
        viewModel.setCity(saved)
        viewModel.loadSchedules(movieId)
    }

    /**
     * Applies a city to this session and remembers it. A manual pick is stored as
     * manual, so it keeps winning over later automatic detection.
     */
    private fun applyCity(city: String, manual: Boolean) {
        viewModel.setCity(city)
        viewModel.loadSchedules(movieId)
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putString(KEY_CITY, city)
            .putBoolean(KEY_CITY_MANUAL, manual)
            .apply()
    }

    /** Detected address parts → a city that exists in the backend list. */
    private fun matchCity(candidates: List<String>): String? {
        if (candidates.isEmpty()) return null
        val normalized = cities.associateBy { normalizeCity(it) }

        candidates.forEach { candidate ->
            val key = normalizeCity(candidate)
            if (key.isEmpty()) return@forEach
            normalized[key]?.let { return it }
            // "Yogyakarta" vs "Kota Yogyakarta" / "Sleman" vs "Kabupaten Sleman".
            normalized.entries.firstOrNull { (dbKey, _) ->
                dbKey.isNotEmpty() && (dbKey.contains(key) || key.contains(dbKey))
            }?.let { return it.value }
        }
        return null
    }

    /** Lowercase, drop the "Kota/Kabupaten" prefix and punctuation. */
    private fun normalizeCity(value: String): String = value.lowercase(Locale.getDefault())
        .replace("kabupaten ", "")
        .replace("kab. ", "")
        .replace("kab ", "")
        .replace("kota ", "")
        .filter { it.isLetter() }

    private fun fetchMovieDetails(movieId: Int) {
        lifecycleScope.launch {
            try {
                val response = RetrofitClient.movieApiService.getMovieDetail(movieId)
                if (response.success && response.data != null) {
                    val dto = response.data
                    val backdropPath = dto.backdrop_path
                    if (!backdropPath.isNullOrBlank()) {
                        Glide.with(this@MovieScheduleActivity)
                            .load(ServerConfig.fixUrl(backdropPath))
                            .into(binding.ivBackdrop)
                    }
                    if (!dto.duration.isNullOrBlank()) binding.tvDuration.text = dto.duration
                    val director = dto.directors
                        ?.mapNotNull { it.name.trim().takeIf { name -> name.isNotEmpty() } }
                        ?.joinToString(", ")
                    if (!director.isNullOrBlank()) binding.tvDirector.text = director
                    val trailer = dto.trailer_url
                    if (!trailer.isNullOrBlank()) {
                        movieTrailerUrl = trailer
                        binding.btnTrailer.root.visibility = View.VISIBLE
                    }
                    val avgRating = dto.statistics?.average_rating?.toDouble() ?: 0.0
                    if (avgRating > 0) {
                        movieRating = avgRating
                        binding.tvRating.text = String.format("%.1f", avgRating)
                        binding.tvStars.text = ratingToStars(avgRating)
                    }
                }
            } catch (_: Exception) {}
        }
    }

    override fun onDestroy() {
        super.onDestroy()
    }

    private fun extractPrice(priceRange: String): Int {
        return try {
            val first = priceRange.replace("Rp","").replace(".","")
                .split("-").first().trim().toInt()
            first
        } catch (e: Exception) { 35000 }
    }

    companion object {
        private const val PREFS = "MoviewPrefs"
        private const val KEY_CITY = "scheduleCity"
        private const val KEY_CITY_MANUAL = "scheduleCityManual"

        const val EXTRA_MOVIE_TITLE = "extra_movie_title"
        const val EXTRA_POSTER_URL = "extra_poster_url"
        const val EXTRA_BACKDROP_URL = "extra_backdrop_url"
        const val EXTRA_RATING = "extra_rating"
        const val EXTRA_AGE_RATING = "extra_age_rating"
        const val EXTRA_LSF_RATING = "extra_lsf_rating"
        const val EXTRA_GENRE = "extra_genre"
        const val EXTRA_DURATION = "extra_duration"
        const val EXTRA_DIRECTOR = "extra_director"
        const val EXTRA_MOVIE_ID = "extra_movie_id"
        const val EXTRA_IS_PREORDER = "extra_is_preorder"
    }
}
