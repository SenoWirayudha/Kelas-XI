package com.komputerkit.moview.ui.cinema

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.komputerkit.moview.data.api.RetrofitClient
import com.komputerkit.moview.data.api.ScheduleDto
import com.komputerkit.moview.ui.cinema.model.CinemaBrand
import com.komputerkit.moview.ui.cinema.model.CinemaSchedule
import com.komputerkit.moview.ui.cinema.model.ShowDate
import com.komputerkit.moview.ui.cinema.model.ShowTime
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

data class MovieScheduleUiState(
    val isLoading: Boolean = false,
    val city: String? = null,
    val availableCities: List<String> = emptyList(),
    val dates: List<ShowDate> = emptyList(),
    val selectedDate: ShowDate? = null,
    val cinemas: List<CinemaSchedule> = emptyList(),
    val filteredCinemas: List<CinemaSchedule> = emptyList(),
    val searchQuery: String = "",
    val error: String? = null
)

class MovieScheduleViewModel(application: Application) : AndroidViewModel(application) {

    private val tag = "MovieScheduleVM"

    private val apiService = RetrofitClient.movieApiService
    private var isPreorderMode: Boolean = false

    private val _uiState = MutableLiveData(MovieScheduleUiState())
    val uiState: LiveData<MovieScheduleUiState> = _uiState

    init {
        val dates = buildDates()
        _uiState.value = _uiState.value?.copy(
            dates = dates,
            selectedDate = dates.firstOrNull()
        )
    }

    fun setPreorderMode(isPreorder: Boolean) {
        isPreorderMode = isPreorder
    }

    fun loadCities() {
        Log.d(tag, "loadCities() start")
        viewModelScope.launch {
            try {
                val response = apiService.getCinemaCities()
                if (response.success && response.data != null) {
                    val cleanCities = response.data.map { it.trim() }.filter { it.isNotBlank() }.distinct()
                    Log.d(tag, "loadCities() success count=${cleanCities.size} cities=$cleanCities")
                    _uiState.postValue(
                        (_uiState.value ?: MovieScheduleUiState()).copy(
                            availableCities = cleanCities
                        )
                    )
                } else {
                    Log.e(tag, "loadCities() failed success=${response.success} message=${response.message}")
                }
            } catch (e: Exception) {
                Log.e(tag, "loadCities() exception: ${e.message}", e)
            }
        }
    }

    fun setCity(city: String) {
        val current = _uiState.value ?: return
        if (current.city == city) return
        Log.d(tag, "setCity() city=$city")
        _uiState.value = current.copy(city = city, error = null)
    }

    fun setDateByIndex(index: Int) {
        val current = _uiState.value ?: return
        val selected = current.dates.getOrNull(index) ?: return
        Log.d(tag, "setDateByIndex() index=$index isoDate=${selected.isoDate}")
        _uiState.value = current.copy(selectedDate = selected, error = null)
        applyFilters()
    }

    fun setSearchQuery(query: String) {
        val current = _uiState.value ?: return
        Log.d(tag, "setSearchQuery() query='${query.trim()}'")
        _uiState.value = current.copy(searchQuery = query)
        applyFilters()
    }

    fun clearError() {
        val current = _uiState.value ?: return
        _uiState.value = current.copy(error = null)
    }

