<?php

namespace App\Http\Controllers\Admin;

use App\Http\Controllers\Controller;
use App\Models\Movie;
use App\Models\MovieRelease;
use App\Models\Person;
use App\Models\Genre;
use App\Models\Service;
use App\Models\Country;
use App\Models\Language;
use App\Models\ProductionHouse;
use App\Models\Theme;
use App\Exceptions\TmdbException;
use App\Services\TmdbMovieSyncService;
use App\Services\TmdbService;
use App\Support\AgeRating;
use App\Support\ReturnUrl;
use Illuminate\Http\Request;
use Illuminate\Support\Carbon;
use Illuminate\Support\Facades\DB;
use Illuminate\Validation\ValidationException;

class FilmController extends Controller
{
    // Dummy data untuk simulasi
    private function getDummyFilms()
    {
        return [
            [
                'id' => 1,
                'title' => 'The Shawshank Redemption',
                'year' => 1994,
                'runtime' => 142,
                'age_rating' => 'R',
                'status' => 'Published',
                'rating_average' => 4.7,
                'total_reviews' => 2456,
                'synopsis' => 'Two imprisoned men bond over a number of years, finding solace and eventual redemption through acts of common decency.',
                'poster' => 'https://image.tmdb.org/t/p/w500/q6y0Go1tsGEsmtFryDOJo3dEmqu.jpg',
                'backdrop' => 'https://image.tmdb.org/t/p/original/kXfqcdQKsToO0OUXHcrrNCHDBzO.jpg',
                'genres' => ['Drama', 'Crime'],
                'services' => ['Netflix', 'Amazon Prime'],
            ],
            [
                'id' => 2,
                'title' => 'The Godfather',
                'year' => 1972,
                'runtime' => 175,
                'age_rating' => 'R',
                'status' => 'Published',
                'rating_average' => 4.6,
                'total_reviews' => 1823,
                'synopsis' => 'The aging patriarch of an organized crime dynasty transfers control of his clandestine empire to his reluctant son.',
                'poster' => 'https://image.tmdb.org/t/p/w500/3bhkrj58Vtu7enYsRolD1fZdja1.jpg',
                'backdrop' => 'https://image.tmdb.org/t/p/original/tmU7GeKVybMWFButWEGl2M4GeiP.jpg',
                'genres' => ['Drama', 'Crime'],
                'services' => ['Paramount+'],
            ],
            [
                'id' => 3,
                'title' => 'The Dark Knight',
                'year' => 2008,
                'runtime' => 152,
                'age_rating' => 'PG-13',
                'status' => 'Published',
                'rating_average' => 4.5,
                'total_reviews' => 3201,
                'synopsis' => 'When the menace known as the Joker wreaks havoc and chaos on the people of Gotham, Batman must accept one of the greatest psychological tests.',
                'poster' => 'https://image.tmdb.org/t/p/w500/qJ2tW6WMUDux911r6m7haRef0WH.jpg',
                'backdrop' => 'https://image.tmdb.org/t/p/original/hkBaDkMWbLaf8B1lsWsKX7Ew3Xq.jpg',
                'genres' => ['Action', 'Crime', 'Drama'],
                'services' => ['HBO Max', 'Netflix'],
            ],
            [
                'id' => 4,
                'title' => 'Inception',
                'year' => 2010,
                'runtime' => 148,
                'age_rating' => 'PG-13',
                'status' => 'Draft',
                'rating_average' => 4.4,
                'total_reviews' => 2987,
                'synopsis' => 'A thief who steals corporate secrets through the use of dream-sharing technology is given the inverse task of planting an idea.',
                'poster' => 'https://image.tmdb.org/t/p/w500/9gk7adHYeDvHkCSEqAvQNLV5Uge.jpg',
                'backdrop' => 'https://image.tmdb.org/t/p/original/s3TBrRGB1iav7gFOCNx3H31MoES.jpg',
                'genres' => ['Action', 'Sci-Fi', 'Thriller'],
                'services' => ['Netflix', 'Amazon Prime'],
            ],
            [
                'id' => 5,
                'title' => 'Pulp Fiction',
                'year' => 1994,
                'runtime' => 154,
                'age_rating' => 'R',
                'status' => 'Published',
                'rating_average' => 4.5,
                'total_reviews' => 2134,
                'synopsis' => 'The lives of two mob hitmen, a boxer, a gangster and his wife intertwine in four tales of violence and redemption.',
                'poster' => 'https://image.tmdb.org/t/p/w500/d5iIlFn5s0ImszYzBPb8JPIfbXD.jpg',
                'backdrop' => 'https://image.tmdb.org/t/p/original/4cDFJr4HnXN5AdPw4AKrmLlMWdO.jpg',
                'genres' => ['Crime', 'Drama'],
                'services' => ['Netflix'],
            ],
        ];
    }

    private function getDummyCastCrew($filmId)
    {
        return [
            'cast' => [
                ['id' => 1, 'name' => 'Tim Robbins', 'character' => 'Andy Dufresne', 'photo' => 'https://image.tmdb.org/t/p/w200/hsCuROGEzJAULGgxQS8Y9JzB0gH.jpg'],
                ['id' => 2, 'name' => 'Morgan Freeman', 'character' => 'Ellis Boyd Redding', 'photo' => 'https://image.tmdb.org/t/p/w200/jPsLqiYGSofU4s6BjrxnefMfabb.jpg'],
                ['id' => 3, 'name' => 'Bob Gunton', 'character' => 'Warden Norton', 'photo' => 'https://image.tmdb.org/t/p/w200/tL7v8KQVxYauPqFQ0qCKKhJPqCh.jpg'],
            ],
            'crew' => [
                ['id' => 1, 'name' => 'Frank Darabont', 'job' => 'Director', 'photo' => 'https://image.tmdb.org/t/p/w200/7LqmE3p1XTwCdNCOmBxovq210Qk.jpg'],
                ['id' => 2, 'name' => 'Thomas Newman', 'job' => 'Music', 'photo' => 'https://image.tmdb.org/t/p/w200/35WTad0JEMy31YcUuDFMCKkLOPi.jpg'],
                ['id' => 3, 'name' => 'Roger Deakins', 'job' => 'Cinematography', 'photo' => 'https://image.tmdb.org/t/p/w200/3qdFLPEaEj7RLfrhVJjqfMJD8Gd.jpg'],
            ],
        ];
    }

