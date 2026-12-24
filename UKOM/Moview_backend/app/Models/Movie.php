<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Builder;
use Illuminate\Database\Eloquent\Model;
use Illuminate\Support\Facades\DB;

class Movie extends Model
{
    /**
     * SQL expression computing the primary release date at query level:
     *  1. earliest premiere/festival date (if any)
     *  2. otherwise earliest theatrical/streaming date
     *  3. otherwise fall back to make_date(release_year, 1, 1) so every film still
     *     participates in year sort/filter even without movie_releases rows.
     */
    public static function primaryReleaseDateSql(string $table = 'movies'): string
    {
        $premiere = MovieRelease::TYPE_PREMIERE;
        $public = implode(', ', [
            "'" . MovieRelease::TYPE_THEATRICAL . "'",
            "'" . MovieRelease::TYPE_STREAMING . "'",
        ]);

        return sprintf(
            "COALESCE("
            . "(SELECT MIN(release_date) FROM movie_releases r1 WHERE r1.movie_id = %1\$s.id AND r1.type = '%2\$s'), "
            . "(SELECT MIN(release_date) FROM movie_releases r2 WHERE r2.movie_id = %1\$s.id AND r2.type IN (%3\$s)), "
            . "make_date(%1\$s.release_year, 1, 1)"
            . ")",
            $table,
            $premiere,
            $public
        );
    }

    /**
     * SQL expression for the YEAR of the primary release date (for year filter/sort).
     */
    public static function primaryReleaseYearSql(string $table = 'movies'): string
    {
        return 'EXTRACT(YEAR FROM ' . static::primaryReleaseDateSql($table) . ')';
    }

    /**
     * Add `primary_release_date` (computed) to a query's selected columns.
     */
    public function scopeWithPrimaryReleaseDate(Builder $query): Builder
    {
        return $query
            ->select($this->getTable() . '.*')
            ->addSelect(DB::raw(static::primaryReleaseDateSql() . ' as primary_release_date'));
    }

    /**
     * Filter rows by the release year the admin entered (`movies.release_year`).
     *
     * The derived primary release date is intentionally NOT used here: it may point at a
     * festival/premiere row in a different year and would hide the film from its own year.
     */
    public function scopeOfReleaseYear(Builder $query, int $year): Builder
    {
        return $query->where($this->getTable() . '.release_year', $year);
    }
    protected $fillable = [
        'tmdb_id',
        'title',
        'original_title',
        'release_year',
        'duration',
        'age_rating',
        'lsf_rating',
        'synopsis',
        'trailer_url',
        'default_poster_path',
        'default_backdrop_path',
        'status',
        'now_showing_changed_at',
    ];

    protected $casts = [
        'tmdb_id' => 'integer',
        'release_year' => 'integer',
        'duration' => 'integer',
        'now_showing_changed_at' => 'datetime',
    ];

    /**
     * Get the average rating for the movie (calculated from ratings table)
     */
    public function getRatingAverageAttribute()
    {
        return $this->ratings()->avg('rating') ?? 0;
    }
    
    /**
     * Get total reviews count
     */
    public function getTotalReviewsAttribute()
    {
        return $this->ratings()->count();
    }

    /**
     * Get all media (posters & backdrops) for the movie
     */
    public function movieMedia()
    {
        return $this->hasMany(MovieMedia::class, 'movie_id');
    }

    /**
     * Get posters only
     */
    public function posters()
    {
        return $this->hasMany(MovieMedia::class, 'movie_id')->where('media_type', 'poster');
    }

    /**
     * Get backdrops only
     */
    public function backdrops()
    {
        return $this->hasMany(MovieMedia::class, 'movie_id')->where('media_type', 'backdrop');
    }

    /**
     * Get genres through pivot table
     */
    public function movieGenres()
    {
        return $this->hasMany(MovieGenre::class, 'movie_id');
    }

    /**
     * Get genres directly (many-to-many)
     */
    public function genres()
    {
        return $this->belongsToMany(Genre::class, 'movie_genres', 'movie_id', 'genre_id');
    }

    /**
     * Get cast & crew
     */
    public function moviePersons()
    {
        return $this->hasMany(MoviePerson::class, 'movie_id');
    }

    /**
     * Get cast only
     */
    public function cast()
    {
        return $this->hasMany(MoviePerson::class, 'movie_id')->where('role_type', 'cast');
    }

    /**
     * Get crew only
     */
    public function crew()
    {
        return $this->hasMany(MoviePerson::class, 'movie_id')->where('role_type', 'crew');
    }