    fun loadSchedules(movieId: Int) {
        val current = _uiState.value ?: return
        Log.d(tag, "loadSchedules() start movieId=$movieId city=${current.city}")
        if (movieId <= 0) {
            Log.e(tag, "loadSchedules() invalid movieId=$movieId")
            _uiState.value = current.copy(error = "Movie ID tidak valid")
            return
        }
        if (current.city.isNullOrBlank()) {
            Log.e(tag, "loadSchedules() skipped because city is empty")
            return
        }

        _uiState.value = current.copy(isLoading = true, error = null)
        viewModelScope.launch {
            try {
                val response = apiService.getSchedules(movieId)
                if (response.success && response.data != null) {
                    val currentState = _uiState.value ?: MovieScheduleUiState()
                    val selectedCity = currentState.city.orEmpty().trim()
                    val allSchedules = response.data
                    val allScheduleCities = allSchedules
                        .map { extractCity(it.cinema_location) }
                        .map { it.trim() }
                        .filter { it.isNotBlank() }
                        .distinct()
                        .sorted()
                    Log.d(
                        tag,
                        "loadSchedules() api success movieId=$movieId totalSchedules=${allSchedules.size} selectedCity=$selectedCity citiesInPayload=$allScheduleCities"
                    )

                    if (allSchedules.isEmpty()) {
                        val msg = "Belum ada jadwal tayang untuk film ini"
                        Log.e(tag, "loadSchedules() no schedules at all for movieId=$movieId")
                        _uiState.postValue(
                            currentState.copy(
                                isLoading = false,
                                cinemas = emptyList(),
                                filteredCinemas = emptyList(),
                                error = msg
                            )
                        )
                        return@launch
                    }

                    val schedulesInSelectedCity = allSchedules.filter { schedule ->
                        val scheduleCity = extractCity(schedule.cinema_location)
                        scheduleCity.equals(selectedCity, ignoreCase = true)
                    }

                    if (schedulesInSelectedCity.isEmpty()) {
                        val availableCities = allScheduleCities
                        val availableCitiesText = if (availableCities.isEmpty()) "-" else availableCities.joinToString(", ")
                        val msg = "Jadwal tidak tersedia di $selectedCity. Kota tersedia: $availableCitiesText"
                        Log.e(tag, "loadSchedules() no schedules for selected city. availableCities=$availableCities")
                        _uiState.postValue(
                            currentState.copy(
                                isLoading = false,
                                cinemas = emptyList(),
                                filteredCinemas = emptyList(),
                                error = msg
                            )
                        )
                        return@launch
                    }

                    val grouped = mapSchedulesToCinemas(schedulesInSelectedCity)
                    val availableScheduleDates = schedulesInSelectedCity
                        .map { it.show_date }
                        .distinct()
                        .sorted()
                    val enabledDates = if (isPreorderMode) {
                        buildDatesFromSchedules(availableScheduleDates)
                    } else {
                        currentState.dates.map { date ->
                            date.copy(isEnabled = availableScheduleDates.contains(date.isoDate))
                        }
                    }
                    val effectiveSelectedDate = when {
                        currentState.selectedDate?.isoDate in availableScheduleDates -> currentState.selectedDate
                        else -> enabledDates.firstOrNull { it.isoDate in availableScheduleDates }
                            ?: currentState.selectedDate
                    }
                    val dateFiltered = filterByDate(grouped, effectiveSelectedDate?.isoDate)
                    Log.d(
                        tag,
                        "loadSchedules() mapped cinemas=${grouped.size} date=${effectiveSelectedDate?.isoDate} dateFiltered=${dateFiltered.size}"
                    )
                    _uiState.postValue(
                        currentState.copy(
                            isLoading = false,
                            dates = enabledDates,
                            cinemas = grouped,
                            selectedDate = effectiveSelectedDate,
                            filteredCinemas = applySearchFilter(dateFiltered, _uiState.value?.searchQuery.orEmpty()),
                            error = null
                        )
                    )
                } else {
                    Log.e(tag, "loadSchedules() failed success=${response.success} message=${response.message}")
                    _uiState.postValue(
                        (_uiState.value ?: MovieScheduleUiState()).copy(
                            isLoading = false,
                            cinemas = emptyList(),
                            filteredCinemas = emptyList(),
                            error = response.message ?: "Gagal memuat jadwal"
                        )
                    )
                }
            } catch (e: Exception) {
                Log.e(tag, "loadSchedules() exception: ${e.message}", e)
                _uiState.postValue(
                    (_uiState.value ?: MovieScheduleUiState()).copy(
                        isLoading = false,
                        cinemas = emptyList(),
                        filteredCinemas = emptyList(),
                        error = e.message ?: "Terjadi kesalahan jaringan"
                    )
                )
            }
        }
    }

