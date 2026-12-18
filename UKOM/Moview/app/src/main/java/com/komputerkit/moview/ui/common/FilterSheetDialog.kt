package com.komputerkit.moview.ui.common

import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.komputerkit.moview.R
import com.komputerkit.moview.databinding.DialogFilterSheetBinding

data class FilterSheetResult(
    val genre: String? = null,
    val theme: String? = null,
    val language: String? = null,
    val country: String? = null,
    val productionHouse: String? = null,
    val releaseYearChoice: String? = null,
    val ratingChoice: String? = null,
    /** Star rating filter mode for callers that pass ratingModeOptions. */
    val ratingMode: String? = null,
    /** Exact star value for [RATING_MODE_RATED] (0.5 - 5.0). */
    val ratingExact: Float? = null,
    /** Inclusive bounds for [RATING_MODE_RANGE] (0.5 - 5.0). */
    val ratingRangeMin: Float? = null,
    val ratingRangeMax: Float? = null,
    val year: Int? = null,
    val dateChoice: String? = null,
    val sortChoice: String? = null,
    /** Saring (bukan urutkan): Feature Length / Short Film. */
    val durationChoice: String? = null
)

data class FilterSheetOptions(
    val genres: List<String> = emptyList(),
    val themes: List<String> = emptyList(),
    val languages: List<String> = emptyList(),
    val countries: List<String> = emptyList(),
    val productionHouses: List<String> = emptyList(),
    val years: List<String> = emptyList(),
    val dateOptions: List<String> = emptyList(),
    val sortOptions: List<String> = emptyList(),
    /** Callers that filter by something other than film rating pass their own list. */
    val ratingOptions: List<String> = FilterSheetDialog.RATING_OPTIONS,
    /**
     * When set, the Rating category shows these modes plus star pickers
     * (Any / Rated / Rated in range) instead of the plain option list.
     */
    val ratingModeOptions: List<String>? = null,
    val durationOptions: List<String> = FilterSheetDialog.DURATION_OPTIONS
)