    /**
     * Get services (streaming platforms)
     */
    public function movieServices()
    {
        return $this->hasMany(MovieService::class, 'movie_id');
    }

    public function programs()
    {
        return $this->belongsToMany(FilmProgram::class, 'film_program_movie', 'movie_id', 'film_program_id');
    }

    /**
     * Name of the cinema program the film belongs to (null when it has none).
     * Exposed through the API so the app can prefix cinema titles without the
     * stored movie title ever changing.
     */
    public function getProgramNameAttribute(): ?string
    {
        $program = $this->relationLoaded('programs')
            ? $this->programs->first()
            : $this->programs()->first();

        return $program?->name;
    }

    /**
     * Country availability for streaming services
     * (1 film -> 1 service -> many countries). Empty = no restriction.
     */
    public function movieServiceCountries()
    {
        return $this->hasMany(MovieServiceCountry::class, 'movie_id');
    }

    public function schedules()
    {
        return $this->hasMany(Schedule::class, 'movie_id');
    }

    /**
     * Get ratings for the movie
     */
    public function ratings()
    {
        return $this->hasMany(Rating::class, 'film_id');
    }

    /**
     * Get reviews for the movie
     */
    public function reviews()
    {
        return $this->hasMany(Review::class, 'film_id');
    }

    /**
     * Get likes for the movie
     */
    public function likes()
    {
        return $this->hasMany(MovieLike::class, 'film_id');
    }

    public function movieCountries()
    {
        return $this->hasMany(MovieCountry::class);
    }

    public function movieLanguages()
    {
        return $this->hasMany(MovieLanguage::class);
    }

    public function movieProductionHouses()
    {
        return $this->hasMany(MovieProductionHouse::class);
    }

    public function movieThemes()
    {
        return $this->hasMany(MovieTheme::class);
    }

    /**
     * Multi-release rows (premiere / theatrical / streaming) with their own dates.
     * One movie may have many rows (e.g. Cannes premiere, theatrical in Indonesia, Netflix US).
     */
    public function movieReleases()
    {
        return $this->hasMany(MovieRelease::class, 'movie_id')->orderBy('release_date')->orderBy('id');
    }

    /**
     * The "primary" or main release date used for sorting & year filtering.
     * Priority: earliest premiere/festival date if present, otherwise the earliest
     * theatrical/streaming date, otherwise a fallback of Jan 1st of release_year
     * (so films without movie_releases rows still participate in year sort/filter).
     * Implemented as a computed value here so every query uses one consistent source
     * instead of hardcoding the logic elsewhere.
     */
    public function getPrimaryReleaseDateAttribute()
    {
        $premiere = $this->movieReleases()
            ->where('type', MovieRelease::TYPE_PREMIERE)
            ->orderBy('release_date')
            ->value('release_date');

        if ($premiere) {
            return $premiere;
        }

        $public = $this->movieReleases()
            ->whereIn('type', [MovieRelease::TYPE_THEATRICAL, MovieRelease::TYPE_STREAMING])
            ->orderBy('release_date')
            ->value('release_date');

        if ($public) {
            return $public;
        }

        return $this->release_year
            ? sprintf('%04d-01-01', $this->release_year)
            : null;
    }

    /**
     * primary_release_date formatted for API responses (plain Y-m-d string).
     * Uses the query-level computed column when available (avoids re-running the
     * per-instance accessor / Carbon timezone serialization).
     */
    public function primaryReleaseDateForApi(): ?string
    {
        $raw = $this->getAttributes()['primary_release_date'] ?? null;
        if ($raw !== null) {
            return substr((string) $raw, 0, 10);
        }

        $value = $this->primary_release_date;

        return $value ? substr((string) $value, 0, 10) : null;
    }

    /**
     * Selling status: "released" once at least one theatrical or streaming row has a
     * release_date that has passed. Premiere-only films stay "coming soon".
     */
    public function getReleaseStatusAttribute()
    {
        $publicRelease = $this->movieReleases()
            ->whereIn('type', [MovieRelease::TYPE_THEATRICAL, MovieRelease::TYPE_STREAMING])
            ->where('release_date', '<=', now()->toDateString())
            ->exists();

        return $publicRelease ? 'released' : 'coming_soon';
    }