    private fun applyFilters() {
        val current = _uiState.value ?: return
        val dateFiltered = filterByDate(current.cinemas, current.selectedDate?.isoDate)
        Log.d(
            tag,
            "applyFilters() cinemas=${current.cinemas.size} date=${current.selectedDate?.isoDate} dateFiltered=${dateFiltered.size} query='${current.searchQuery.trim()}'"
        )
        _uiState.value = current.copy(filteredCinemas = applySearchFilter(dateFiltered, current.searchQuery))
    }

    private fun applySearchFilter(items: List<CinemaSchedule>, query: String): List<CinemaSchedule> {
        val normalized = query.trim().lowercase()
        if (normalized.isBlank()) return items
        return items.filter { it.cinemaName.lowercase().contains(normalized) }
    }

    private fun filterByDate(items: List<CinemaSchedule>, isoDate: String?): List<CinemaSchedule> {
        if (isoDate.isNullOrBlank()) return items
        return items.mapNotNull { cinema ->
            val timesForDate = cinema.showTimes.filter { it.time.startsWith("$isoDate ") }
                .map { it.copy(time = it.time.removePrefix("$isoDate ")) }
            if (timesForDate.isEmpty()) null else cinema.copy(showTimes = timesForDate)
        }
    }

    private fun mapSchedulesToCinemas(schedules: List<ScheduleDto>): List<CinemaSchedule> {
        return schedules
            .groupBy { it.cinema_name to it.studio_name }
            .map { (groupKey, rows) ->
                val (cinemaName, studioName) = groupKey
                val sortedRows = rows.sortedWith(compareBy({ it.show_date }, { it.show_time }))
                val first = sortedRows.first()

                CinemaSchedule(
                    cinemaId = cinemaName,
                    cinemaName = cinemaName,
                    serviceName = first.service_name?.trim().orEmpty(),
                    studioName = studioName,
                    studioType = first.studio_type?.takeIf { it.isNotBlank() } ?: studioName,
                    priceRange = formatPriceRange(
                        (first.price_min ?: first.ticket_price).toInt(),
                        (first.price_max ?: first.ticket_price).toInt()
                    ),
                    brand = detectBrand(cinemaName),
                    showTimes = sortedRows.map {
                        ShowTime(
                            time = "${it.show_date} ${formatShowTime(it.show_time)}",
                            scheduleId = it.schedule_id,
                            isAvailable = isScheduleAvailable(it)
                        )
                    }
                )
            }
            .sortedWith(compareBy({ it.cinemaName }, { it.studioType }))
    }

    private fun formatShowTime(rawTime: String): String {
        val normalized = rawTime.trim()
        return when {
            normalized.matches(Regex("^\\d{2}:\\d{2}:\\d{2}$")) -> normalized.substring(0, 5)
            normalized.matches(Regex("^\\d{2}:\\d{2}$")) -> normalized
            else -> normalized
        }
    }

    private fun isScheduleAvailable(schedule: ScheduleDto): Boolean {
        val status = schedule.status.orEmpty().trim().lowercase()
        if (status == "expired" || status == "cancelled" || status == "closed") return false
        if (schedule.is_open == false) return false

        // Mirror the backend's ScheduleRules for online sales: close 10 minutes before the
        // show starts. Checking here too means a stale/missing `is_open` from the API can no
        // longer let a schedule that is already past its cutoff look bookable (the web app
        // enforces the same rule, so both channels now agree).
        val startsAt = parseShowStartMillis(schedule.show_date, schedule.show_time)
            ?: return schedule.is_open ?: true
        return System.currentTimeMillis() < startsAt - ONLINE_CLOSE_BEFORE_MIN * 60_000L
    }

