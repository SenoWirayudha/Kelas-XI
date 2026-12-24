package com.komputerkit.moview.ui.home

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.MarginLayoutParams
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.komputerkit.moview.data.model.Movie
import com.komputerkit.moview.data.model.TheatricalMovie
import com.komputerkit.moview.databinding.ItemTheatricalMovieBinding
import com.komputerkit.moview.util.AgeRating
import com.komputerkit.moview.util.CinemaTitle
import com.komputerkit.moview.util.MovieActionsHelper
import com.komputerkit.moview.util.loadThumbnail
import java.text.SimpleDateFormat
import java.util.Locale

class TheatricalMovieAdapter(
    private val onMovieClick: (TheatricalMovie) -> Unit,
    private val onBuyTicketClick: ((TheatricalMovie) -> Unit)? = null,
    /** When true every item shows the date/coming-soon badge (use for Upcoming section) */
    private val showDateBadge: Boolean = false,
    private val gridMode: Boolean = false,
    private val onLongPressGoToFilm: ((TheatricalMovie) -> Unit)? = null,
    private val onLogFilm: ((TheatricalMovie) -> Unit)? = null,
    private val onChangePoster: ((TheatricalMovie) -> Unit)? = null
) : ListAdapter<TheatricalMovie, TheatricalMovieAdapter.TheatricalMovieViewHolder>(DIFF) {


    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): TheatricalMovieViewHolder {
        val binding = ItemTheatricalMovieBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return TheatricalMovieViewHolder(binding)
    }

    override fun onBindViewHolder(holder: TheatricalMovieViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class TheatricalMovieViewHolder(
        private val binding: ItemTheatricalMovieBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(movie: TheatricalMovie) {
            if (gridMode) {
                binding.root.layoutParams = (binding.root.layoutParams as RecyclerView.LayoutParams).apply {
                    width = ViewGroup.LayoutParams.MATCH_PARENT
                    if (this is MarginLayoutParams) {
                        marginEnd = 0
                        marginStart = 0
                    }
                }
            }

            binding.ivPoster.loadThumbnail(movie.posterUrl, movie.title)

            // Title
            binding.tvTitle.text = CinemaTitle.format(movie.title, movie.programName)

            // Genre • Year info row
            val parts = listOfNotNull(
                movie.genre?.takeIf { it.isNotBlank() },
                movie.year?.toString()?.takeIf { it.isNotBlank() }
            )
            binding.tvMovieInfo.text = parts.joinToString(" • ")
            binding.tvMovieInfo.visibility = if (parts.isEmpty()) View.GONE else View.VISIBLE

            // Age rating badge: LSF first, then the international rating.
            val rating = AgeRating.display(movie.lsfRating, movie.ageRating)
            if (rating != null) {
                binding.tvAgeRating.visibility = View.VISIBLE
                binding.tvAgeRating.text = rating
            } else {
                binding.tvAgeRating.visibility = View.GONE
            }

            binding.tvPreorderBadge.visibility = if (movie.isPreorder) View.VISIBLE else View.GONE

            // Country flag + code (Coming Soon section)
            val countryCode = movie.countryCode?.takeIf { it.isNotBlank() }
            if (countryCode != null) {
                binding.llCountry.visibility = View.VISIBLE
                binding.tvCountryCode.text = countryCode
                val flagRes = flagResource(binding.root.context, countryCode)
                if (flagRes != 0) {
                    com.bumptech.glide.Glide.with(binding.root.context)
                        .load(flagRes)
                        .apply(
                            com.bumptech.glide.request.RequestOptions()
                                .placeholder(0)
                                .error(0)
                                .circleCrop()
                        )
                        .into(binding.tvCountryFlag)
                } else {
                    binding.tvCountryFlag.setImageResource(0)
                }
            } else {
                binding.llCountry.visibility = View.GONE
            }

            if (showDateBadge) {
                binding.vScrim.visibility = View.VISIBLE
                binding.tvBadge.visibility = View.VISIBLE
                val typeLabel = when (movie.releaseType) {
                    "theatrical" -> "In Theater"
                    "streaming" -> "On Streaming"
                    else -> null
                }
                val countryLabel = movie.countryName
                    ?.takeIf { it.isNotBlank() }
                    ?: movie.countryCode?.takeIf { it.isNotBlank() }
                val dateText = if (!movie.releaseDate.isNullOrBlank()) {
                    try {
                        val date = inDateFormat().parse(movie.releaseDate)
                        if (date != null) outDateFormat().format(date) else "Coming Soon"
                    } catch (e: Exception) {
                        "Coming Soon"
                    }
                } else {
                    "Coming Soon"
                }
                binding.tvBadge.text = listOfNotNull(typeLabel, countryLabel, dateText).joinToString(" • ")
            } else {
                binding.vScrim.visibility = if (rating != null) View.VISIBLE else View.GONE
                binding.tvBadge.visibility = View.GONE
            }

            if (onBuyTicketClick != null) {
                binding.btnBuyTicket.visibility = View.VISIBLE
                binding.btnBuyTicket.setOnClickListener { onBuyTicketClick.invoke(movie) }
            } else {
                binding.btnBuyTicket.visibility = View.GONE
            }

            binding.root.setOnClickListener { onMovieClick(movie) }

            binding.root.setOnLongClickListener { view ->
                val movieModel = Movie(
                    id = movie.id,
                    title = movie.title,
                    posterUrl = movie.posterUrl,
                    averageRating = null,
                    genre = movie.genre,
                    releaseYear = movie.year,
                    description = null
                )
                MovieActionsHelper.showMovieActionsBottomSheet(
                    context = view.context,
                    movie = movieModel,
                    isFromMovieDetail = false,
                    onGoToFilm = { onLongPressGoToFilm?.invoke(movie) ?: onMovieClick(movie) },
                    onLogFilm = { onLogFilm?.invoke(movie) },
                    onChangePoster = { onChangePoster?.invoke(movie) }
                )
                true
            }
        }
    }

    companion object {
        // Formatters and flag lookups are reused across binds: creating a
        // SimpleDateFormat / calling getIdentifier for every cell is measurable
        // while scrolling.
        private val inFmt by lazy { SimpleDateFormat("yyyy-MM-dd", Locale.ENGLISH) }
        private val outFmt by lazy { SimpleDateFormat("d MMM yyyy", Locale.ENGLISH) }
        private fun inDateFormat() = inFmt
        private fun outDateFormat() = outFmt

        private val flagCache = HashMap<String, Int>()
        private fun flagResource(context: android.content.Context, code: String): Int =
            flagCache.getOrPut(code) {
                context.resources.getIdentifier(
                    "flag_${code.lowercase(Locale.ENGLISH)}",
                    "drawable",
                    context.packageName
                )
            }

        private val DIFF = object : DiffUtil.ItemCallback<TheatricalMovie>() {
            override fun areItemsTheSame(oldItem: TheatricalMovie, newItem: TheatricalMovie) =
                oldItem.id == newItem.id

            override fun areContentsTheSame(oldItem: TheatricalMovie, newItem: TheatricalMovie) =
                oldItem == newItem
        }
    }
}