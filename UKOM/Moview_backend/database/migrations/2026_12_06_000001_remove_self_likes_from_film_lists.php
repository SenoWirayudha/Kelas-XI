<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Support\Facades\DB;

/**
 * One-off cleanup for legacy data: remove likes a user gave to their own list.
 *
 * "Popularity" sorting counts film_list_likes on the fly, so deleting the rows
 * is enough to correct every like_count immediately (there is no cached column).
 */
return new class extends Migration
{
    public function up(): void
    {
        // Portable across MySQL/SQLite: collect ids first, then delete by id.
        $selfLikedIds = DB::table('film_list_likes')
            ->join('film_lists', 'film_lists.id', '=', 'film_list_likes.film_list_id')
            ->whereColumn('film_list_likes.user_id', '=', 'film_lists.user_id')
            ->pluck('film_list_likes.id');

        if ($selfLikedIds->isNotEmpty()) {
            foreach ($selfLikedIds->chunk(500) as $chunk) {
                DB::table('film_list_likes')->whereIn('id', $chunk->all())->delete();
            }
        }
    }

    public function down(): void
    {
        // Intentionally irreversible: restoring self-likes would reintroduce
        // invalid data and distort Popularity sorting.
    }
};