    /** Parses "yyyy-MM-dd" + "HH:mm[:ss]" in the device timezone; null when unparseable. */
    private fun parseShowStartMillis(showDate: String, showTime: String): Long? {
        val normalizedTime = showTime.trim().let { t ->
            when {
                t.matches(Regex("^\\d{2}:\\d{2}$")) -> "$t:00"
                else -> t
            }
        }
        val patterns = listOf("yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm")
        for (pattern in patterns) {
            try {
                val parsed = SimpleDateFormat(pattern, Locale.US).parse("${showDate.trim()} $normalizedTime")
                if (parsed != null) return parsed.time
            } catch (_: Exception) {
                // try next pattern
            }
        }
        return null
    }

    private fun extractCity(cinemaLocation: String): String {
        val city = cinemaLocation.substringBefore(',').trim()
        return city.ifBlank { cinemaLocation.trim() }
    }

    private fun detectBrand(cinemaName: String): CinemaBrand {
        val upper = cinemaName.uppercase()
        return when {
            upper.contains("XXI") -> CinemaBrand.XXI
            upper.contains("CGV") -> CinemaBrand.CGV
            upper.contains("CINEPOLIS") -> CinemaBrand.CINEPOLIS
            else -> CinemaBrand.OTHER
        }
    }

    /** "Rp50.000" when every seat type costs the same, otherwise "Rp50.000 \u2013 Rp60.000". */
    private fun formatPriceRange(min: Int, max: Int): String {
        val minFormatted = formatRupiah(min)
        return if (min >= max) minFormatted else "$minFormatted \u2013 ${formatRupiah(max)}"
    }

    private fun formatRupiah(value: Int): String {
        val digits = value.toString().reversed().chunked(3).joinToString(".").reversed()
        return "Rp$digits"
    }

    private fun buildDates(): List<ShowDate> {
        val calendar = Calendar.getInstance()
        val monthNames = listOf("Jan", "Feb", "Mar", "Apr", "Mei", "Jun", "Jul", "Agu", "Sep", "Okt", "Nov", "Des")
        val dayNames = listOf("MIN", "SEN", "SEL", "RAB", "KAM", "JUM", "SAB")
        val isoFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)

        return (0..6).map { i ->
            if (i > 0) {
                calendar.add(Calendar.DAY_OF_YEAR, 1)
            }
            ShowDate(
                day = calendar.get(Calendar.DAY_OF_MONTH),
                month = monthNames[calendar.get(Calendar.MONTH)],
                label = if (i == 0) "Hari ini" else dayNames[calendar.get(Calendar.DAY_OF_WEEK) - 1],
                isoDate = isoFormat.format(calendar.time)
            )
        }
    }

    private fun buildDatesFromSchedules(scheduleDates: List<String>): List<ShowDate> {
        val monthNames = listOf("Jan", "Feb", "Mar", "Apr", "Mei", "Jun", "Jul", "Agu", "Sep", "Okt", "Nov", "Des")
        val dayNames = listOf("MIN", "SEN", "SEL", "RAB", "KAM", "JUM", "SAB")
        val parser = SimpleDateFormat("yyyy-MM-dd", Locale.US)

        return scheduleDates.mapNotNull { isoDate ->
            try {
                val date = parser.parse(isoDate) ?: return@mapNotNull null
                val calendar = Calendar.getInstance().apply { time = date }
                ShowDate(
                    day = calendar.get(Calendar.DAY_OF_MONTH),
                    month = monthNames[calendar.get(Calendar.MONTH)],
                    label = dayNames[calendar.get(Calendar.DAY_OF_WEEK) - 1],
                    isoDate = isoDate,
                    isEnabled = true
                )
            } catch (_: Exception) {
                null
            }
        }
    }

    private companion object {
        /** Same rule as the backend's ScheduleRules::ONLINE_CLOSE_BEFORE_MIN. */
        const val ONLINE_CLOSE_BEFORE_MIN = 10L
    }
}
