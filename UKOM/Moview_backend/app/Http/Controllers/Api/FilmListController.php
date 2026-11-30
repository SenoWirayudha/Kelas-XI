<?php

namespace App\Http\Controllers\Api;

use App\Http\Controllers\Controller;
use App\Models\Movie;
use App\Support\PaginatesList;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\DB;

class FilmListController extends Controller
{
    use PaginatesList;

    public function getFilterOptions()
    {
        try {
            $genres = DB::table('genres')->orderBy('name')->pluck('name')->filter()->values();
            $countries = DB::table('countries')->orderBy('name')->pluck('name')->filter()->values();
            $languages = DB::table('languages')->orderBy('name')->pluck('name')->filter()->values();
            $themes = DB::table('themes')->orderBy('name')->pluck('name')->filter()->values();
            $productionHouses = DB::table('production_houses')->orderBy('name')->pluck('name')->filter()->values();

            return response()->json([
                'success' => true,
                'data' => [
                    'genres' => $genres,
                    'countries' => $countries,
                    'languages' => $languages,
                    'themes' => $themes,
                    'production_houses' => $productionHouses,
                ],
            ]);
        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Error fetching filter options: ' . $e->getMessage(),
            ], 500);
        }
    }

    public function getFilmsByCategory(Request $request)
    {
        $type  = $request->input('type');  // genre, production_house, country, language, theme, year
        $value = $request->input('value');

        try {
            $query = DB::table('movies');

            switch ($type) {
                case 'genre':
                    $query->join('movie_genres', 'movies.id', '=', 'movie_genres.movie_id')
                          ->join('genres', 'movie_genres.genre_id', '=', 'genres.id')
                          ->where('genres.name', $value);
                    break;

                case 'production_house':
                    $query->join('movie_production_houses', 'movies.id', '=', 'movie_production_houses.movie_id')
                          ->join('production_houses', 'movie_production_houses.production_house_id', '=', 'production_houses.id')
                          ->where('production_houses.name', $value);
                    break;

                case 'country':
                    $query->join('movie_countries', 'movies.id', '=', 'movie_countries.movie_id')
                          ->join('countries', 'movie_countries.country_id', '=', 'countries.id')
                          ->where('countries.name', $value);
                    break;

                case 'language':
                    $query->join('movie_languages', 'movies.id', '=', 'movie_languages.movie_id')
                          ->join('languages', 'movie_languages.language_id', '=', 'languages.id')
                          ->where('languages.name', $value);
                    break;

                case 'theme':
                    $query->join('movie_themes', 'movies.id', '=', 'movie_themes.movie_id')
                          ->join('themes', 'movie_themes.theme_id', '=', 'themes.id')
                          ->where('themes.name', $value);
                    break;

                case 'year':
                    // `movies.release_year` is the year the admin entered — the same value
                    // every card, list and detail screen displays. Filtering on the derived
                    // primary release date (earliest premiere/theatrical/streaming row)
                    // dropped films whose release rows sit in another year, e.g. a 2001 film
                    // with a 2002 theatrical row, or a classic with a festival screening
                    // decades later.
                    $query->where('movies.release_year', (int) $value);
                    break;

                default:
                    return response()->json([
                        'success' => false,
                        'message' => 'Invalid category type'
                    ], 400);
            }

            $moviesQuery = $query->select(
                'movies.id',
                'movies.title',
                'movies.release_year',
                'movies.duration',
                'movies.default_poster_path',
                DB::raw('(SELECT COUNT(*) FROM ratings WHERE ratings.film_id = movies.id) AS watched_count'),
                DB::raw(Movie::primaryReleaseDateSql() . ' AS primary_release_date')
            )
            ->distinct()
            ->orderByDesc('watched_count');

            $paginated = $this->paginateList($request, $moviesQuery);
            $movies = $paginated ? $paginated['items'] : $moviesQuery->get();

            $moviesWithDetails = $movies->map(function ($movie) {
                $genres = DB::table('movie_genres')
                    ->join('genres', 'movie_genres.genre_id', '=', 'genres.id')
                    ->where('movie_genres.movie_id', $movie->id)
                    ->pluck('genres.name')
                    ->toArray();

                $countries = DB::table('movie_countries')
                    ->join('countries', 'movie_countries.country_id', '=', 'countries.id')
                    ->where('movie_countries.movie_id', $movie->id)
                    ->pluck('countries.name')
                    ->toArray();

                $languages = DB::table('movie_languages')
                    ->join('languages', 'movie_languages.language_id', '=', 'languages.id')
                    ->where('movie_languages.movie_id', $movie->id)
                    ->pluck('languages.name')
                    ->toArray();

                $themes = DB::table('movie_themes')
                    ->join('themes', 'movie_themes.theme_id', '=', 'themes.id')
                    ->where('movie_themes.movie_id', $movie->id)
                    ->pluck('themes.name')
                    ->toArray();

                $avgRating = DB::table('reviews')
                    ->where('film_id', $movie->id)
                    ->avg('rating') ?? 0;

                $productionHouses = DB::table('movie_production_houses')
                    ->join('production_houses', 'movie_production_houses.production_house_id', '=', 'production_houses.id')
                    ->where('movie_production_houses.movie_id', $movie->id)
                    ->pluck('production_houses.name')
                    ->filter()
                    ->values()
                    ->toArray();

                $rawPath = $movie->default_poster_path ?? null;
                $posterUrl = null;
                if ($rawPath) {
                    $posterUrl = str_starts_with($rawPath, 'http')
                        ? $rawPath
                        : "http://10.0.2.2:8000/storage/{$rawPath}";
                }

                return [
                    'id'             => $movie->id,
                    'title'          => $movie->title,
                    'year'           => $movie->release_year,
                    'poster_path'    => $posterUrl,
                    'genres'         => $genres,
                    'countries'      => $countries,
                    'languages'      => $languages,
                    'themes'         => $themes,
                    'average_rating' => round($avgRating, 1),
                    'duration'       => $movie->duration !== null ? $movie->duration . 'm' : null,
                    'production_houses' => $productionHouses,
                    'watched_count'  => (int)$movie->watched_count,
                    'primary_release_date' => $movie->primary_release_date,
                ];
            });

            $payload = [
                'success' => true,
                'data'    => $moviesWithDetails
            ];
            if ($paginated) {
                $payload['pagination'] = $paginated['pagination'];
            }

            return response()->json($payload);

        } catch (\Exception $e) {
            return response()->json([
                'success' => false,
                'message' => 'Error fetching films: ' . $e->getMessage()
            ], 500);
        }
    }
}