    private function getDummyReviews($filmId)
    {
        return [
            [
                'id' => 1,
                'user' => 'John Doe',
                'rating' => 5,
                'comment' => 'Masterpiece! One of the best films ever made.',
                'date' => '2024-01-15',
            ],
            [
                'id' => 2,
                'user' => 'Jane Smith',
                'rating' => 4.5,
                'comment' => 'Incredible storytelling and performances.',
                'date' => '2024-01-14',
            ],
            [
                'id' => 3,
                'user' => 'Mike Johnson',
                'rating' => 5,
                'comment' => 'A timeless classic that never gets old.',
                'date' => '2024-01-13',
            ],
            [
                'id' => 4,
                'user' => 'Sarah Williams',
                'rating' => 8,
                'comment' => 'Great film but a bit slow at times.',
                'date' => '2024-01-12',
            ],
        ];
    }

    private function getGenreOptions()
    {
        return ['Action', 'Adventure', 'Animation', 'Comedy', 'Crime', 'Documentary', 'Drama', 'Fantasy', 'Horror', 'Mystery', 'Romance', 'Sci-Fi', 'Thriller', 'War', 'Western'];
    }

    private function getServiceOptions()
    {
        return [
            ['name' => 'Netflix', 'icon' => '🎬'],
            ['name' => 'Amazon Prime', 'icon' => '📺'],
            ['name' => 'Disney+', 'icon' => '🏰'],
            ['name' => 'HBO Max', 'icon' => '🎭'],
            ['name' => 'Paramount+', 'icon' => '⛰️'],
            ['name' => 'Apple TV+', 'icon' => '🍎'],
        ];
    }

    /**
     * @return \Illuminate\Database\Eloquent\Builder
     */
    private function filteredMovies(Request $request)
    {
        // Get filter parameters
        $search = $request->input('search');
        $status = $request->input('status');
        $releaseType = $request->input('release_type');
        $releaseStatus = $request->input('release_status');
        $sortBy = $request->input('sort_by', '');
        $sortOrder = $request->input('sort_order', 'desc');
        $filterGenre = $request->input('filter_genre');
        $filterTheme = $request->input('filter_theme');
        $filterCountry = $request->input('filter_country');
        $filterLanguage = $request->input('filter_language');
        $filterProductionHouse = $request->input('filter_production_house');
        $filterService = $request->input('filter_service');
        $filterDirector = $request->input('filter_director');
        $filterCast = $request->input('filter_cast');
        $filterCrew = $request->input('filter_crew');
        
        // Build query
        $query = Movie::with([
            'movieGenres.genre',
            'movieServices.service',
            'movieReleases'
        ]);

        // Apply search filter
        if ($search !== null && trim($search) !== '') {
            $search = trim($search);
            $search = preg_replace('/\s+/u', ' ', $search);
            $like = "%{$search}%";
            $startsWith = "{$search}%";

            $query
                ->where(function ($q) use ($search, $like) {
                    $q->where('title', 'ilike', $like)
                      ->orWhere('original_title', 'ilike', $like)
                      ->orWhereRaw('similarity(title, ?) >= 0.4', [$search])
                      ->orWhereRaw('similarity(original_title, ?) >= 0.4', [$search])
                      ->orWhere('synopsis', 'ilike', $like);
                })
                ->select('movies.*')
                ->selectRaw(
                    '(CASE WHEN LOWER(title) = LOWER(?) THEN 100 ELSE 0 END'
                    . ' + CASE WHEN title ILIKE ? THEN 90 ELSE 0 END'
                    . ' + CASE WHEN original_title ILIKE ? THEN 85 ELSE 0 END'
                    . ' + CASE WHEN title ILIKE ? THEN 70 ELSE 0 END'
                    . ' + CASE WHEN original_title ILIKE ? THEN 65 ELSE 0 END'
                    . ' + CASE WHEN similarity(title, ?) >= 0.4 THEN similarity(title, ?) * 60 ELSE 0 END'
                    . ' + CASE WHEN similarity(original_title, ?) >= 0.4 THEN similarity(original_title, ?) * 50 ELSE 0 END'
                    . ' + CASE WHEN synopsis ILIKE ? THEN 20 ELSE 0 END'
                    . ') as relevance',
                    [$search, $startsWith, $startsWith, $like, $like, $search, $search, $search, $search, $like]
                )
                ->orderByRaw('relevance DESC, movies.created_at DESC');
        }

        // Apply status filter
        if ($status) {
            $query->where('status', $status);
        }

        // Apply release type filter
        if (in_array($releaseType, ['theatrical', 'streaming'])) {
            $query->whereHas('movieServices.service', function ($q) use ($releaseType) {
                $q->where('type', $releaseType);
            });
        }

        // Apply release status filter
        if (in_array($releaseStatus, ['released', 'coming_soon'])) {
            $query->whereHas('movieServices', function ($q) use ($releaseStatus) {
                $q->where('is_coming_soon', $releaseStatus === 'coming_soon' ? 1 : 0);
            });
        }

        // Apply entity filters
        if ($filterGenre) {
            $query->whereHas('movieGenres.genre', fn($q) => $q->where('genres.id', $filterGenre));
        }
        if ($filterTheme) {
            $query->whereHas('movieThemes.theme', fn($q) => $q->where('themes.id', $filterTheme));
        }
        if ($filterCountry) {
            $query->whereHas('movieCountries.country', fn($q) => $q->where('countries.id', $filterCountry));
        }
        if ($filterLanguage) {
            $query->whereHas('movieLanguages.language', fn($q) => $q->where('languages.id', $filterLanguage));
        }
        if ($filterProductionHouse) {
            $query->whereHas('movieProductionHouses.productionHouse', fn($q) => $q->where('production_houses.id', $filterProductionHouse));
        }
        if ($filterService) {
            $query->whereHas('movieServices.service', fn($q) => $q->where('services.id', $filterService));
        }
        if ($filterDirector) {
            $query->whereHas('moviePersons', function ($q) use ($filterDirector) {
                $q->where('movie_persons.person_id', $filterDirector)
                  ->where('movie_persons.job', 'Director');
            });
        }
        if ($filterCast) {
            $query->whereHas('cast.person', fn($q) => $q->where('persons.id', $filterCast));
        }
        if ($filterCrew) {
            $query->whereHas('crew.person', fn($q) => $q->where('persons.id', $filterCrew));
        }

        // Apply sorting (only when not searching, or override search ordering)
        if ($sortBy && !$search) {
            $dir = in_array($sortOrder, ['asc', 'desc']) ? $sortOrder : 'desc';
            switch ($sortBy) {
                case 'release_year':
                    $query->orderBy('release_year', $dir);
                    break;
                case 'primary_date':
                    $query->orderByRaw(Movie::primaryReleaseDateSql() . ' ' . $dir);
                    break;
                case 'rating':
                    $query->withCount(['ratings as avg_rating' => fn($q) => $q->select(DB::raw('COALESCE(AVG(rating), 0)'))]);
                    $query->orderBy('avg_rating', $dir);
                    break;
                case 'title':
                    $query->orderBy('title', $dir);
                    break;
                default:
                    $query->orderBy('created_at', $dir);
                    break;
            }
        } elseif (!$search) {
            $query->orderBy('created_at', 'desc');
        }

        return $query;
    }

