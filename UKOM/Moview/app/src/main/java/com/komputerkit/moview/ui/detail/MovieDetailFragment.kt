package com.komputerkit.moview.ui.detail

import android.graphics.Color
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.text.style.ForegroundColorSpan
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.MotionEvent
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.core.view.ViewCompat
import androidx.core.view.doOnLayout
import androidx.core.view.doOnPreDraw
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import com.bumptech.glide.Glide
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.komputerkit.moview.util.AgeRating
import com.komputerkit.moview.util.SkeletonLoader
import com.komputerkit.moview.util.postponeEnterUntilLaidOut
import com.komputerkit.moview.util.runAfterEnterTransition
import com.komputerkit.moview.util.loadPoster
import com.komputerkit.moview.util.loadBackdrop
import com.komputerkit.moview.R
import com.komputerkit.moview.util.showSnackbar
import com.komputerkit.moview.util.SnackbarType
import com.komputerkit.moview.data.model.Movie
import com.komputerkit.moview.databinding.FragmentMovieDetailBinding
import com.komputerkit.moview.ui.lists.FilmListViewModel
import com.komputerkit.moview.util.MovieActionsHelper
import com.komputerkit.moview.util.WindowInsetsHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MovieDetailFragment : Fragment() {

    private var _binding: FragmentMovieDetailBinding? = null
    private val binding get() = _binding!!
    
    private val viewModel: MovieDetailViewModel by viewModels()
    /** Counts the lists holding this film for the "LISTS" card. */
    private val listViewModel: FilmListViewModel by viewModels()
    private val args: MovieDetailFragmentArgs by navArgs()
    
    private lateinit var castAdapter: CastAdapter
    private lateinit var crewAdapter: CrewAdapter
    private lateinit var movieServiceAdapter: MovieServiceAdapter
    private lateinit var watchedByAdapter: MovieDetailUserPreviewAdapter
    private lateinit var wantToWatchAdapter: MovieDetailUserPreviewAdapter
    private var releaseAdapter: MovieReleaseAdapter? = null
    private var streamingPreviewAdapter: MovieServiceAdapter? = null
    private lateinit var relatedAdapter: com.komputerkit.moview.ui.detail.SimilarMovieAdapter
    private lateinit var similarAdapter: com.komputerkit.moview.ui.detail.SimilarMovieAdapter

    private var currentMovie: com.komputerkit.moview.data.model.Movie? = null
    private var isDescriptionExpanded = false
    private var selectedTabPosition = 0
    private var swipePager: com.komputerkit.moview.ui.common.SwipeTabPager? = null

    private companion object {
        const val KEY_DETAIL_TAB = "movie_detail_tab_position"
    }
    private var isCastCrewListView = false

    // Scroll-to-top khusus artwork_saved: dikonsumsi sekali pada emission movie berikutnya
    private var pendingScrollToTop = false
    // Pulihkan posisi scroll: hanya sekali per pembuatan view, setelah bind+layout pertama
    private var pendingScrollRestore = false
    private var skeletonDismissed = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentMovieDetailBinding.inflate(inflater, container, false)
        return binding.root
    }
    
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // Cast/Crew/Details/Rilis: restored by the tab post {} once data is bound.
        outState.putInt(KEY_DETAIL_TAB, selectedTabPosition)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        savedInstanceState?.getInt(KEY_DETAIL_TAB, 0)?.let { selectedTabPosition = it }
        super.onViewCreated(view, savedInstanceState)

        // Reset flag scroll untuk view baru ini (restore hanya sekali per view)
        pendingScrollToTop = false
        pendingScrollRestore = true

        setupImmersiveHeader()
        setupHeaderScrollBehavior()
        setupRecyclerViews()
        setupClickListeners()
        setupObservers()

        // Placeholder only for the first load; a recreated view (back-navigation)
        // already has the movie in the ViewModel. While loading, the scroll content
        // is GONE (not just covered) so no stale UI can show through the pulse.
        if (skeletonDismissed) {
            binding.skeletonContainer.visibility = View.GONE
        } else {
            SkeletonLoader.show(binding.skeletonContainer, binding.scrollView)
        }

        postponeEnterUntilLaidOut()

        // Load movie details after the slide finished — the network emit rebinds
        // ~8 adapters and would otherwise land in the middle of the animation.
        runAfterEnterTransition { viewModel.loadMovieDetails(args.movieId) }

        // Reload when returning from artwork change
        findNavController().currentBackStackEntry?.savedStateHandle
            ?.getLiveData("artwork_saved", false)
            ?.observe(viewLifecycleOwner) { saved ->
                if (saved) {
                    findNavController().currentBackStackEntry?.savedStateHandle?.set("artwork_saved", false)
                    // Jangan scrollTo langsung di sini — reload memicu emission movie,
                    // jadi tandai dulu; dikonsumsi sekali di observer movie
                    pendingScrollToTop = true
                    pendingScrollRestore = false
                    viewModel.loadMovieDetails(args.movieId)
                }
            }
    }
    
    private fun setupRecyclerViews() {
        // Cast - with click handler to navigate to crew detail
        castAdapter = CastAdapter { castMember ->
            val action = MovieDetailFragmentDirections.actionMovieDetailToCrewDetail(castMember.id)
            findNavController().navigate(action)
        }
        binding.rvCast.apply {
            adapter = castAdapter
            layoutManager = LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        }

        watchedByAdapter = MovieDetailUserPreviewAdapter(
            showStars = true,
            onItemClick = { item ->
                if ((item.reviewId ?: 0) > 0) {
                    val action = MovieDetailFragmentDirections
                        .actionMovieDetailToReviewDetail(item.reviewId ?: 0, false)
                    findNavController().navigate(action)
                } else {
                    val action = MovieDetailFragmentDirections.actionMovieDetailToProfile(item.userId)
                    findNavController().navigate(action)
                }
            },
            onBadgeClick = {
                val action = MovieDetailFragmentDirections
                    .actionMovieDetailToWatchedUsers(
                        args.movieId,
                        currentMovie?.title ?: "Movie",
                        "friends",
                        "watched_by"
                    )
                findNavController().navigate(action)
            }
        )

        binding.rvWatchedByPreview.apply {
            adapter = watchedByAdapter
            layoutManager = LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        }

        wantToWatchAdapter = MovieDetailUserPreviewAdapter(
            showStars = false,
            onItemClick = { item ->
                val action = MovieDetailFragmentDirections.actionMovieDetailToProfile(item.userId)
                findNavController().navigate(action)
            },
            onBadgeClick = {
                val action = MovieDetailFragmentDirections
                    .actionMovieDetailToWatchedUsers(
                        args.movieId,
                        currentMovie?.title ?: "Movie",
                        "friends",
                        "want_to_watch"
                    )
                findNavController().navigate(action)
            }
        )

        binding.rvWantToWatchPreview.apply {
            adapter = wantToWatchAdapter
            layoutManager = LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        }

        relatedAdapter = com.komputerkit.moview.ui.detail.SimilarMovieAdapter(
            onMovieClick = { movie ->
                val action = MovieDetailFragmentDirections.actionMovieDetailSelf(movie.id)
                findNavController().navigate(action)
            },
            onLongPressGoToFilm = { movie ->
                val action = MovieDetailFragmentDirections.actionMovieDetailSelf(movie.id)
                findNavController().navigate(action)
            }
        )
        binding.rvRelated.apply {
            adapter = relatedAdapter
            layoutManager = LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        }

        similarAdapter = com.komputerkit.moview.ui.detail.SimilarMovieAdapter(
            onMovieClick = { movie ->
                val action = MovieDetailFragmentDirections.actionMovieDetailSelf(movie.id)
                findNavController().navigate(action)
            },
            onLongPressGoToFilm = { movie ->
                val action = MovieDetailFragmentDirections.actionMovieDetailSelf(movie.id)
                findNavController().navigate(action)
            }
        )
        binding.rvSimilar.apply {
            adapter = similarAdapter
            layoutManager = LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        }
    }
    
    private fun setupObservers() {
        // First load finished (success or failure): never leave the skeleton up.
        viewModel.isLoading.observe(viewLifecycleOwner) { loading ->
            if (loading == false && !skeletonDismissed) {
                skeletonDismissed = true
                SkeletonLoader.hide(binding.skeletonContainer, binding.scrollView)
            }
        }

        // Re-filter streaming preview once country detection arrives
        viewModel.geoCountry.observe(viewLifecycleOwner) {
            viewModel.movie.value?.let { movie -> updateWhereToWatch(movie) }
        }

        viewModel.movie.observe(viewLifecycleOwner) { movie ->
            currentMovie = movie
            if (!skeletonDismissed) {
                skeletonDismissed = true
                SkeletonLoader.hide(binding.skeletonContainer, binding.scrollView)
            }

            binding.tvTitle.text = movie.title ?: "Unknown Title"
            binding.tvHeaderTitle.text = movie.title ?: "Unknown Title"

            val originalTitle = movie.originalTitle
            if (!originalTitle.isNullOrBlank() && originalTitle != movie.title) {
                binding.tvOriginalTitle.text = originalTitle
                binding.tvOriginalTitle.visibility = View.VISIBLE
            } else {
                binding.tvOriginalTitle.visibility = View.GONE
            }

            binding.tvYear.text = movie.releaseYear?.toString() ?: "-"
            val hasDuration = !movie.duration.isNullOrBlank()
            if (hasDuration) {
                binding.tvDuration.visibility = View.VISIBLE
                binding.tvSepDuration1.visibility = View.VISIBLE
                binding.tvSepDuration2.visibility = View.VISIBLE
                binding.tvDuration.text = movie.duration
            } else {
                // Tanpa durasi: tampilkan "2026 • R" (year + separator + rating)
                binding.tvDuration.visibility = View.GONE
                binding.tvSepDuration1.visibility = View.VISIBLE
                binding.tvSepDuration2.visibility = View.GONE
            }
            val pgText = AgeRating.display(movie.lsfRating, movie.pgRating) ?: "NR"
            binding.tvPgRating.text = pgText
            binding.tvGenre.text = movie.genre ?: "Unknown Genre"
            bindDirectors(movie)
            // Newlines / trailing spaces would push the "..." onto a line of its
            // own; one collapsed paragraph lets ellipsize=end cut the last line.
            binding.tvDescription.text = (movie.description ?: "No description available.")
                .replace(WHITESPACE_RUN, " ")
                .trim()
                .replace(TRAILING_ELLIPSIS, "")
            isDescriptionExpanded = false
            binding.tvDescription.maxLines = SYNOPSIS_COLLAPSED_LINES
            binding.btnReadMore.text = "Read more"
            // Measure on the next pre-draw, when the TextView already has its
            // final width (a plain post{} could still see width 0 inside the
            // NestedScrollView and silently skip the button).
            scheduleReadMoreCheck()
            binding.tvWatchedCount.text = movie.watchedCount ?: "0"
            binding.tvReviewCount.text = movie.reviewCount ?: "0"
            binding.tvAverageRating.text = String.format("%.1f", movie.averageRating ?: 0.0)
            // User rating label: tampilkan "Your rating: X.X" kalau user sudah rating
            if (movie.userRating > 0f) {
                binding.tvRatingLabel.text = String.format("Your rating: %.1f", movie.userRating)
                binding.tvRatingLabel.visibility = View.VISIBLE
            } else {
                binding.tvRatingLabel.visibility = View.GONE
            }
            
            // Rating distribution (10 buckets 0.5-5.0, vertical chart)
            binding.ratingChart.setDistribution(movie.ratingDistribution)
            
            // Load images with optimization (caching, resizing, smooth transition)
            binding.ivPoster.loadPoster(movie.posterUrl, movie.title)
            if (movie.backdropUrl.isNullOrBlank()) {
                binding.frameBackdrop.visibility = View.GONE
                val infoParams = binding.layoutMovieInfo.layoutParams as android.widget.LinearLayout.LayoutParams
                infoParams.topMargin = 0
                binding.layoutMovieInfo.layoutParams = infoParams
                val titleParams = binding.layoutTitleInfo.layoutParams as android.widget.LinearLayout.LayoutParams
                titleParams.gravity = android.view.Gravity.TOP
                binding.layoutTitleInfo.layoutParams = titleParams
                applyEmptyBackdropHeader()
            } else {
                binding.frameBackdrop.visibility = View.VISIBLE
                val infoParams = binding.layoutMovieInfo.layoutParams as android.widget.LinearLayout.LayoutParams
                infoParams.topMargin = -resources.getDimensionPixelSize(com.komputerkit.moview.R.dimen.backdrop_overlap)
                binding.layoutMovieInfo.layoutParams = infoParams
                val titleParams = binding.layoutTitleInfo.layoutParams as android.widget.LinearLayout.LayoutParams
                titleParams.gravity = android.view.Gravity.BOTTOM
                binding.layoutTitleInfo.layoutParams = titleParams
                binding.ivBackdrop.loadBackdrop(movie.backdropUrl)
                resetHeaderForBackdrop()
            }
            
            // Show/hide trailer button based on trailer availability
            if (!movie.trailerUrl.isNullOrEmpty()) {
                binding.btnWatchTrailer.root.visibility = View.VISIBLE
                currentMovie = movie  // Store for trailer access
            } else {
                binding.btnWatchTrailer.root.visibility = View.GONE
            }
            
            // Setup long press on poster to show actions
            MovieActionsHelper.setupPosterLongClick(
                posterView = binding.ivPoster,
                movie = movie,
                lifecycleOwner = viewLifecycleOwner,
                isFromMovieDetail = true,
                onLogFilm = { m ->
                    val action = MovieDetailFragmentDirections.actionMovieDetailToLogFilm(m.id)
                    findNavController().navigate(action)
                },
                onChangePoster = { m ->
                    val action = MovieDetailFragmentDirections.actionMovieDetailToPosterBackdrop(m.id)
                    findNavController().navigate(action)
                }
            )
            
            // Cast
            castAdapter.submitList(movie.cast)
            
            // Crew
            android.util.Log.d("MovieDetail", "Crew data received: ${movie.crew.size} jobs")
            movie.crew.forEach { job ->
                android.util.Log.d("MovieDetail", "Job: ${job.job}, People: ${job.people.size}")
            }
            if (!::crewAdapter.isInitialized) {
                crewAdapter = CrewAdapter { crewPerson ->
                    // Navigate to crew detail
                    val action = MovieDetailFragmentDirections.actionMovieDetailToCrewDetail(crewPerson.id)
                    findNavController().navigate(action)
                }
            }
            // Always re-attach adapter and layout manager
            binding.rvCrew.apply {
                adapter = crewAdapter
                layoutManager = LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
            }
            crewAdapter.submitList(movie.crew)
            
            // Where to Watch - determine theatrical vs streaming
            updateWhereToWatch(movie)
            
            // Update Details tab with real data
            updateDetailsTab(movie)
            
            // Update Rilis tab with release dates
            updateRilisTab(movie)

            // Related Films — paling bawah setelah semua section, hide jika kosong
            if (movie.relatedMovies.isNotEmpty()) {
                if (!::relatedAdapter.isInitialized) {
                    relatedAdapter = com.komputerkit.moview.ui.detail.SimilarMovieAdapter(
                        onMovieClick = { m ->
                            val action = MovieDetailFragmentDirections.actionMovieDetailSelf(m.id)
                            findNavController().navigate(action)
                        },
                        onLongPressGoToFilm = { m ->
                            val action = MovieDetailFragmentDirections.actionMovieDetailSelf(m.id)
                            findNavController().navigate(action)
                        }
                    )
                    binding.rvRelated.apply {
                        adapter = relatedAdapter
                        layoutManager = LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
                    }
                }
                relatedAdapter.submitList(movie.relatedMovies)
                binding.layoutRelated.visibility = View.VISIBLE
            } else {
                binding.layoutRelated.visibility = View.GONE
            }

            // Similar Films — paling bawah setelah Related, hide jika kosong
            if (movie.similarMovies.isNotEmpty()) {
                if (!::similarAdapter.isInitialized) {
                    similarAdapter = com.komputerkit.moview.ui.detail.SimilarMovieAdapter(
                        onMovieClick = { m ->
                            val action = MovieDetailFragmentDirections.actionMovieDetailSelf(m.id)
                            findNavController().navigate(action)
                        },
                        onLongPressGoToFilm = { m ->
                            val action = MovieDetailFragmentDirections.actionMovieDetailSelf(m.id)
                            findNavController().navigate(action)
                        }
                    )
                    binding.rvSimilar.apply {
                        adapter = similarAdapter
                        layoutManager = LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
                    }
                }
                similarAdapter.submitList(movie.similarMovies)
                binding.layoutSimilar.visibility = View.VISIBLE
            } else {
                binding.layoutSimilar.visibility = View.GONE
            }
            
            // Restore selected tab after data is loaded
            binding.tabLayout.post {
                if (_binding != null) {
                    binding.tabLayout.getTabAt(selectedTabPosition)?.select()
                }
            }

            // Scroll handling — hanya dijalankan setelah konten selesai di-bind:
            // 1) pendingScrollToTop : scroll-to-top khusus artwork_saved, konsumsi sekali
            // 2) pendingScrollRestore: pulihkan posisi tersimpan, sekali per view baru
            if (pendingScrollToTop) {
                pendingScrollToTop = false
                pendingScrollRestore = false
                binding.scrollView.post {
                    if (_binding != null) {
                        binding.scrollView.scrollTo(0, 0)
                    }
                }
            } else if (pendingScrollRestore) {
                val target = viewModel.savedScrollY
                if (target > 0) {
                    binding.scrollView.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
                        override fun onLayoutChange(
                            v: View, left: Int, top: Int, right: Int, bottom: Int,
                            oldLeft: Int, oldTop: Int, oldRight: Int, oldBottom: Int
                        ) {
                            v.removeOnLayoutChangeListener(this)
                            if (_binding != null && pendingScrollRestore) {
                                pendingScrollRestore = false
                                binding.scrollView.scrollTo(0, target)
                            }
                        }
                    })
                    binding.scrollView.requestLayout()
                } else {
                    pendingScrollRestore = false
                }
            }
        }

        viewModel.watchedByPreview.observe(viewLifecycleOwner) { users ->
            watchedByAdapter.submitList(users)
            binding.layoutWatchedBySection.visibility = if (users.isEmpty()) View.GONE else View.VISIBLE
        }

        viewModel.wantToWatchPreview.observe(viewLifecycleOwner) { users ->
            wantToWatchAdapter.submitList(users)
            binding.layoutWantToWatchSection.visibility = if (users.isEmpty()) View.GONE else View.VISIBLE
        }
    }
    
    private fun updateDetailsTab(movie: com.komputerkit.moview.data.model.Movie) {
        android.util.Log.d("MovieDetail", "Production companies: ${movie.productionCompanies}")
        android.util.Log.d("MovieDetail", "Production countries: ${movie.productionCountries}")
        android.util.Log.d("MovieDetail", "Spoken languages: ${movie.spokenLanguages}")
        
        // Production Companies - show all
        val productionChipGroup = binding.chipGroupProductionHouses
        productionChipGroup.removeAllViews()
        if (movie.productionCompanies.isNotEmpty()) {
            movie.productionCompanies.forEach { company ->
                val chip = com.google.android.material.chip.Chip(requireContext())
                chip.text = company
                chip.typeface = ResourcesCompat.getFont(requireContext(), com.komputerkit.moview.R.font.font_family_inter)
                chip.setTextColor(resources.getColor(com.komputerkit.moview.R.color.white, null))
                chip.chipBackgroundColor = android.content.res.ColorStateList.valueOf(
                    resources.getColor(com.komputerkit.moview.R.color.dark_card, null)
                )
                chip.chipStrokeWidth = 0f
                chip.setOnClickListener {
                    navigateToFilmList("production_house", company, company)
                }
                productionChipGroup.addView(chip)
            }
            binding.layoutProductionHouse.visibility = View.VISIBLE
        } else {
            binding.layoutProductionHouse.visibility = View.GONE
        }
        
        // Countries - show all
        val countriesChipGroup = binding.chipGroupCountries
        countriesChipGroup.removeAllViews()
        if (movie.productionCountries.isNotEmpty()) {
            movie.productionCountries.forEach { country ->
                val chip = com.google.android.material.chip.Chip(requireContext())
                chip.text = country
                chip.typeface = ResourcesCompat.getFont(requireContext(), com.komputerkit.moview.R.font.font_family_inter)
                chip.setTextColor(resources.getColor(com.komputerkit.moview.R.color.white, null))
                chip.chipBackgroundColor = android.content.res.ColorStateList.valueOf(
                    resources.getColor(com.komputerkit.moview.R.color.dark_card, null)
                )
                chip.chipStrokeWidth = 0f
                chip.setOnClickListener {
                    navigateToFilmList("country", country, country)
                }
                countriesChipGroup.addView(chip)
            }
            binding.layoutCountry.visibility = View.VISIBLE
        } else {
            binding.layoutCountry.visibility = View.GONE
        }
        
        // Languages - show all spoken languages
        val languagesChipGroup = binding.chipGroupLanguages
        languagesChipGroup.removeAllViews()
        if (movie.spokenLanguages.isNotEmpty()) {
            movie.spokenLanguages.forEach { language ->
                val chip = com.google.android.material.chip.Chip(requireContext())
                chip.text = language
                chip.typeface = ResourcesCompat.getFont(requireContext(), com.komputerkit.moview.R.font.font_family_inter)
                chip.setTextColor(resources.getColor(com.komputerkit.moview.R.color.white, null))
                chip.chipBackgroundColor = android.content.res.ColorStateList.valueOf(
                    resources.getColor(com.komputerkit.moview.R.color.dark_card, null)
                )
                chip.chipStrokeWidth = 0f
                chip.setOnClickListener {
                    navigateToFilmList("language", language, language)
                }
                languagesChipGroup.addView(chip)
            }
            binding.layoutLanguage.visibility = View.VISIBLE
        } else {
            binding.layoutLanguage.visibility = View.GONE
        }
        
        // Genres - clear existing and add from movie
        val chipGroup = binding.chipGroupGenres
        chipGroup.removeAllViews()
        
        movie.genre?.split(", ")?.forEach { genre ->
            val chip = com.google.android.material.chip.Chip(requireContext())
            chip.text = genre
            chip.typeface = ResourcesCompat.getFont(requireContext(), com.komputerkit.moview.R.font.font_family_inter)
            chip.setTextColor(resources.getColor(com.komputerkit.moview.R.color.white, null))
            chip.chipBackgroundColor = android.content.res.ColorStateList.valueOf(
                resources.getColor(com.komputerkit.moview.R.color.dark_card, null)
            )
            chip.chipStrokeWidth = 0f
            chip.setOnClickListener {
                navigateToFilmList("genre", genre, genre)
            }
            chipGroup.addView(chip)
        }

        // Themes - show all
        val themesChipGroup = binding.chipGroupThemes
        themesChipGroup.removeAllViews()
        if (movie.themes.isNotEmpty()) {
            movie.themes.forEach { theme ->
                val chip = com.google.android.material.chip.Chip(requireContext())
                chip.text = theme
                chip.typeface = ResourcesCompat.getFont(requireContext(), com.komputerkit.moview.R.font.font_family_inter)
                chip.setTextColor(resources.getColor(com.komputerkit.moview.R.color.white, null))
                chip.chipBackgroundColor = android.content.res.ColorStateList.valueOf(
                    resources.getColor(com.komputerkit.moview.R.color.dark_card, null)
                )
                chip.chipStrokeWidth = 0f
                chip.setOnClickListener {
                    navigateToFilmList("theme", theme, theme)
                }
                themesChipGroup.addView(chip)
            }
            binding.layoutTheme.visibility = View.VISIBLE
        } else {
            binding.layoutTheme.visibility = View.GONE
        }
    }
    
    private fun updateWhereToWatch(movie: com.komputerkit.moview.data.model.Movie) {
        val hasTheatrical = movie.theatricalServices.isNotEmpty()
        val previewServices = com.komputerkit.moview.util.StreamingAvailabilityUtils
            .filterForPreview(movie.streamingServices, viewModel.geoCountry.value)
        val hasStreaming = previewServices.isNotEmpty()

        if (hasTheatrical) {
            // Determine if upcoming or now showing
            val now = java.util.Date()
            val hasUpcoming = movie.theatricalServices.any { service ->
                service.is_coming_soon || service.release_date?.let { dateString ->
                    try {
                        val parser = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
                        val releaseDate = parser.parse(dateString)
                        releaseDate?.after(now) == true
                    } catch (e: Exception) {
                        false
                    }
                } ?: false
            }

            binding.tvWhereToWatchTitle.text = if (hasUpcoming) {
                "Upcoming in Theaters"
            } else {
                "Now Showing in Theaters"
            }

            // Initialize adapter if needed
            if (!::movieServiceAdapter.isInitialized) {
                movieServiceAdapter = MovieServiceAdapter()
            }
            // Always re-attach adapter and layout manager
            binding.rvStreaming.apply {
                adapter = movieServiceAdapter
                layoutManager = LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
            }

            movieServiceAdapter.submitTheatricalServices(movie.theatricalServices)
            binding.tvWhereToWatchTitle.visibility = View.VISIBLE
            binding.rvStreaming.visibility = View.VISIBLE
        } else {
            binding.tvWhereToWatchTitle.visibility = View.GONE
            binding.rvStreaming.visibility = View.GONE
        }

        if (hasStreaming) {
            val adapter = streamingPreviewAdapter ?: MovieServiceAdapter().also { streamingPreviewAdapter = it }
            adapter.geoCountry = viewModel.geoCountry.value
            binding.rvStreamingPreview.apply {
                this.adapter = adapter
                layoutManager = LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
            }
            adapter.submitStreamingServices(previewServices)
            binding.layoutStreamingSection.visibility = View.VISIBLE
        } else {
            binding.layoutStreamingSection.visibility = View.GONE
        }

        binding.layoutWhereToWatch.visibility =
            if (hasTheatrical || hasStreaming) View.VISIBLE else View.GONE
    }
    
    private fun setupClickListeners() {
        binding.btnBack.setOnClickListener {
            findNavController().navigateUp()
        }
        
        binding.btnWatchTrailer.root.setOnClickListener {
            openTrailer()
        }
        
        // Click on year to navigate to film list filtered by year
        binding.tvYear.setOnClickListener {
            currentMovie?.let { movie ->
                val action = MovieDetailFragmentDirections.actionMovieDetailToFilmList(
                    categoryType = "year",
                    categoryValue = movie.releaseYear.toString(),
                    categoryName = movie.releaseYear.toString()
                )
                findNavController().navigate(action)
            }
        }
        
        binding.btnReadMore.setOnClickListener {
            if (isDescriptionExpanded) {
                binding.tvDescription.maxLines = SYNOPSIS_COLLAPSED_LINES
                binding.btnReadMore.text = "Read more"
            } else {
                binding.tvDescription.maxLines = Int.MAX_VALUE
                binding.btnReadMore.text = "Show less"
            }
            isDescriptionExpanded = !isDescriptionExpanded
        }

        // Re-evaluate when the width changes (rotation, split-screen); the
        // first-load case is handled by scheduleReadMoreCheck() after binding.
        binding.tvDescription.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left != oldRight - oldLeft) updateReadMoreVisibility()
        }
        
        val navigateToReviews: () -> Unit = {
            viewModel.movie.value?.let { movie ->
                val action = MovieDetailFragmentDirections
                    .actionMovieDetailToReviewsList(movie.id, movie.title ?: "Movie")
                findNavController().navigate(action)
            }
        }

        val navigateToWatchedUsers: () -> Unit = {
            viewModel.movie.value?.let { movie ->
                val action = MovieDetailFragmentDirections
                    .actionMovieDetailToWatchedUsers(movie.id, movie.title ?: "Movie")
                findNavController().navigate(action)
            }
        }

        binding.btnSeeAllReviews.setOnClickListener { navigateToReviews() }
        binding.cardReviews.setOnClickListener { navigateToReviews() }
        binding.cardWatched.setOnClickListener { navigateToWatchedUsers() }
        binding.cardLists.setOnClickListener {
            val movie = viewModel.movie.value ?: return@setOnClickListener
            findNavController().navigate(
                R.id.action_movieDetail_to_movieLists,
                Bundle().apply { putInt("movieId", movie.id) }
            )
        }

        // Card counter: public lists that contain this film.
        listViewModel.movieListCount.observe(viewLifecycleOwner) { count ->
            binding.tvListCount.text = (count ?: 0).toString()
        }
        viewModel.movie.observe(viewLifecycleOwner) { movie ->
            movie?.let { listViewModel.loadMovieListCount(it.id) }
        }
        
        binding.btnOpenActions.setOnClickListener {
            showMovieActionsBottomSheet()
        }

        binding.btnStreamingDetail.setOnClickListener {
            val movie = viewModel.movie.value ?: return@setOnClickListener
            val action = MovieDetailFragmentDirections.actionMovieDetailToStreamingAvailability(movie.id)
            findNavController().navigate(action)
        }

        binding.btnWatchedByMore.setOnClickListener {
            val action = MovieDetailFragmentDirections
                .actionMovieDetailToWatchedUsers(
                    args.movieId,
                    currentMovie?.title ?: "Movie",
                    "friends",
                    "watched_by"
                )
            findNavController().navigate(action)
        }

        binding.btnWantToWatchMore.setOnClickListener {
            val action = MovieDetailFragmentDirections
                .actionMovieDetailToWatchedUsers(
                    args.movieId,
                    currentMovie?.title ?: "Movie",
                    "friends",
                    "want_to_watch"
                )
            findNavController().navigate(action)
        }
        
        // Tap poster to show full poster dialog
        binding.ivPoster.setOnClickListener {
            currentMovie?.let { movie ->
                MovieActionsHelper.showFullPosterDialog(requireContext(), movie)
            }
        }
        
        // Tab switching
        binding.tabLayout.addOnTabSelectedListener(object : com.google.android.material.tabs.TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: com.google.android.material.tabs.TabLayout.Tab?) {
                selectedTabPosition = tab?.position ?: 0
                when (tab?.position) {
                    0 -> showCastTab()
                    1 -> showCrewTab()
                    2 -> showDetailsTab()
                    3 -> showRilisTab()
                }
            }
            override fun onTabUnselected(tab: com.google.android.material.tabs.TabLayout.Tab?) {}
            override fun onTabReselected(tab: com.google.android.material.tabs.TabLayout.Tab?) {}
        })

        // Toggle cast/crew view mode
        binding.btnToggleView.setOnClickListener {
            isCastCrewListView = !isCastCrewListView
            binding.btnToggleView.setImageResource(if (isCastCrewListView) R.drawable.ic_grid else R.drawable.ic_list)
            val activeTab = binding.tabLayout.selectedTabPosition
            val rv = if (activeTab == 0) binding.rvCast else binding.rvCrew
            rv.animate().alpha(0f).setDuration(120L).withEndAction {
                if (activeTab == 0) showCastTab() else showCrewTab()
                rv.alpha = 0f
                rv.animate().alpha(1f).setDuration(150L).start()
            }.start()
        }

        // Show toggle on initial Cast tab
        binding.btnToggleView.visibility = View.VISIBLE

        setupTabSwipe()
    }

    // --- Swipe between Cast / Crew / Details / Rilis ---------------------------

    /**
     * Swipe across the four tabs with the shared [SwipeTabPager] component (the same
     * mechanism as Edit Profile): the visible section slides out while the target
     * slides in, the tab only flips once the snap finished, and the indicator line
     * follows the finger.
     */
    private fun setupTabSwipe() {
        swipePager = com.komputerkit.moview.ui.common.SwipeTabPager(
            context = requireContext(),
            tabLayout = binding.tabLayout,
            tabCount = { visibleTabCount() },
            currentIndex = { selectedTabPosition },
            pagesForTab = { position -> viewsForTab(position) },
            selectTab = { position ->
                binding.tabLayout.getTabAt(position.coerceIn(0, visibleTabCount() - 1))?.select()
            },
            isBlocked = { event ->
                com.komputerkit.moview.ui.common.SwipeTabPager
                    .isOverHorizontalScroller(binding.root, event)
            },
            onSettled = { applyTabVisibility(selectedTabPosition) }
        ).apply {
            // Grids first (events arrive before the rows see them), then the flat sections.
            attach(binding.rvCast, binding.rvCrew)
            attachTo(binding.tvCrewPlaceholder, binding.layoutDetails, binding.layoutRilis, binding.root)
        }
    }

    private fun visibleTabCount(): Int =
        if (binding.tabLayout.getTabAt(3)?.view?.visibility == View.VISIBLE) 4 else 3

    private fun viewsForTab(position: Int): List<View> = when (position) {
        1 -> listOfNotNull(
            binding.rvCrew.takeIf { currentMovie?.crew?.isNotEmpty() == true },
            binding.tvCrewPlaceholder.takeIf { currentMovie?.crew?.isNullOrEmpty() != false }
        )
        2 -> listOf(binding.layoutDetails)
        3 -> listOf(binding.layoutRilis)
        else -> listOf(binding.rvCast)
    }

    private fun applyTabVisibility(position: Int) {
        when (position) {
            1 -> showCrewTab()
            2 -> showDetailsTab()
            3 -> showRilisTab()
            else -> showCastTab()
        }
    }
    
    private fun showCastTab() {
        binding.rvCast.visibility = View.VISIBLE
        binding.rvCrew.visibility = View.GONE
        binding.tvCrewPlaceholder.visibility = View.GONE
        binding.layoutDetails.visibility = View.GONE
        binding.layoutRilis.visibility = View.GONE
        binding.btnToggleView.visibility = View.VISIBLE
        updateCastLayoutManager()
    }
    
    private fun showCrewTab() {
        binding.rvCast.visibility = View.GONE
        binding.layoutDetails.visibility = View.GONE
        binding.layoutRilis.visibility = View.GONE
        binding.btnToggleView.visibility = View.VISIBLE
        
        currentMovie?.let { movie ->
            if (movie.crew.isNotEmpty()) {
                binding.rvCrew.visibility = View.VISIBLE
                binding.tvCrewPlaceholder.visibility = View.GONE
            } else {
                binding.rvCrew.visibility = View.GONE
                binding.tvCrewPlaceholder.visibility = View.VISIBLE
            }
        } ?: run {
            binding.rvCrew.visibility = View.GONE
            binding.tvCrewPlaceholder.visibility = View.VISIBLE
        }
        updateCrewLayoutManager()
    }
    
    private fun updateCastLayoutManager() {
        if (isCastCrewListView) {
            binding.rvCast.layoutManager = LinearLayoutManager(requireContext(), LinearLayoutManager.VERTICAL, false)
        } else {
            binding.rvCast.layoutManager = LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        }
        castAdapter.isListView = isCastCrewListView
    }
    
    private fun updateCrewLayoutManager() {
        if (isCastCrewListView) {
            binding.rvCrew.layoutManager = LinearLayoutManager(requireContext(), LinearLayoutManager.VERTICAL, false)
        } else {
            binding.rvCrew.layoutManager = LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        }
        crewAdapter.isListView = isCastCrewListView
    }
    
    private fun showDetailsTab() {
        binding.rvCast.visibility = View.GONE
        binding.rvCrew.visibility = View.GONE
        binding.tvCrewPlaceholder.visibility = View.GONE
        binding.layoutDetails.visibility = View.VISIBLE
        binding.layoutRilis.visibility = View.GONE
        binding.btnToggleView.visibility = View.GONE
    }

    private fun showRilisTab() {
        binding.rvCast.visibility = View.GONE
        binding.rvCrew.visibility = View.GONE
        binding.tvCrewPlaceholder.visibility = View.GONE
        binding.layoutDetails.visibility = View.GONE
        binding.layoutRilis.visibility = View.VISIBLE
        binding.btnToggleView.visibility = View.GONE
    }
    
    private fun updateRilisTab(movie: com.komputerkit.moview.data.model.Movie) {
        val releases = movie.movieReleases
        val hasReleases = releases.isNotEmpty()

        // Hide the Rilis tab entirely when there is no release data
        binding.tabLayout.getTabAt(3)?.view?.visibility = if (hasReleases) View.VISIBLE else View.GONE

        if (!hasReleases) {
            // If the Rilis tab is no longer available, fall back to the current tab
            if (selectedTabPosition == 3) {
                binding.tabLayout.getTabAt(2)?.select()
            }
            return
        }

        // Build the grouped sections off the main thread so a film with a huge number
        // of releases (e.g. 100+ country rows) never janks the UI, then hand the grouped
        // sections to the adapter on the main thread.
        viewLifecycleOwner.lifecycleScope.launch {
            val sections = withContext(Dispatchers.Default) {
                buildReleaseSections(releases)
            }
            if (!isAdded) return@launch
            releaseAdapter = MovieReleaseAdapter(sections)
            binding.rvMovieReleases.adapter = releaseAdapter
            if (binding.rvMovieReleases.layoutManager == null) {
                binding.rvMovieReleases.layoutManager = LinearLayoutManager(requireContext())
            }
        }
    }

    /** Group releases into Premiere -> Theatrical -> Streaming sections sorted by date.
     *  Rows sharing a release date become one group card with the date on the first row. */
    private fun buildReleaseSections(
        releases: List<com.komputerkit.moview.data.model.MovieRelease>
    ): List<ReleaseSection> {
        val order = listOf(
            "premiere" to "Premiere",
            "theatrical" to "Theatrical",
            "streaming" to "Streaming",
        )
        return order.mapNotNull { (type, title) ->
            val rows = releases
                .filter { it.type == type }
                .sortedWith(
                    compareBy(
                        { it.releaseDate ?: "" },
                        { it.countryName ?: "" },
                        { it.name ?: "" }
                    )
                )
            if (rows.isEmpty()) return@mapNotNull null

            val groups = buildList {
                var i = 0
                while (i < rows.size) {
                    val date = rows[i].releaseDate
                    var j = i
                    while (j + 1 < rows.size && rows[j + 1].releaseDate == date) j++
                    add(ReleaseGroup(date, rows.subList(i, j + 1)))
                    i = j + 1
                }
            }
            ReleaseSection(title, groups)
        }
    }
    
    private fun navigateToFilmList(categoryType: String, categoryValue: String, categoryName: String) {
        val action = MovieDetailFragmentDirections
            .actionMovieDetailToFilmList(categoryType, categoryValue, categoryName)
        findNavController().navigate(action)
    }
    
    private fun showMovieActionsBottomSheet() {
        viewModel.movie.value?.let { movie ->
            Log.d("MovieDetailFragment", "Opening bottom sheet for movie: id=${movie.id}, title=${movie.title}")
            MovieActionsHelper.showMovieActionsBottomSheet(
                context = requireContext(),
                movie = movie,
                lifecycleOwner = viewLifecycleOwner,
                isFromMovieDetail = true, // Hide "Go to film" since we're already here
                onGoToFilm = null, // Not needed since we hide it
                onLogFilm = { m ->
                    val action = MovieDetailFragmentDirections.actionMovieDetailToLogFilm(m.id)
                    findNavController().navigate(action)
                },
                onChangePoster = { m ->
                    val action = MovieDetailFragmentDirections.actionMovieDetailToPosterBackdrop(m.id)
                    findNavController().navigate(action)
                },
                onRatingSaved = {
                    // Reload movie data after rating is saved
                    Log.d("MovieDetailFragment", "Rating saved, reloading movie data for id=${movie.id}")
                    viewModel.loadMovieDetails(movie.id)
                },
                onWatchedTap = { reviewId, isLog ->
                    val action = MovieDetailFragmentDirections.actionMovieDetailToReviewDetail(
                        reviewId = reviewId,
                        isLog = isLog
                    )
                    findNavController().navigate(action)
                }
            )
        }
    }
    
    private fun openTrailer() {
        val trailerUrl = currentMovie?.trailerUrl
        
        if (trailerUrl.isNullOrEmpty()) {
            showSnackbar("Trailer not available", SnackbarType.INFO)
            return
        }
        
        try {
            // Check if it's a YouTube URL
            val youtubeVideoId = extractYouTubeVideoId(trailerUrl)
            
            if (youtubeVideoId != null) {
                // Try to open in YouTube app first
                val appIntent = android.content.Intent(
                    android.content.Intent.ACTION_VIEW,
                    android.net.Uri.parse("vnd.youtube:$youtubeVideoId")
                )
                
                try {
                    startActivity(appIntent)
                } catch (e: android.content.ActivityNotFoundException) {
                    // If YouTube app not installed, open in browser
                    val webIntent = android.content.Intent(
                        android.content.Intent.ACTION_VIEW,
                        android.net.Uri.parse("https://www.youtube.com/watch?v=$youtubeVideoId")
                    )
                    startActivity(webIntent)
                }
            } else {
                // For non-YouTube URLs, open in browser
                val intent = android.content.Intent(
                    android.content.Intent.ACTION_VIEW,
                    android.net.Uri.parse(trailerUrl)
                )
                startActivity(intent)
            }
        } catch (e: Exception) {
            showSnackbar("Cannot open trailer: ${e.message}", SnackbarType.ERROR)
        }
    }
    
    private fun extractYouTubeVideoId(url: String): String? {
        // Handle different YouTube URL formats:
        // https://www.youtube.com/watch?v=VIDEO_ID
        // https://youtu.be/VIDEO_ID
        // https://www.youtube.com/embed/VIDEO_ID
        
        val patterns = listOf(
            "(?<=watch\\?v=)[^&]+".toRegex(),
            "(?<=youtu.be/)[^?]+".toRegex(),
            "(?<=embed/)[^?]+".toRegex()
        )
        
        patterns.forEach { pattern ->
            pattern.find(url)?.value?.let { return it }
        }
        
        return null
    }

    override fun onStop() {
        super.onStop()
        // Simpan posisi scroll agar dipulihkan saat view dibuat ulang (pola Home/Profile/Search)
        _binding?.let {
            viewModel.savedScrollY = it.scrollView.scrollY
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        swipePager?.detach()
        swipePager = null
        _binding = null
    }

    /** Shows every director comma-separated; each name links to its own person page. */
    private fun bindDirectors(movie: com.komputerkit.moview.data.model.Movie) {
        val names = movie.directorNames.ifEmpty {
            listOfNotNull(movie.director?.trim()?.takeIf { it.isNotEmpty() })
        }
        val ids = when {
            movie.directorNames.isNotEmpty() && movie.directorIds.size == movie.directorNames.size ->
                movie.directorIds
            else -> listOfNotNull(movie.directorId)
        }
        if (names.isEmpty()) {
            binding.tvDirector.text = "Unknown Director"
            binding.tvDirector.movementMethod = null
            return
        }

        val linkColor = binding.tvDirector.currentTextColor
        val separatorColor = ContextCompat.getColor(requireContext(), R.color.text_secondary)
        val spannable = SpannableString(names.joinToString(", "))
        var cursor = 0
        names.forEachIndexed { index, name ->
            val start = cursor
            val end = start + name.length
            val personId = ids.getOrNull(index)
            if (personId != null && personId > 0) {
                spannable.setSpan(
                    object : ClickableSpan() {
                        override fun onClick(widget: View) {
                            if (!isAdded) return
                            val action = MovieDetailFragmentDirections
                                .actionMovieDetailToCrewDetail(personId)
                            findNavController().navigate(action)
                        }

                        override fun updateDrawState(ds: TextPaint) {
                            super.updateDrawState(ds)
                            ds.color = linkColor
                            ds.isUnderlineText = false
                        }
                    },
                    start,
                    end,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
            // Comma separator stays neutral so each clickable name reads separately.
            if (index < names.lastIndex) {
                spannable.setSpan(
                    ForegroundColorSpan(separatorColor),
                    end,
                    end + 2,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                cursor = end + 2
            }
        }
        binding.tvDirector.text = spannable
        binding.tvDirector.movementMethod = LinkMovementMethod.getInstance()
    }

    private fun setupImmersiveHeader() {
        // Push the back button below the status bar so it isn't overlapped by clock/icons
        ViewCompat.setOnApplyWindowInsetsListener(binding.toolbar) { v, insets ->
            val top = insets.getInsets(WindowInsetsCompat.Type.systemBars()).top
            v.setPadding(v.paddingLeft, top, v.paddingRight, v.paddingBottom)
            insets
        }
        applyImmersiveStatusBar(true)
    }

    // Applied on onResume and restored on onPause, because a fragment's onDestroyView
    // runs AFTER the next fragment's onViewCreated — restoring there would clobber the
    // incoming page's edge-to-edge state.
    private fun applyImmersiveStatusBar(immersive: Boolean) {
        WindowInsetsHelper.applyImmersiveWindow(
            requireActivity(),
            immersive = immersive,
            darkStatusBarIcons = false,
            includeNavigationBar = false
        )
    }

    override fun onResume() {
        super.onResume()
        applyImmersiveStatusBar(true)
    }

    override fun onPause() {
        applyImmersiveStatusBar(false)
        super.onPause()
    }

    private var headerSolid = false
    private var headerTitleVisible = false
    private var bgAnimator: android.animation.ValueAnimator? = null

    private fun setupHeaderScrollBehavior() {
        val backdropHeight = resources.getDimensionPixelSize(R.dimen.backdrop_height)
        binding.scrollView.setOnScrollChangeListener { _, _, scrollY, _, _ ->
            val hasBackdrop = binding.frameBackdrop.visibility == View.VISIBLE
            if (hasBackdrop) {
                setHeaderSolid(scrollY >= backdropHeight)
                setHeaderTitleVisible(scrollY >= backdropHeight)
                // Backdrop parallax: zoom-out 1.12→1.0 + translate + fade on scroll
                val progress = (scrollY.toFloat() / backdropHeight).coerceIn(0f, 1f)
                // Zoom-out dari 1.12 (awal) ke 1.0 (full scroll) — selalu >= 1.0 jadi ga ada gap
                val backdropScale = 1.10f - progress * 0.10f
                binding.ivBackdrop.scaleX = backdropScale
                binding.ivBackdrop.scaleY = backdropScale
                binding.frameBackdrop.translationY = scrollY * 0.35f
                binding.frameBackdrop.alpha = 1f - progress * 0.35f
            } else {
                // Empty backdrop: header is already a solid block (classic toolbar),
                // only the title reacts to scrolling.
                setHeaderTitleVisible(scrollY > 0)
            }
        }
    }

    // Special strategy when the backdrop is empty: the header renders as a classic
    // fixed toolbar (solid block + back) and the scroll content is pushed down below
    // the header block, so it never collides with the layout.
    private fun applyEmptyBackdropHeader() {
        setHeaderSolid(true)
        setHeaderTitleVisible(false)
        binding.toolbar.doOnLayout {
            if (_binding == null) return@doOnLayout
            binding.scrollView.setPadding(
                binding.scrollView.paddingLeft,
                it.height,
                binding.scrollView.paddingRight,
                binding.scrollView.paddingBottom
            )
        }
    }

    // Restore the standard immersive header when a backdrop is present.
    private fun resetHeaderForBackdrop() {
        binding.scrollView.setPadding(
            binding.scrollView.paddingLeft,
            0,
            binding.scrollView.paddingRight,
            binding.scrollView.paddingBottom
        )
        setHeaderSolid(false)
        setHeaderTitleVisible(false)
    }

    private fun setHeaderSolid(solid: Boolean) {
        binding.toolbar.post {
            if (_binding == null) return@post
            if (solid == headerSolid) return@post
            headerSolid = solid

            val solidColor = ContextCompat.getColor(requireContext(), R.color.dark_background)
            val transparent = Color.TRANSPARENT
            val start = if (solid) transparent else solidColor
            val end = if (solid) solidColor else transparent

            bgAnimator?.cancel()
            bgAnimator = android.animation.ValueAnimator.ofInt(start, end).apply {
                duration = 180
                setEvaluator(android.animation.ArgbEvaluator())
                addUpdateListener {
                    binding.toolbar.setBackgroundColor(it.animatedValue as Int)
                }
                start()
            }

            // Drop the scrim circle once the header is solid (readability provided by the block)
            binding.btnBackContainer.background = if (solid) {
                null
            } else {
                ContextCompat.getDrawable(requireContext(), R.drawable.bg_back_button)
            }
        }
    }

    /**
     * Waits until the TextView is actually measured (pre-draw of the scroll
     * view), then evaluates "Read more". Retries a few frames because on a cold
     * open the description can still report width 0 on the first pass.
     */
    private fun scheduleReadMoreCheck(attempt: Int = 0) {
        val view = view ?: return
        view.doOnPreDraw {
            if (_binding == null) return@doOnPreDraw
            if (binding.tvDescription.width > 0) {
                updateReadMoreVisibility()
            } else if (attempt < READ_MORE_MAX_ATTEMPTS) {
                scheduleReadMoreCheck(attempt + 1)
            } else {
                // Never leave the button permanently hidden if the width never
                // arrives; a visible-but-expandable button degrades gracefully.
                binding.btnReadMore.visibility = View.VISIBLE
            }
        }
    }

    /**
     * Shows "Read more" only when the synopsis really is truncated.
     *
     * Truncation is measured with a throwaway StaticLayout instead of reading
     * `TextView.layout`: inside a NestedScrollView the text can already be laid
     * out from a previous (different) movie, and `getEllipsisCount` then reports
     * stale data, which is why the button stayed hidden on the first open and
     * only appeared after another bind.
     */
    private fun updateReadMoreVisibility() {
        if (_binding == null) return
        val text = binding.tvDescription
        val layoutWidth = text.width -
            text.compoundPaddingLeft - text.compoundPaddingRight
        if (layoutWidth <= 0) return

        val truncated = isSynopsisTruncated(text.text, layoutWidth)
        binding.btnReadMore.visibility =
            if (isDescriptionExpanded || truncated) View.VISIBLE else View.GONE
    }

    /** Measures the collapsed synopsis at [width] without touching the view. */
    private fun isSynopsisTruncated(content: CharSequence?, width: Int): Boolean {
        if (content.isNullOrEmpty() || width <= 0) return false
        val text = binding.tvDescription
        val paint = android.text.TextPaint(text.paint)
        val layout = android.text.StaticLayout.Builder
            .obtain(content, 0, content.length, paint, width)
            .setMaxLines(SYNOPSIS_COLLAPSED_LINES)
            .setEllipsize(android.text.TextUtils.TruncateAt.END)
            .setIncludePad(text.includeFontPadding)
            .build()
        return layout.lineCount > 0 && layout.getEllipsisCount(layout.lineCount - 1) > 0
    }

    private fun setHeaderTitleVisible(visible: Boolean) {
        binding.toolbar.post {
            if (_binding == null) return@post
            if (visible == headerTitleVisible) return@post
            headerTitleVisible = visible

            binding.tvHeaderTitle.apply {
                alpha = if (visible) 1f else 0f
                if (visible) visibility = View.VISIBLE
            }
            if (!visible) binding.tvHeaderTitle.postDelayed({
                if (!headerTitleVisible && _binding != null) binding.tvHeaderTitle.visibility = View.GONE
            }, 200)
        }
    }
}

// ---- Synopsis formatting ------------------------------------------------

/** Collapsed synopsis height; "Read more" expands it. */
private const val SYNOPSIS_COLLAPSED_LINES = 3

/** Frames to wait for the description to be measured before giving up. */
private const val READ_MORE_MAX_ATTEMPTS = 5

/** Any run of whitespace (newlines included) inside the synopsis. */
private val WHITESPACE_RUN = Regex("\\s+")

/** Ellipsis the source text already carries at the very end. */
private val TRAILING_ELLIPSIS = Regex("\\s*(?:\\.{3}|\u2026)\\s*$")