class FilterSheetDialog(
    private val context: Context,
    private val options: FilterSheetOptions,
    private val initial: FilterSheetResult,
    private val onApply: (FilterSheetResult) -> Unit,
    private val initialCategory: Category = Category.GENRE,
    private val enabledCategories: Set<Category>? = null
) {

    enum class Category(val label: String) {
        GENRE("Genre"),
        THEME("Theme"),
        LANGUAGE("Language"),
        COUNTRY("Country"),
        PRODUCTION_HOUSE("Production House"),
        RELEASE_YEAR("Release Year"),
        RATING("Rating"),
        YEAR("Year"),
        DATE("Date"),
        SORT("Sort"),
        DURATION("Duration")
    }

    companion object {
        val RELEASE_YEAR_OPTIONS = listOf("Newest First", "Earliest First")
        /** Filter (not sort): films with no duration never match either option. */
        const val DURATION_FEATURE = "Feature Length"
        const val DURATION_SHORT = "Short Film"
        val DURATION_OPTIONS = listOf(DURATION_FEATURE, DURATION_SHORT)
        /** New global sort options. */
        const val SORT_LIST_ORDER = "Urutan List"
        const val SORT_POPULARITY_ALL_TIME = "Popularitas (All Time)"
        const val SORT_DATE_ADDED = "Date Added"
        const val SORT_DATE_LIKED = "Date Liked"
        const val SORT_DATE_WATCHED = "Date Watched"
        val RATING_OPTIONS = listOf(
            "Highest Rated: Average",
            "Highest Rated: Your",
            "Lowest Rated: Average",
            "Lowest Rated: Your"
        )

        /** Review rating filters: no filter, one exact value, or an inclusive range. */
        const val RATING_MODE_ANY = "Any"
        const val RATING_MODE_RATED = "Rated"
        const val RATING_MODE_RANGE = "Rated in range"
        val RATING_MODE_OPTIONS = listOf(
            RATING_MODE_ANY,
            RATING_MODE_RATED,
            RATING_MODE_RANGE
        )
    }

    private val binding by lazy { DialogFilterSheetBinding.inflate(LayoutInflater.from(context)) }
    private var activeCategory = initialCategory
    private var selection = initial
    private var fullList: List<String> = emptyList()
    private var filteredList: List<String> = emptyList()

    /** True while the rating panel is being set from code (skip mode callbacks). */
    private var syncingRatingUi = false

    private val ratingModesEnabled: Boolean
        get() = !options.ratingModeOptions.isNullOrEmpty()

    private val androidDialog = android.app.Dialog(
        context,
        android.R.style.Theme_Translucent_NoTitleBar_Fullscreen
    )

    fun show() {
        androidDialog.setContentView(binding.root)
        androidDialog.window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        androidDialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        setupCategoryChips()
        setupSearch()
        setupList()
        setupRatingPanel()
        setupActions()

        selectCategory(initialCategory)
        syncRatingPanelFromSelection()

        androidDialog.show()
    }

    private fun setupCategoryChips() {
        // Force Inter — same reason as Search chips (style's fontFamily not picked up by Chip)
        val inter = androidx.core.content.res.ResourcesCompat.getFont(context, R.font.font_family_inter)
        listOf(binding.chipGenre, binding.chipTheme, binding.chipLanguage, binding.chipCountry, binding.chipProductionHouse, binding.chipReleaseYear, binding.chipRating, binding.chipYear, binding.chipDate, binding.chipSort, binding.chipDuration).forEach { it.typeface = inter }

        // Hide categories that the caller did not enable (null = all enabled)
        fun enable(category: Category, view: View) {
            view.isVisible = enabledCategories?.contains(category) ?: true
        }
        enable(Category.GENRE, binding.chipGenre)
        enable(Category.THEME, binding.chipTheme)
        enable(Category.LANGUAGE, binding.chipLanguage)
        enable(Category.COUNTRY, binding.chipCountry)
        enable(Category.RELEASE_YEAR, binding.chipReleaseYear)
        enable(Category.RATING, binding.chipRating)
        enable(Category.YEAR, binding.chipYear)
        enable(Category.DATE, binding.chipDate)
        enable(Category.PRODUCTION_HOUSE, binding.chipProductionHouse)

        binding.chipGenre.setOnClickListener { selectCategory(Category.GENRE) }
        binding.chipTheme.setOnClickListener { selectCategory(Category.THEME) }
        binding.chipLanguage.setOnClickListener { selectCategory(Category.LANGUAGE) }
        binding.chipCountry.setOnClickListener { selectCategory(Category.COUNTRY) }
        binding.chipReleaseYear.setOnClickListener { selectCategory(Category.RELEASE_YEAR) }
        binding.chipRating.setOnClickListener { selectCategory(Category.RATING) }
        binding.chipYear.setOnClickListener { selectCategory(Category.YEAR) }
        binding.chipDate.isVisible = (enabledCategories?.contains(Category.DATE) ?: true) && options.dateOptions.isNotEmpty()
        binding.chipDate.setOnClickListener { selectCategory(Category.DATE) }
        binding.chipProductionHouse.isVisible = (enabledCategories?.contains(Category.PRODUCTION_HOUSE) ?: true) && options.productionHouses.isNotEmpty()
        binding.chipProductionHouse.setOnClickListener { selectCategory(Category.PRODUCTION_HOUSE) }
        binding.chipSort.setOnClickListener { selectCategory(Category.SORT) }
        binding.chipDuration.setOnClickListener { selectCategory(Category.DURATION) }
        binding.chipSort.isVisible =
            (enabledCategories?.contains(Category.SORT) ?: false) && options.sortOptions.isNotEmpty()
        binding.chipDuration.isVisible =
            (enabledCategories?.contains(Category.DURATION) ?: false) && options.durationOptions.isNotEmpty()
    }

    private fun selectCategory(category: Category) {
        if (enabledCategories != null && category !in enabledCategories) return
        activeCategory = category
        when (category) {
            Category.GENRE -> binding.chipGenre.isChecked = true
            Category.THEME -> binding.chipTheme.isChecked = true
            Category.LANGUAGE -> binding.chipLanguage.isChecked = true
            Category.COUNTRY -> binding.chipCountry.isChecked = true
            Category.RELEASE_YEAR -> binding.chipReleaseYear.isChecked = true
            Category.RATING -> binding.chipRating.isChecked = true
            Category.YEAR -> binding.chipYear.isChecked = true
            Category.DATE -> binding.chipDate.isChecked = true
            Category.PRODUCTION_HOUSE -> binding.chipProductionHouse.isChecked = true
            Category.SORT -> binding.chipSort.isChecked = true
            Category.DURATION -> binding.chipDuration.isChecked = true
        }
        binding.etSearch.text?.clear()
        binding.etSearch.clearFocus()
        fullList = optionsFor(category)
        filteredList = fullList
        (binding.rvOptions.adapter as? FilterOptionAdapter)?.notifyDataSetChanged()
        binding.rvOptions.scrollToPosition(0)

        // The rating category can use the star-mode panel instead of a plain list.
        val ratingPanel = category == Category.RATING && ratingModesEnabled
        binding.layoutRatingPanel.isVisible = ratingPanel
        binding.searchLayout.isVisible = !ratingPanel
        binding.rvOptions.isVisible = !ratingPanel
    }

    private fun optionsFor(category: Category): List<String> = when (category) {
        Category.GENRE -> options.genres
        Category.THEME -> options.themes
        Category.LANGUAGE -> options.languages
        Category.COUNTRY -> options.countries
        Category.RELEASE_YEAR -> RELEASE_YEAR_OPTIONS
        Category.RATING -> options.ratingOptions
        Category.YEAR -> options.years
        Category.DATE -> options.dateOptions
        Category.PRODUCTION_HOUSE -> options.productionHouses
        Category.SORT -> options.sortOptions
        Category.DURATION -> options.durationOptions
    }

    private fun valueFor(category: Category): String? = when (category) {
        Category.GENRE -> selection.genre
        Category.THEME -> selection.theme
        Category.LANGUAGE -> selection.language
        Category.COUNTRY -> selection.country
        Category.RELEASE_YEAR -> selection.releaseYearChoice
        Category.RATING -> selection.ratingChoice
        Category.YEAR -> selection.year?.toString()
        Category.DATE -> selection.dateChoice
        Category.PRODUCTION_HOUSE -> selection.productionHouse
        Category.SORT -> selection.sortChoice
        Category.DURATION -> selection.durationChoice
    }

    private fun setupSearch() {
        binding.etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val query = s?.toString()?.trim()?.lowercase() ?: ""
                filteredList = if (query.isEmpty()) {
                    fullList
                } else {
                    fullList.filter { it.lowercase().contains(query) }
                }
                (binding.rvOptions.adapter as? FilterOptionAdapter)?.notifyDataSetChanged()
            }
        })
    }

    private fun setupList() {
        binding.rvOptions.layoutManager = LinearLayoutManager(context)
        binding.rvOptions.adapter = FilterOptionAdapter()
    }

    private fun setupActions() {
        binding.btnClose.setOnClickListener { androidDialog.dismiss() }
        binding.btnClear.setOnClickListener {
            selection = FilterSheetResult()
            syncRatingPanelFromSelection()
            (binding.rvOptions.adapter as? FilterOptionAdapter)?.notifyDataSetChanged()
        }
        binding.btnApply.setOnClickListener {
            if (!isRatingSelectionValid()) return@setOnClickListener
            onApply(selection)
            androidDialog.dismiss()
        }
    }

    /**
     * Wires the rating mode chips and the reused [StarRatingView] star pickers.
     * Only runs for callers that pass [FilterSheetOptions.ratingModeOptions];
     * every other screen keeps the plain rating option list.
     */
    private fun setupRatingPanel() {
        if (!ratingModesEnabled) return

        val inter = androidx.core.content.res.ResourcesCompat
            .getFont(context, R.font.font_family_inter)
        listOf(binding.chipRatingAny, binding.chipRatingRated, binding.chipRatingRange)
            .forEach { it.typeface = inter }

        binding.chipGroupRatingMode.setOnCheckedStateChangeListener { _, checkedIds ->
            if (syncingRatingUi) return@setOnCheckedStateChangeListener
            selection = selection.copy(
                ratingMode = when (checkedIds.firstOrNull()) {
                    R.id.chip_rating_rated -> RATING_MODE_RATED
                    R.id.chip_rating_range -> RATING_MODE_RANGE
                    else -> RATING_MODE_ANY
                }
            )
            updateRatingPanelVisibility()
            updateApplyState()
        }

        val activeColor = ContextCompat.getColor(context, R.color.star_rating)
        val emptyColor = ContextCompat.getColor(context, R.color.star_rating_empty)
        listOf(binding.starRatingExact, binding.starRatingMin, binding.starRatingMax)
            .forEach { stars ->
                // 1.5x the previous 30dp so the picker is easy to read, still fits small screens.
                stars.starSizeDp = 45f
                stars.starGapDp = 2f
                stars.setColors(activeColor, emptyColor)
            }

        binding.starRatingExact.setEditable(true) { newRating ->
            selection = selection.copy(ratingExact = newRating.takeIf { it > 0f })
            updateRatingPanelValues()
            updateApplyState()
        }

        binding.starRatingMin.setEditable(true) { newRating ->
            val min = newRating.takeIf { it > 0f }
            val currentMax = selection.ratingRangeMax
            // Never keep an inverted range: lift the maximum to the new minimum.
            val max = if (min != null && currentMax != null && min > currentMax) min else currentMax
            selection = selection.copy(ratingRangeMin = min, ratingRangeMax = max)
            syncRangeStars()
            updateRatingPanelValues()
            updateApplyState()
        }

        binding.starRatingMax.setEditable(true) { newRating ->
            val max = newRating.takeIf { it > 0f }
            val currentMin = selection.ratingRangeMin
            // Never keep an inverted range: drop the minimum to the new maximum.
            val min = if (max != null && currentMin != null && max < currentMin) max else currentMin
            selection = selection.copy(ratingRangeMin = min, ratingRangeMax = max)
            syncRangeStars()
            updateRatingPanelValues()
            updateApplyState()
        }

        updateRatingPanelVisibility()
        updateApplyState()
    }

    /** Pushes the current selection into the mode chips and star indicators. */
    private fun syncRatingPanelFromSelection() {
        if (!ratingModesEnabled) return

        syncingRatingUi = true
        when (selection.ratingMode) {
            RATING_MODE_RATED -> binding.chipRatingRated.isChecked = true
            RATING_MODE_RANGE -> binding.chipRatingRange.isChecked = true
            else -> binding.chipRatingAny.isChecked = true
        }
        syncingRatingUi = false

        binding.starRatingExact.rating = selection.ratingExact ?: 0f
        syncRangeStars()
        updateRatingPanelVisibility()
        updateApplyState()
    }

    private fun syncRangeStars() {
        binding.starRatingMin.rating = selection.ratingRangeMin ?: 0f
        binding.starRatingMax.rating = selection.ratingRangeMax ?: 0f
    }

    /** Shows only the star rows the active mode needs. */
    private fun updateRatingPanelVisibility() {
        if (!ratingModesEnabled) return
        val mode = selection.ratingMode
        binding.layoutRatingExact.isVisible = mode == RATING_MODE_RATED
        binding.layoutRatingRange.isVisible = mode == RATING_MODE_RANGE
        updateRatingPanelValues()
    }

    private fun updateRatingPanelValues() {
        binding.tvRatingExactValue.text = formatStars(selection.ratingExact)
        binding.tvRatingMinValue.text = formatStars(selection.ratingRangeMin)
        binding.tvRatingMaxValue.text = formatStars(selection.ratingRangeMax)
    }

    /** Same one-decimal format the app uses for ratings everywhere else. */
    private fun formatStars(value: Float?): String =
        if (value == null || value <= 0f) "" else String.format(java.util.Locale.US, "%.1f", value)

    /** Rated / Rated in range need their star values before Apply can run. */
    private fun isRatingSelectionValid(): Boolean {
        if (!ratingModesEnabled) return true
        return when (selection.ratingMode) {
            RATING_MODE_RATED -> selection.ratingExact != null
            RATING_MODE_RANGE ->
                selection.ratingRangeMin != null && selection.ratingRangeMax != null
            else -> true
        }
    }

    private fun updateApplyState() {
        binding.btnApply.isEnabled = isRatingSelectionValid()
    }

    private fun setValueFor(category: Category, value: String?) {
        selection = when (category) {
            Category.GENRE -> selection.copy(genre = value)
            Category.THEME -> selection.copy(theme = value)
            Category.LANGUAGE -> selection.copy(language = value)
            Category.COUNTRY -> selection.copy(country = value)
            Category.RELEASE_YEAR -> selection.copy(releaseYearChoice = value)
            Category.RATING -> selection.copy(ratingChoice = value)
            Category.YEAR -> selection.copy(year = value?.toIntOrNull())
            Category.DATE -> selection.copy(dateChoice = value)
            Category.PRODUCTION_HOUSE -> selection.copy(productionHouse = value)
            Category.SORT -> selection.copy(sortChoice = value)
            Category.DURATION -> selection.copy(durationChoice = value)
        }
    }

    private inner class FilterOptionAdapter :
        RecyclerView.Adapter<FilterOptionAdapter.ViewHolder>() {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_filter_option, parent, false)
            return ViewHolder(view)
        }

        override fun getItemCount(): Int = filteredList.size

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val value = filteredList[position]
            val selected = value == valueFor(activeCategory)
            holder.binding.tvOption.text = value
            holder.binding.tvOption.setTextColor(
                holder.itemView.context.getColor(
                    if (selected) com.komputerkit.moview.R.color.accent_blue
                    else com.komputerkit.moview.R.color.text_primary
                )
            )
            holder.binding.ivCheck.visibility =
                if (selected) View.VISIBLE else View.INVISIBLE
            holder.itemView.setOnClickListener {
                val next = if (selected) null else value
                setValueFor(activeCategory, next)
                notifyDataSetChanged()
            }
        }

        inner class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
            val binding = com.komputerkit.moview.databinding.ItemFilterOptionBinding.bind(itemView)
        }
    }
}