    public function index(Request $request)
    {
        $films = $this->filteredMovies($request)->paginate(15)->withQueryString();

        // Global stats
        $totalFilms = Movie::count();
        $totalPublished = Movie::where('status', 'published')->count();
        $totalDraft = Movie::where('status', 'draft')->count();

        // Filter options for dropdowns
        $allGenres = Genre::orderBy('name')->get();
        $allThemes = Theme::orderBy('name')->get();
        $allCountries = Country::orderBy('name')->get();
        $allLanguages = Language::orderBy('name')->get();
        $allProductionHouses = ProductionHouse::orderBy('name')->get();
        $allServices = Service::orderBy('name')->get();
        $allDirectors = Person::where('primary_role', 'Director')->orderBy('full_name')->get();
        $allCast = Person::where('primary_role', 'Actor')->orderBy('full_name')->get();
        $allCrew = Person::where('primary_role', '!=', 'Actor')->orderBy('full_name')->get();

        return view('admin.films.index', compact(
            'films', 'totalFilms', 'totalPublished', 'totalDraft',
            'allGenres', 'allThemes', 'allCountries', 'allLanguages',
            'allProductionHouses', 'allServices', 'allDirectors', 'allCast', 'allCrew'
        ));
    }

    public function create()
    {
        $genres = Genre::all();
        $services = Service::all();
        $countries = Country::all();
        $languages = Language::all();
        $productionHouses = ProductionHouse::all();
        $themes = Theme::all();
        $releaseCountries = Country::orderBy('name')->get(['id', 'name', 'code']);
        $existingReleases = old('releases', []);
        if (!is_array($existingReleases)) {
            $existingReleases = [];
        }
        $allMovies = Movie::where('status', 'published')->orderBy('title')->get(['id', 'title', 'release_year']);
        $existingRelatedIds = [];
        $existingSimilarIds = [];
        return view('admin.films.form', compact('genres', 'services', 'countries', 'languages', 'productionHouses', 'themes', 'releaseCountries', 'existingReleases', 'allMovies', 'existingRelatedIds', 'existingSimilarIds'));
    }

    public function store(Request $request)
    {
        $validated = $request->validate([
            'title' => 'required|string|max:255',
            'original_title' => 'nullable|string|max:255',
            'release_year' => 'required|integer|min:1800|max:' . (date('Y') + 10),
            'duration' => 'nullable|integer|min:1',
            'age_rating' => 'nullable|string|max:10',
            'lsf_rating' => 'nullable|in:' . implode(',', AgeRating::LSF_OPTIONS),
            'status' => 'required|in:draft,published',
            'synopsis' => 'nullable|string',
            'trailer_url' => 'nullable|url|max:500',
            'genres' => 'nullable|array',
            'genres.*' => 'exists:genres,id',
            'services' => 'nullable|array',
            'services.*' => 'exists:services,id',
            'countries' => 'nullable|array',
            'countries.*' => 'exists:countries,id',
            'languages' => 'nullable|array',
            'languages.*' => 'exists:languages,id',
            'production_houses' => 'nullable|array',
            'production_houses.*' => 'exists:production_houses,id',
            'themes' => 'nullable|array',
            'themes.*' => 'exists:themes,id',
            'releases' => 'nullable|array',
            'releases.*.type' => 'required|in:premiere,theatrical,streaming',
            'releases.*.country_code' => 'nullable|string|size:2',
            'releases.*.name' => 'nullable|string|max:255',
            'releases.*.release_date' => 'nullable|date',
            'related_movies' => 'nullable|array',
            'related_movies.*' => 'exists:movies,id',
            'similar_movies' => 'nullable|array',
            'similar_movies.*' => 'exists:movies,id',
        ]);

        $movie = Movie::create($validated);

        // Sync genres
        if ($request->has('genres')) {
            foreach ($request->genres as $genreId) {
                $movie->movieGenres()->create(['genre_id' => $genreId]);
            }
        }

        // Sync services
        if ($request->has('services')) {
            foreach ($request->services as $serviceId) {
                $movie->movieServices()->create(['service_id' => $serviceId]);
            }
        }

        // Sync countries
        if ($request->has('countries')) {
            foreach ($request->countries as $countryId) {
                $movie->movieCountries()->create(['country_id' => $countryId]);
            }
        }

        // Sync languages
        if ($request->has('languages')) {
            foreach ($request->languages as $languageId) {
                $movie->movieLanguages()->create(['language_id' => $languageId]);
            }
        }

        // Sync production houses
        if ($request->has('production_houses')) {
            foreach ($request->production_houses as $productionHouseId) {
                $movie->movieProductionHouses()->create(['production_house_id' => $productionHouseId]);
            }
        }

        // Sync themes
        if ($request->has('themes')) {
            foreach ($request->themes as $themeId) {
                $movie->movieThemes()->create(['theme_id' => $themeId]);
            }
        }

        // A brand-new film is the only place where the release track may create
        // services automatically. Editing never does (see update()).
        $this->syncReleases($movie, $request->input('releases', []), autoCreateServices: true);

        $this->syncRelatedMovies($movie, $request->input('related_movies', []));
        $this->syncSimilarMovies($movie, $request->input('similar_movies', []));

        return ReturnUrl::redirect($request, route('admin.films.index'))
            ->with('success', 'Film berhasil ditambahkan!');
    }