    /**
     * Scope: movies that have NOT yet had a public release (no theatrical/streaming date <= today).
     * This is the exact inverse of getReleaseStatusAttribute()'s "released" check, reused
     * by comingSoon() so the two stay in sync (re-release fix).
     */
    public function scopeWhereUnreleased(Builder $query): Builder
    {
        return $query->whereDoesntHave('movieReleases', function (Builder $q) {
            $q->whereIn('type', [MovieRelease::TYPE_THEATRICAL, MovieRelease::TYPE_STREAMING])
              ->where('release_date', '<=', now()->toDateString());
        });
    }

    public function scopeWhereReleased(Builder $query): Builder
    {
        return $query->whereHas('movieReleases', function (Builder $q) {
            $q->whereIn('type', [MovieRelease::TYPE_THEATRICAL, MovieRelease::TYPE_STREAMING])
              ->where('release_date', '<=', now()->toDateString());
        });
    }

    /**
     * Scope: movies that have at least one future theatrical/streaming release (date > today).
     */
    public function scopeWhereHasFuturePublicRelease(Builder $query): Builder
    {
        return $query->whereHas('movieReleases', function (Builder $q) {
            $q->whereIn('type', [MovieRelease::TYPE_THEATRICAL, MovieRelease::TYPE_STREAMING])
              ->where('release_date', '>', now()->toDateString());
        });
    }

    /**
     * Theatrical "now showing": at least one theatrical service row that is not
     * marked coming soon. The same rule the API now-showing list uses, so the
     * landing hero never promotes an upcoming (coming soon) film.
     */
    public function isNowShowingTheatrical(): bool
    {
        return $this->movieServices()
            ->where('is_coming_soon', 0)
            ->whereHas('service', fn (Builder $query) => $query->where('type', 'theatrical'))
            ->exists();
    }

    /**
     * When the now-showing status last changed. Films saved before the dedicated
     * column existed fall back to the movie's own updated_at.
     */
    public function nowShowingChangedAt(): ?\Carbon\Carbon
    {
        return $this->now_showing_changed_at ?? $this->updated_at;
    }

    /**
     * Scope: movies that are not exclusive to festival line-ups.
     * A film belongs to the regular catalogue when it has a non-event schedule, or when it
     * has no schedule at all and is not part of any festival session's line-up.
     */
    public function scopeNotFestivalOnly(Builder $query): Builder
    {
        return $query->where(function (Builder $q) {
            $q->whereHas('schedules', fn (Builder $s) => $s->whereNull('event_id'))
                ->orWhere(function (Builder $q2) {
                    $q2->whereDoesntHave('schedules')
                        ->whereNotExists(fn ($sub) => $sub
                            ->select(DB::raw(1))
                            ->from('schedule_movies')
                            ->join('schedules', 'schedules.id', '=', 'schedule_movies.schedule_id')
                            ->whereColumn('schedule_movies.movie_id', 'movies.id')
                            ->whereNotNull('schedules.event_id'));
                });
        });
    }

    // ---- Symmetric pivots (Related / Similar) — canonical movie_id < related_movie_id ----

    public function relatedMovieLinksAsFirst()
    {
        return $this->hasMany(RelatedMovie::class, 'movie_id');
    }

    public function relatedMovieLinksAsSecond()
    {
        return $this->hasMany(RelatedMovie::class, 'related_movie_id');
    }

    public function similarMovieLinksAsFirst()
    {
        return $this->hasMany(SimilarMovie::class, 'movie_id');
    }

    public function similarMovieLinksAsSecond()
    {
        return $this->hasMany(SimilarMovie::class, 'related_movie_id');
    }

    private function getSymmetricIds(string $table): array
    {
        return DB::table($table)
            ->where('movie_id', $this->id)
            ->orWhere('related_movie_id', $this->id)
            ->orderBy('sort_order')
            ->orderBy('id')
            ->get()
            ->map(fn($r) => (int) $r->movie_id === (int) $this->id ? (int) $r->related_movie_id : (int) $r->movie_id)
            ->toArray();
    }

    private function getSymmetricMovies(string $table)
    {
        $ids = $this->getSymmetricIds($table);
        if (empty($ids)) return collect();
        return Movie::whereIn('id', $ids)
            ->get()
            ->sortBy(fn($m) => array_search($m->id, $ids))
            ->values();
    }

    public function getRelatedMovieIdsOrdered(): array
    {
        return $this->getSymmetricIds('related_movies');
    }

    public function getRelatedMoviesOrdered()
    {
        return $this->getSymmetricMovies('related_movies');
    }

    public function getSimilarMovieIdsOrdered(): array
    {
        return $this->getSymmetricIds('similar_movies');
    }

    public function getSimilarMoviesOrdered()
    {
        return $this->getSymmetricMovies('similar_movies');
    }
}