    public function show($id)
    {
        $movie = Movie::with([
            'movieMedia',
            'movieGenres.genre',
            'movieCountries.country',
            'movieLanguages.language',
            'movieProductionHouses.productionHouse',
            'movieThemes.theme',
            'movieServices.service',
            'moviePersons.person',
            'movieReleases',
            'ratings'
        ])->findOrFail($id);

        $countryNameByCode = Country::pluck('name', 'code')->all();
        $relatedMovies = $movie->getRelatedMoviesOrdered();
        $similarMovies = $movie->getSimilarMoviesOrdered();

        // Services the release track points to but the film does not have yet.
        // Shown as a suggestion banner; nothing is applied without a click.
        $serviceSuggestions = app(\App\Services\StreamingSyncService::class)->suggestions($movie);
        $suggestionsDismissed = !empty($serviceSuggestions)
            && session($this->suggestionsSessionKey($movie)) === $this->suggestionsSignature($serviceSuggestions);

        return view('admin.films.show', compact(
            'movie',
            'countryNameByCode',
            'relatedMovies',
            'similarMovies',
            'serviceSuggestions',
            'suggestionsDismissed'
        ));
    }

    /**
     * Applies or dismisses the release-track service suggestions. Both actions
     * are explicit admin clicks; a dismissal is remembered per suggestion set.
     */
    public function serviceSuggestions(Request $request, $id)
    {
        $movie = Movie::findOrFail($id);
        $action = $request->input('action');
        $suggestions = app(\App\Services\StreamingSyncService::class)->suggestions($movie);

        if ($action === 'dismiss') {
            session()->put(
                $this->suggestionsSessionKey($movie),
                $this->suggestionsSignature($suggestions)
            );
            return back()->with('success', 'Saran service diabaikan.');
        }

        app(\App\Services\StreamingSyncService::class)->syncMovie($movie, $suggestions);
        session()->forget($this->suggestionsSessionKey($movie));

        return back()->with('success', 'Service dari track rilis diterapkan.');
    }

    private function suggestionsSessionKey(Movie $movie): string
    {
        return 'films.service_suggestions_dismissed.' . $movie->id;
    }

    /** Changes whenever the suggestion set changes, so a new one is shown again. */
    private function suggestionsSignature(array $suggestions): string
    {
        $parts = array_map(
            fn ($s) => $s['service_id'] . '|' . $s['availability_type'] . '|' . ($s['release_date'] ?? ''),
            $suggestions
        );
        sort($parts);

        return md5(implode(',', $parts));
    }

    public function edit($id)
    {
        $film = Movie::with('movieReleases')->findOrFail($id);
        $genres = Genre::all();
        $services = Service::all();
        $countries = Country::all();
        $languages = Language::all();
        $productionHouses = ProductionHouse::all();
        $themes = Theme::all();
        $releaseCountries = Country::orderBy('name')->get(['id', 'name', 'code']);
        $existingReleases = old('releases');
        if (!is_array($existingReleases)) {
            $existingReleases = $film->movieReleases->map(function ($release) {
                return [
                    'type' => $release->type,
                    'country_code' => $release->country_code,
                    'name' => $release->name,
                    'release_date' => $release->release_date instanceof \Carbon\CarbonInterface
                        ? $release->release_date->format('Y-m-d')
                        : $release->release_date,
                ];
            })->all();
        }
        $allMovies = Movie::where('status', 'published')->where('id', '!=', $film->id)->orderBy('title')->get(['id', 'title', 'release_year']);
        $existingRelatedIds = $film->getRelatedMovieIdsOrdered();
        $existingSimilarIds = $film->getSimilarMovieIdsOrdered();

        return view('admin.films.form', compact('film', 'genres', 'services', 'countries', 'languages', 'productionHouses', 'themes', 'releaseCountries', 'existingReleases', 'allMovies', 'existingRelatedIds', 'existingSimilarIds'));
    }

    public function update(Request $request, $id)
    {
        $validated = $request->validate([
            'title' => 'required|string|max:255',
            'original_title' => 'nullable|string|max:255',
            'release_year' => 'required|integer|min:1800|max:' . (date('Y') + 10),
            'duration' => 'nullable|integer|min:1',
            'age_rating' => 'nullable|string|max:10',
            'lsf_rating' => 'nullable|in:' . implode(',', AgeRating::LSF_OPTIONS),
            'status' => 'required|in:draft,published',
            'synopsis' => 'nullable|string',
            'trailer_url' => 'nullable|url|max:500',
            'genres' => 'nullable|array',
            'genres.*' => 'exists:genres,id',
            'services' => 'nullable|array',
            'services.*' => 'exists:services,id',
            'countries' => 'nullable|array',
            'countries.*' => 'exists:countries,id',
            'languages' => 'nullable|array',
            'languages.*' => 'exists:languages,id',
            'production_houses' => 'nullable|array',
            'production_houses.*' => 'exists:production_houses,id',
            'themes' => 'nullable|array',
            'themes.*' => 'exists:themes,id',
            'releases' => 'nullable|array',
            'releases.*.type' => 'required|in:premiere,theatrical,streaming',
            'releases.*.country_code' => 'nullable|string|size:2',
            'releases.*.name' => 'nullable|string|max:255',
            'releases.*.release_date' => 'nullable|date',
            'related_movies' => 'nullable|array',
            'related_movies.*' => 'exists:movies,id',
            'similar_movies' => 'nullable|array',
            'similar_movies.*' => 'exists:movies,id',
        ]);

        $movie = Movie::findOrFail($id);
        $movie->update($validated);

        // Sync genres (delete old, add new)
        $movie->movieGenres()->delete();
        if ($request->has('genres')) {
            foreach ($request->genres as $genreId) {
                $movie->movieGenres()->create(['genre_id' => $genreId]);
            }
        }

        // Sync services without wiping the existing rows: rows the admin kept
        // keep their availability/country data and are marked manual; only
        // unchecked services are removed. A plain delete+recreate used to reset
        // every availability type on any film edit.
        $submittedServiceIds = collect($request->input('services', []))
            ->map(fn ($id) => (int) $id)
            ->unique()
            ->values();

        $movie->movieServices()
            ->whereNotIn('service_id', $submittedServiceIds->all())
            ->delete();

        foreach ($submittedServiceIds as $serviceId) {
            $movie->movieServices()->updateOrCreate(
                ['service_id' => $serviceId],
                ['source' => \App\Models\MovieService::SOURCE_MANUAL]
            );
        }

        // Sync countries (delete old, add new)
        $movie->movieCountries()->delete();
        if ($request->has('countries')) {
            foreach ($request->countries as $countryId) {
                $movie->movieCountries()->create(['country_id' => $countryId]);
            }
        }

        // Sync languages (delete old, add new)
        $movie->movieLanguages()->delete();
        if ($request->has('languages')) {
            foreach ($request->languages as $languageId) {
                $movie->movieLanguages()->create(['language_id' => $languageId]);
            }
        }

        // Sync production houses (delete old, add new)
        $movie->movieProductionHouses()->delete();
        if ($request->has('production_houses')) {
            foreach ($request->production_houses as $productionHouseId) {
                $movie->movieProductionHouses()->create(['production_house_id' => $productionHouseId]);
            }
        }

        // Sync themes (delete old, add new)
        $movie->movieThemes()->delete();
        if ($request->has('themes')) {
            foreach ($request->themes as $themeId) {
                $movie->movieThemes()->create(['theme_id' => $themeId]);
            }
        }

        // Editing NEVER creates/overwrites services automatically. The release
        // track only produces suggestions, shown as a banner on the detail page
        // and applied only when the admin clicks "Terapkan".
        $this->syncReleases($movie, $request->input('releases', []), autoCreateServices: false);

        $this->syncRelatedMovies($movie, $request->input('related_movies', []));
        $this->syncSimilarMovies($movie, $request->input('similar_movies', []));

        $suggestions = app(\App\Services\StreamingSyncService::class)->suggestions($movie->fresh());
        if (!empty($suggestions)) {
            return redirect(route('admin.films.show', $movie->id))
                ->with('success', 'Film berhasil diperbarui!');
        }

        return ReturnUrl::redirect($request, route('admin.films.index'))
            ->with('success', 'Film berhasil diperbarui!');
    }

    /**
     * Generic symmetric sync for related/similar pivot tables.
     */
    private function syncSymmetricMovies(Movie $movie, array $ids, string $table)
    {
        $ids = array_values(array_unique(array_map('intval', $ids)));
        $ids = array_filter($ids, fn($id) => $id !== (int) $movie->id && $id > 0);

        \Illuminate\Support\Facades\DB::table($table)
            ->where('movie_id', $movie->id)
            ->orWhere('related_movie_id', $movie->id)
            ->delete();

        foreach (array_values($ids) as $index => $relatedId) {
            $a = min((int) $movie->id, (int) $relatedId);
            $b = max((int) $movie->id, (int) $relatedId);
            \Illuminate\Support\Facades\DB::table($table)->insert([
                'movie_id' => $a,
                'related_movie_id' => $b,
                'sort_order' => $index,
                'created_at' => now(),
                'updated_at' => now(),
            ]);
        }
    }

    private function syncRelatedMovies(Movie $movie, array $relatedIds)
    {
        $this->syncSymmetricMovies($movie, $relatedIds, 'related_movies');
    }

    private function syncSimilarMovies(Movie $movie, array $similarIds)
    {
        $this->syncSymmetricMovies($movie, $similarIds, 'similar_movies');
    }

    /**
     * Sync movie_releases rows with a content diff inside a transaction:
     * rows whose content already exists keep their id/created_at/updated_at
     * untouched, rows missing from the submitted input are deleted, and only
     * genuinely new content is inserted. Empty/null country_code is stored
     * as NULL. Duplicate input keys collapse thanks to the unique index on
     * (movie_id, type, country_code, name, release_date). Rows without a
     * release_date are skipped (release dates are optional).
     */
    private function syncReleases(Movie $movie, array $releases, bool $autoCreateServices = false)
    {
        DB::transaction(function () use ($movie, $releases, $autoCreateServices) {
            $desired = [];
            foreach ($releases as $release) {
                $release = array_map('trim', $release);
                if (empty($release['release_date'])) {
                    continue;
                }
                $countryCode = ($release['country_code'] ?? '') !== '' ? $release['country_code'] : null;
                $type = $release['type'];
                $date = Carbon::parse($release['release_date'])->toDateString();
                $name = $type === 'theatrical' ? null : (trim($release['name'] ?? '') ?: null);
                $key = $type . '|' . strtoupper($countryCode ?? '') . '|' . ($name ?? '') . '|' . $date;
                if (!isset($desired[$key])) {
                    $desired[$key] = [
                        'row' => [
                            'movie_id' => $movie->id,
                            'type' => $type,
                            'country_code' => $countryCode,
                            'name' => $name,
                            'release_date' => $date,
                            'created_at' => now(),
                            'updated_at' => now(),
                        ],
                        'count' => 0,
                    ];
                }
                $desired[$key]['count']++;
            }

            $existingByKey = [];
            foreach ($movie->movieReleases()->lockForUpdate()->get() as $row) {
                $key = $row->type . '|' . strtoupper($row->country_code ?? '') . '|' . ($row->name ?? '') . '|' . ($row->release_date ? $row->release_date->toDateString() : '');
                $existingByKey[$key][] = $row->id;
            }

            $deleteIds = [];
            foreach ($existingByKey as $key => $ids) {
                $keep = min(count($ids), $desired[$key]['count'] ?? 0);
                foreach (array_slice($ids, $keep) as $id) {
                    $deleteIds[] = $id;
                }
            }
            if ($deleteIds) {
                $movie->movieReleases()->whereIn('id', $deleteIds)->delete();
            }

            foreach ($desired as $key => $entry) {
                $existingCount = count($existingByKey[$key] ?? []);
                for ($i = $existingCount; $i < $entry['count']; $i++) {
                    $movie->movieReleases()->insertOrIgnore($entry['row']);
                }
            }

            // Only a brand-new film may auto-create services from the release
            // track. On edit the caller passes false and the suggestions are
            // shown as a banner instead (nothing changes without a click).
            if ($autoCreateServices) {
                $unhandledStreaming = app(\App\Services\StreamingSyncService::class)->syncMovie($movie);
                if (!empty($unhandledStreaming)) {
                    session()->flash('streaming_warning', 'Streaming platform tidak dikenal (tidak disinkronkan): ' . implode(', ', $unhandledStreaming));
                }
            }
        });
    }

/**
     * Parse pasted release-date text into structured preview rows (AJAX).
     * Used by the "Import dari teks" modal in the film form.
     */
    public function parseReleases(Request $request)
    {
        $request->validate([
            'text' => 'required|string|max:20000',
        ]);

        $parser = new \App\Services\ReleaseDateParser();
        $result = $parser->parse($request->input('text', ''));

        return response()->json($result);
    }

    /**
     * TMDB search for the import/sync modals (AJAX).
     */
    public function tmdbSearch(Request $request)
    {
        $validated = $request->validate([
            'query' => 'required|string|min:1|max:200',
            'page' => 'nullable|integer|min:1',
        ]);

        try {
            $result = app(TmdbService::class)->searchMovies(
                $validated['query'],
                (int) ($validated['page'] ?? 1)
            );

            $tmdbIds = collect($result['results'])->pluck('tmdb_id')->filter()->all();
            $existing = Movie::whereIn('tmdb_id', $tmdbIds)
                ->get(['id', 'tmdb_id', 'title'])
                ->keyBy('tmdb_id');

            $results = collect($result['results'])->map(function ($item) use ($existing) {
                $local = $existing->get($item['tmdb_id']);
                $item['already_imported'] = (bool) $local;
                $item['local_movie_id'] = $local?->id;
                $item['local_title'] = $local?->title;

                return $item;
            })->values()->all();

            return response()->json([
                'success' => true,
                'results' => $results,
                'page' => $result['page'],
                'total_pages' => $result['total_pages'],
            ]);
        } catch (TmdbException $e) {
            return response()->json(['success' => false, 'message' => $e->getMessage()], 502);
        }
    }

    /**
     * TMDB detail preview (AJAX, never writes to the database).
     */
    public function tmdbPreview($tmdbId)
    {
        try {
            $details = app(TmdbService::class)->getMovieDetails((int) $tmdbId);
            $details['poster_count'] = count($details['images']['posters'] ?? []);
            $details['backdrop_count'] = count($details['images']['backdrops'] ?? []);
            // Preview only needs counts/primary URLs; the full image list is
            // large (can be hundreds) and is fetched again server-side on save.
            unset($details['images']);

            $existing = Movie::where('tmdb_id', (int) $tmdbId)->first(['id', 'title']);
            $details['already_imported'] = (bool) $existing;
            $details['local_movie_id'] = $existing?->id;
            $details['local_title'] = $existing?->title;

            return response()->json(['success' => true, 'movie' => $details]);
        } catch (TmdbException $e) {
            return response()->json(['success' => false, 'message' => $e->getMessage()], 502);
        }
    }

    /**
     * Create a new draft film from a TMDB preview (AJAX).
     * Services and age ratings are intentionally not filled.
     */
    public function tmdbImport(Request $request)
    {
        $validated = $request->validate([
            'tmdb_id' => 'required|integer|min:1',
        ]);
        $tmdbId = (int) $validated['tmdb_id'];

        $existing = Movie::where('tmdb_id', $tmdbId)->first();
        if ($existing) {
            return response()->json([
                'success' => false,
                'message' => 'Film "' . $existing->title . '" sudah ada di database.',
            ], 422);
        }

        try {
            $details = app(TmdbService::class)->getMovieDetails($tmdbId);
            $movie = app(TmdbMovieSyncService::class)->import($details, 'draft');

            $message = 'Film "' . $movie->title . '" berhasil diimpor dari TMDB dan disimpan sebagai draft. Lengkapi klasifikasi usia dan service secara manual.';
            session()->flash('success', $message);

            return response()->json([
                'success' => true,
                'message' => $message,
                'movie_id' => $movie->id,
                'redirect' => route('admin.films.edit', $movie->id),
            ]);
        } catch (TmdbException $e) {
            return response()->json(['success' => false, 'message' => $e->getMessage()], 502);
        } catch (\Illuminate\Database\QueryException $e) {
            $existing = Movie::where('tmdb_id', $tmdbId)->first();
            if ($existing) {
                return response()->json([
                    'success' => false,
                    'message' => 'Film "' . $existing->title . '" sudah ada di database.',
                ], 422);
            }
            report($e);

            return response()->json([
                'success' => false,
                'message' => 'Film gagal disimpan. Periksa kembali data lalu coba lagi.',
            ], 500);
        } catch (\Throwable $e) {
            report($e);

            return response()->json([
                'success' => false,
                'message' => 'Terjadi kesalahan saat menyimpan film dari TMDB. Coba lagi.',
            ], 500);
        }
    }

    /**
     * Fill only empty fields on an existing film from TMDB.
     */
    public function tmdbSync(Request $request, $id)
    {
        $validated = $request->validate([
            'tmdb_id' => 'nullable|integer|min:1',
            'include_media' => 'nullable|boolean',
        ]);
        $includeMedia = $request->has('include_media') ? $request->boolean('include_media') : true;
        $movie = Movie::findOrFail($id);
        $tmdbId = (int) ($movie->tmdb_id ?: ($validated['tmdb_id'] ?? 0));

        if ($tmdbId <= 0) {
            $message = 'Pilih film di TMDB terlebih dahulu sebelum sinkronisasi.';
            if ($request->expectsJson()) {
                return response()->json(['success' => false, 'message' => $message], 422);
            }

            return back()->withErrors(['tmdb' => $message]);
        }

        try {
            $details = app(TmdbService::class)->getMovieDetails($tmdbId);
            $filled = app(TmdbMovieSyncService::class)->sync($movie->fresh(), $details, $includeMedia);
            $message = empty($filled)
                ? 'Tidak ada field kosong yang perlu diisi dari TMDB.'
                : 'Sinkron TMDB selesai. Field terisi: ' . implode(', ', $filled) . '.';

            if ($request->expectsJson()) {
                session()->flash('success', $message);

                return response()->json([
                    'success' => true,
                    'message' => $message,
                    'filled' => $filled,
                    'redirect' => route('admin.films.edit', $movie->id),
                ]);
            }

            return redirect()->route('admin.films.edit', $movie->id)->with('success', $message);
        } catch (TmdbException $e) {
            if ($request->expectsJson()) {
                return response()->json(['success' => false, 'message' => $e->getMessage()], 502);
            }

            return back()->withErrors(['tmdb' => $e->getMessage()]);
        }
    }

    public function toggleStatus(Request $request, $id)
    {
        $movie = Movie::findOrFail($id);

        $newStatus = $movie->status === 'published' ? 'draft' : 'published';
        $movie->update(['status' => $newStatus]);

        return redirect(ReturnUrl::add(route('admin.films.show', $movie->id), ReturnUrl::fromRequest($request)))
            ->with('success', 'Film status berhasil diubah menjadi ' . ucfirst($newStatus) . '!');
    }

    public function duplicate(Request $request, $id)
    {
        $originalMovie = Movie::with([
            'movieGenres',
            'movieServices',
            'movieCountries',
            'movieLanguages',
            'movieProductionHouses',
            'movieThemes'
        ])->findOrFail($id);

        // Create duplicate movie
        $duplicateMovie = Movie::create([
            'title' => $originalMovie->title . ' (Copy)',
            'release_year' => $originalMovie->release_year,
            'duration' => $originalMovie->duration,
            'age_rating' => $originalMovie->age_rating,
            'lsf_rating' => $originalMovie->lsf_rating,
            'synopsis' => $originalMovie->synopsis,
            'status' => 'draft', // Always create as draft
        ]);

        // Duplicate genres
        foreach ($originalMovie->movieGenres as $mg) {
            $duplicateMovie->movieGenres()->create(['genre_id' => $mg->genre_id]);
        }

        // Duplicate services (keep availability + source so the copy behaves
        // exactly like the original instead of becoming an empty manual row).
        foreach ($originalMovie->movieServices as $ms) {
            $duplicateMovie->movieServices()->create([
                'service_id' => $ms->service_id,
                'availability_type' => $ms->availability_type,
                'release_date' => $ms->release_date,
                'is_coming_soon' => $ms->is_coming_soon,
                'source' => $ms->source,
            ]);
        }

        // Duplicate countries
        foreach ($originalMovie->movieCountries as $mc) {
            $duplicateMovie->movieCountries()->create(['country_id' => $mc->country_id]);
        }

        // Duplicate languages
        foreach ($originalMovie->movieLanguages as $ml) {
            $duplicateMovie->movieLanguages()->create(['language_id' => $ml->language_id]);
        }

        // Duplicate production houses
        foreach ($originalMovie->movieProductionHouses as $mph) {
            $duplicateMovie->movieProductionHouses()->create(['production_house_id' => $mph->production_house_id]);
        }

        // Duplicate themes
        foreach ($originalMovie->movieThemes as $mt) {
            $duplicateMovie->movieThemes()->create(['theme_id' => $mt->theme_id]);
        }

        return redirect(ReturnUrl::add(route('admin.films.edit', $duplicateMovie->id), ReturnUrl::fromRequest($request)))
            ->with('success', 'Film berhasil diduplikasi! Silakan edit dan simpan.');
    }

    public function destroy(Request $request, $id)
    {
        $movie = Movie::findOrFail($id);
        
        // Delete all media files
        foreach ($movie->movieMedia as $media) {
            if (\Storage::disk('public')->exists($media->media_path)) {
                \Storage::disk('public')->delete($media->media_path);
            }
        }

        // Delete movie (cascade will delete all relationships)
        $movie->delete();

        $return = ReturnUrl::resolve($request, route('admin.films.index'));

        return redirect(ReturnUrl::fitPage(
            $return,
            $this->filteredMovies(ReturnUrl::request($return))->count(),
            15
        ))->with('success', 'Film berhasil dihapus!');
    }

    public function castCrew($id)
    {
        $movie = Movie::with(['moviePersons.person', 'genres', 'movieMedia'])->findOrFail($id);
        
        // Get all cast (actors)
        $cast = $movie->moviePersons()->where('role_type', 'cast')->with('person')->get();
        
        // Get all crew (directors, writers, etc)
        $crew = $movie->moviePersons()->where('role_type', 'crew')->with('person')->get();
        
        // Person ids already linked to this movie (cast + crew), for picker markers
        $takenPersonIds = $movie->moviePersons()->pluck('person_id')->map(fn ($v) => (int) $v)->values()->all();

        return view('admin.films.cast-crew', compact('movie', 'cast', 'crew', 'takenPersonIds'));
    }

    public function reviews($id)
    {
        $movie = Movie::with(['reviews.user', 'ratings'])->findOrFail($id);
        
        $reviews = $movie->reviews()->with('user')->orderBy('created_at', 'desc')->get();
        
        // Calculate rating distribution from ratings table (0.5-5.0, 0.5 increments)
        $totalRatings = $movie->ratings->count();
        $ratingDistribution = [];
        for ($i = 5; $i >= 0.5; $i -= 0.5) {
            $count = $movie->ratings->where('rating', round($i, 1))->count();
            $percentage = $totalRatings > 0 
                ? ($count / $totalRatings) * 100 
                : 0;
            $ratingDistribution[number_format($i, 1)] = number_format($percentage, 1);
        }
        
        return view('admin.films.reviews', compact('movie', 'reviews', 'ratingDistribution'));
    }

    public function updateServices(Request $request, $id)
    {
        $movie = Movie::findOrFail($id);

        // ------------------------------------------------------------------
        // Validation: per enabled (service, type) block.
        // ------------------------------------------------------------------
        $errors = [];
        $validCountryIds = array_flip(Country::pluck('id')->all());

        if ($request->has('services')) {
            foreach ($request->services as $serviceId => $availabilityTypes) {
                if (!is_array($availabilityTypes)) {
                    continue;
                }
                foreach ($availabilityTypes as $availType => $data) {
                    if (!is_array($data) || !isset($data['enabled'])) {
                        continue;
                    }
                    $label = "Service ID {$serviceId} [{$availType}]";

                    // Availability type must resolve to the schema values
                    // (stream/rent/buy/theatrical); legacy/quoted input is normalized.
                    $postedType = \App\Models\MovieService::normalizeAvailabilityType(
                        $data['availability_type'] ?? $availType
                    );
                    if (!in_array($postedType, \App\Models\MovieService::AVAILABILITY_TYPES, true)) {
                        $errors[] = "{$label}: tipe availability tidak valid (harus stream, rent, buy, atau theatrical).";
                    }

                    // Type default: is_coming_soon must be 0/1 when present.
                    if (isset($data['is_coming_soon']) && !in_array((string) $data['is_coming_soon'], ['0', '1'], true)) {
                        $errors[] = "{$label}: Coming Soon harus bernilai 0 atau 1.";
                    }

                    // Type default: date format YYYY-MM-DD when filled.
                    if (!empty($data['release_date']) && !Carbon::hasFormat((string) $data['release_date'], 'Y-m-d')) {
                        $errors[] = "{$label}: format tanggal Available From tidak valid (YYYY-MM-DD).";
                    }

                    // Countries: must exist, no duplicates within this type.
                    $countryIds = array_map('intval', (array) ($data['countries'] ?? []));
                    if (count($countryIds) !== count(array_unique($countryIds))) {
                        $errors[] = "{$label}: negara tidak boleh duplikat dalam satu tipe.";
                    }
                    foreach (array_unique($countryIds) as $countryId) {
                        if (!isset($validCountryIds[$countryId])) {
                            $errors[] = "{$label}: negara (id {$countryId}) tidak valid.";
                        }
                    }

                    // Per-country overrides ("Atur manual"): only for selected countries.
                    foreach ((array) ($data['overrides'] ?? []) as $countryId => $override) {
                        $countryId = (int) $countryId;
                        if (!in_array($countryId, array_unique($countryIds), true)) {
                            $errors[] = "{$label}: override negara (id {$countryId}) harus negara yang dipilih pada tipe ini.";
                            continue;
                        }
                        if (!is_array($override)) {
                            $errors[] = "{$label}: data override negara (id {$countryId}) tidak valid.";
                            continue;
                        }
                        if (!array_key_exists('is_coming_soon', $override)
                            || !in_array((string) $override['is_coming_soon'], ['0', '1'], true)) {
                            $errors[] = "{$label} (negara {$countryId}): Coming Soon harus bernilai 0 atau 1.";
                        }
                        if (!empty($override['available_from']) && !Carbon::hasFormat((string) $override['available_from'], 'Y-m-d')) {
                            $errors[] = "{$label} (negara {$countryId}): format tanggal tidak valid (YYYY-MM-DD).";
                        }
                    }
                }
            }
        }

        if ($errors) {
            throw ValidationException::withMessages(['services' => implode(' ', $errors)]);
        }

        // ------------------------------------------------------------------
        // Save: delete + recreate. Tri-state invariant:
        //   override active  => is_coming_soon stored as 0/1 (non-NULL),
        //                       available_from from the override input (NULL = no date)
        //   no override      => is_coming_soon = NULL, available_from = NULL (inherit
        //                       both from the type default in movie_services)
        // ------------------------------------------------------------------
        // Landing hero "film baru": rows are recreated here, so the movies table
        // keeps one stamp, written only when the now-showing status really flips.
        $wasNowShowing = $movie->isNowShowingTheatrical();

        $movie->movieServices()->delete();
        $movie->movieServiceCountries()->delete();

        $streamingServiceIds = Service::where('type', 'streaming')->pluck('id')->flip()->all();

        if ($request->has('services')) {
            foreach ($request->services as $serviceId => $availabilityTypes) {
                if (!is_array($availabilityTypes)) {
                    continue;
                }
                foreach ($availabilityTypes as $availType => $data) {
                    if (!is_array($data) || !isset($data['enabled'])) {
                        continue;
                    }
                    $isComingSoon = isset($data['is_coming_soon']) && $data['is_coming_soon'] == '1' ? 1 : 0;
                    $releaseDate = !empty($data['release_date']) ? $data['release_date'] : null;
                    // Never trust the posted string: normalize to the stored
                    // lowercase schema value (this is where a stray "STREAM"
                    // used to be persisted verbatim).
                    $type = \App\Models\MovieService::normalizeAvailabilityType(
                        $data['availability_type'] ?? $availType
                    );

                    $movie->movieServices()->create([
                        'service_id' => $serviceId,
                        'availability_type' => $type,
                        'release_date' => $releaseDate,
                        'is_coming_soon' => $isComingSoon,
                        // Edited through the modal = admin-owned, never auto-overwritten.
                        'source' => \App\Models\MovieService::SOURCE_MANUAL,
                    ]);

                    // Sync countries for this availability type (streaming only).
                    if (!isset($streamingServiceIds[(int) $serviceId])) {
                        continue;
                    }
                    $countryIds = $data['countries'] ?? [];
                    foreach (array_unique(array_map('intval', (array) $countryIds)) as $countryId) {
                        if (!isset($validCountryIds[$countryId])) {
                            continue;
                        }
                        $override = $data['overrides'][$countryId] ?? null;
                        if (is_array($override)) {
                            $movie->movieServiceCountries()->create([
                                'service_id' => $serviceId,
                                'country_id' => $countryId,
                                'availability_type' => $type,
                                'available_from' => !empty($override['available_from']) ? $override['available_from'] : null,
                                'is_coming_soon' => $override['is_coming_soon'] == '1' ? 1 : 0,
                            ]);
                        } else {
                            $movie->movieServiceCountries()->create([
                                'service_id' => $serviceId,
                                'country_id' => $countryId,
                                'availability_type' => $type,
                                'available_from' => null,
                                'is_coming_soon' => null,
                            ]);
                        }
                    }
                }
            }
        }

        if ($wasNowShowing !== $movie->isNowShowingTheatrical()) {
            $movie->update(['now_showing_changed_at' => now()]);
        }

        return redirect(ReturnUrl::add(route('admin.films.show', $id), ReturnUrl::fromRequest($request)))
            ->with('success', 'Services updated successfully!');
    }

    public function storeProductionHouse(Request $request)
    {
        $request->validate(['name' => 'required|string|max:255']);

        $name = trim($request->name);
        $existing = ProductionHouse::whereRaw('LOWER(name) = ?', [mb_strtolower($name)])->first();
        if ($existing) {
            return response()->json(['success' => true, 'id' => $existing->id, 'name' => $existing->name, 'duplicate' => true]);
        }

        try {
            $house = ProductionHouse::create(['name' => $name]);
            return response()->json(['success' => true, 'id' => $house->id, 'name' => $house->name]);
        } catch (\Illuminate\Database\QueryException $e) {
            // Race condition: someone else inserted the same name just now.
            $existing = ProductionHouse::whereRaw('LOWER(name) = ?', [mb_strtolower($name)])->first();
            if ($existing) {
                return response()->json(['success' => true, 'id' => $existing->id, 'name' => $existing->name, 'duplicate' => true]);
            }
            throw $e;
        }
    }

    public function storeTheme(Request $request)
    {
        $request->validate(['name' => 'required|string|max:150']);

        $name = trim($request->name);
        $existing = Theme::whereRaw('LOWER(name) = ?', [mb_strtolower($name)])->first();
        if ($existing) {
            return response()->json(['success' => true, 'id' => $existing->id, 'name' => $existing->name, 'duplicate' => true]);
        }

        try {
            $theme = Theme::create(['name' => $name]);
            return response()->json(['success' => true, 'id' => $theme->id, 'name' => $theme->name]);
        } catch (\Illuminate\Database\QueryException $e) {
            // Race condition: someone else inserted the same name just now.
            $existing = Theme::whereRaw('LOWER(name) = ?', [mb_strtolower($name)])->first();
            if ($existing) {
                return response()->json(['success' => true, 'id' => $existing->id, 'name' => $existing->name, 'duplicate' => true]);
            }
            throw $e;
        }
    }
}
