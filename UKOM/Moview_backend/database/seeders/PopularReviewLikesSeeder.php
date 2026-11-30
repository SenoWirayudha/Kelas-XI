<?php

namespace Database\Seeders;

use Carbon\Carbon;
use Illuminate\Database\Seeder;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\Hash;
use Illuminate\Support\Str;

/**
 * Meramaikan 2 review lewat LIKE saja supaya masuk Home > tab Review.
 *
 * Home > tab Review memanggil dua endpoint:
 *   - GET /api/v1/popular-reviews            -> section "Popular this week"
 *   - GET /api/v1/home/reviews-from-friends -> section "New from friends"
 *
 * "Popular this week" (MovieApiController::popularReviews):
 *   - reviews.status = 'published', user aktif
 *   - hanya review dengan minimal 1 like yang created_at-nya 7 hari terakhir
 *   - urut jumlah like 7 hari terakhir DESC, maksimal 10 review
 * Jadi yang menentukan populer = created_at LIKE (bukan created_at review).
 * Seeder ini menaruh semua like di dalam 7 hari terakhir, hanya menambah baris
 * di tabel review_likes (tanpa komentar, tanpa user_activities, tanpa notifications).
 *
 * Jalankan: php artisan db:seed --class=PopularReviewLikesSeeder
 *
 * Like hanya dari AKUN YANG SUDAH ADA (tanpa akun dummy), supaya tetap wajar
 * untuk database yang jumlah user-nya sedikit.
 *
 * Aturan yang dijaga:
 *   - idempotent: dijalankan 2x tidak menggandakan like/akun
 *   - like unik per user (unique index review_id+user_id) dan bukan penulisnya
 *   - created_at like disebar di 7 hari terakhir sampai sekarang, tidak di masa depan
 *   - akun dummy ditandai prefix username "seed_" + email @seed.moview.local
 */
class PopularReviewLikesSeeder extends Seeder
{
    /**
     * Target review + porsi akun yang dipakai untuk like.
     * likes_ratio 1.0 = semua akun yang ada (kecuali penulis review).
     * Review "Sen" sengaja lebih tinggi dari "ais".
     */
    private const TARGETS = [
        [
            'label' => 'Sen',
            'movie' => 'Farewell My Concubine',
            'username' => 'Sen',
            'rating' => 5.0,
            'status' => 'published',
            'date' => '2026-08-18',   // tanggal review (created_at & watched_at)
            'likes_ratio' => 1.0,
        ],
        [
            'label' => 'ais',
            'movie' => 'A Sad and Beautiful World',
            'username' => 'ais',
            'rating' => 5.0,
            'status' => 'published',
            'date' => '2026-11-30',
            'likes_ratio' => 0.75,
        ],
    ];

    /** Pakai akun dummy kalau akun existing tidak cukup (sekarang: tidak). */
    private const USE_DUMMY_ACCOUNTS = false;

    /** Jumlah akun dummy yang dibuat pada run ini. */
    private int $dummyCreatedThisRun = 0;

    private const DUMMY_PREFIX = 'seed_';
    private const DUMMY_EMAIL_DOMAIN = 'seed.moview.local';

    private const WORD_A = [
        'senja', 'hujan', 'langit', 'kopi', 'buku', 'jalan', 'kota', 'laut', 'gunung',
        'angin', 'malam', 'pagi', 'cerita', 'film', 'lampu', 'bunga', 'awan', 'pantai',
        'hutan', 'lagu', 'bintang', 'cermin', 'jendela', 'sepeda', 'kamera', 'taman',
        'pasar', 'warung', 'kereta', 'pelangi', 'daun', 'batu', 'api', 'embun', 'salju',
        'gema', 'rindu', 'sunyi', 'petir', 'samudra',
    ];

    private const WORD_B = [
        'pagi', 'malam', 'senja', 'biru', 'merah', 'hijau', 'kelabu', 'kecil', 'jauh',
        'dekat', 'diam', 'liar', 'hangat', 'dingin', 'pertama', 'terakhir', 'sore',
        'subuh', 'bulan', 'bintang',
    ];

    public function run(): void
    {
        $now = Carbon::now();
        $targets = $this->resolveTargets();

        // --- 1. Jumlah like = sebagian/semua akun existing (kecuali penulis review) ---
        $realUserIds = DB::table('users')->orderBy('id')->pluck('id')->all();

        foreach ($targets as $i => $t) {
            $available = array_values(array_diff($realUserIds, [$t['author_id']]));
            $likes = (int) floor(count($available) * $t['likes_ratio']);

            $targets[$i]['likes'] = max(1, min(count($available), $likes));
            $targets[$i]['need_from_dummy'] = self::USE_DUMMY_ACCOUNTS
                ? max(0, $targets[$i]['likes'] - count($available))
                : 0;
        }

        // Review "Sen" harus tetap lebih tinggi dari "ais".
        if ($targets[0]['likes'] <= $targets[1]['likes']) {
            throw new \RuntimeException('Jumlah like target pertama harus lebih tinggi dari target kedua.');
        }

        $this->assertLikesBeatTopReview($targets, $now);

        $dummyIds = self::USE_DUMMY_ACCOUNTS
            ? $this->ensureDummyUsers(max(array_column($targets, 'need_from_dummy')))
            : [];

        // --- 2. Sebar like per review ---
        foreach ($targets as $t) {
            $pool = array_values(array_diff(
                array_merge($realUserIds, $dummyIds),
                [$t['author_id']]
            ));

            if (count($pool) < $t['likes']) {
                throw new \RuntimeException(
                    "Akun tidak cukup untuk review #{$t['review_id']}: butuh {$t['likes']}, tersedia " . count($pool)
                );
            }

            $likerIds = array_slice($pool, 0, $t['likes']);

            $existing = DB::table('review_likes')
                ->where('review_id', $t['review_id'])
                ->pluck('user_id')
                ->all();

            $newIds = array_values(array_diff($likerIds, $existing));

            // Waktu like tiap akun: setelah review dibuat DAN setelah akun itu bergabung.
            $joinedAt = $newIds === []
                ? []
                : DB::table('users')->whereIn('id', $newIds)->pluck('joined_at', 'id')->all();
            $timestamps = $this->likeTimestamps($t['review_id'], $t['review_created_at'], $newIds, $joinedAt, $now);

            $rows = [];
            foreach ($newIds as $userId) {
                $rows[] = [
                    'review_id' => $t['review_id'],
                    'user_id' => $userId,
                    'created_at' => $timestamps[$userId],
                    'updated_at' => $timestamps[$userId],
                ];
            }

            if ($rows !== []) {
                // insertOrIgnore + unique (review_id, user_id) => aman dijalankan ulang.
                DB::table('review_likes')->insertOrIgnore($rows);
            }

            // Like yang sudah ada tapi created_at-nya di luar 7 hari terakhir
            // dipindahkan ke dalam jendela "Popular this week".
            $moved = $this->normalizeLikeWindow($t['review_id'], $t['review_created_at'], $now);

            $total = DB::table('review_likes')->where('review_id', $t['review_id'])->count();
            $comments = DB::table('review_comments')->where('review_id', $t['review_id'])->count();
            $weekly = DB::table('review_likes')
                ->where('review_id', $t['review_id'])
                ->where('created_at', '>=', $now->copy()->subDays(7))
                ->count();

            $this->command?->info(sprintf(
                'Review #%d (%s / %s): +%d like baru, %d created_at dirapikan, total %d like (%d di 7 hari terakhir)',
                $t['review_id'],
                $t['label'],
                $t['movie'],
                count($rows),
                $moved,
                $total,
                $weekly
            ));
        }

        // --- 3. Counter: tabel reviews tidak punya kolom likes_count ---
        // Jumlah like selalu dihitung langsung dari review_likes (subquery/withCount),
        // jadi tidak ada counter yang perlu disinkronkan. Kalau nanti ada kolom
        // likes_count, isi dengan:
        // UPDATE reviews r SET likes_count = (SELECT COUNT(*) FROM review_likes rl WHERE rl.review_id = r.id)

        $dummyTotal = DB::table('users')->where('username', 'like', self::DUMMY_PREFIX . '%')->count();
        $this->command?->info(sprintf(
            'Akun dummy bertanda "%s" / @%s: %d akun total, %d dibuat pada run ini.',
            self::DUMMY_PREFIX,
            self::DUMMY_EMAIL_DOMAIN,
            $dummyTotal,
            $this->dummyCreatedThisRun
        ));
    }

    /**
     * Cari review target di database. Berhenti kalau tidak ketemu atau duplikat.
     */
    private function resolveTargets(): array
    {
        $resolved = [];

        foreach (self::TARGETS as $t) {
            $rows = DB::table('reviews')
                ->join('movies', 'movies.id', '=', 'reviews.film_id')
                ->join('users', 'users.id', '=', 'reviews.user_id')
                ->where('movies.title', $t['movie'])
                ->where('users.username', $t['username'])
                ->where('reviews.status', $t['status'])
                ->whereBetween('reviews.rating', [$t['rating'] - 0.001, $t['rating'] + 0.001])
                ->whereDate('reviews.created_at', $t['date'])
                ->select('reviews.id', 'reviews.user_id', 'reviews.created_at', 'movies.title')
                ->get();

            if ($rows->isEmpty()) {
                throw new \RuntimeException(
                    "Review target tidak ditemukan: \"{$t['movie']}\" oleh \"{$t['username']}\" "
                    . "rating {$t['rating']} status {$t['status']} tanggal {$t['date']}. Seeder dihentikan."
                );
            }

            if ($rows->count() > 1) {
                throw new \RuntimeException(
                    "Duplikat review target: \"{$t['movie']}\" oleh \"{$t['username']}\" tanggal {$t['date']} "
                    . 'ada ' . $rows->count() . ' baris (id: ' . $rows->pluck('id')->implode(', ') . '). Seeder dihentikan.'
                );
            }

            $row = $rows->first();
            $resolved[] = $t + [
                'review_id' => (int) $row->id,
                'author_id' => (int) $row->user_id,
                'review_created_at' => Carbon::parse($row->created_at),
            ];
        }

        // Review "Sen" harus lebih tinggi dari "ais".
        // (dicek lagi di run() setelah jumlah like dihitung dari jumlah user)

        return $resolved;
    }

    /**
     * Pastikan angka like kedua target melewati review teratas saat ini
     * (skor = like + komentar, hanya review 7 hari terakhir sesuai endpoint).
     */
    private function assertLikesBeatTopReview(array $targets, Carbon $now): void
    {
        $targetIds = array_column($targets, 'review_id');
        $likeSql = '(SELECT COUNT(*) FROM review_likes rl WHERE rl.review_id = reviews.id)';
        $commentSql = '(SELECT COUNT(*) FROM review_comments rc WHERE rc.review_id = reviews.id)';

        $top = DB::table('reviews')
            ->where('status', 'published')
            ->where('created_at', '>=', $now->copy()->subDays(7))
            ->whereNotIn('id', $targetIds)
            ->selectRaw("id, $likeSql + $commentSql as score")
            ->orderByRaw("$likeSql + $commentSql DESC")
            ->first();

        $topScore = $top ? (int) $top->score : 0;

        $this->command?->info('Skor review teratas di jendela 7 hari (selain target): ' . $topScore
            . ($top ? " (review #{$top->id})" : ' (belum ada)'));

        foreach ($targets as $t) {
            if ($t['likes'] <= $topScore) {
                throw new \RuntimeException(
                    "Like untuk review #{$t['review_id']} ({$t['likes']}) belum melewati review teratas "
                    . "(skor {$topScore}). Naikkan angka 'likes' di seeder lalu jalankan ulang."
                );
            }
        }
    }

    /**
     * Buat (atau pakai ulang) akun dummy bertanda "seed_" sebanyak yang dibutuhkan.
     * Semua insert langsung ke tabel, jadi tidak memicu notifikasi/activity apa pun.
     *
     * @return int[] id akun dummy
     */
    private function ensureDummyUsers(int $needed): array
    {
        $ids = [];
        $created = 0;

        foreach ($this->dummyUsernames($needed) as $username) {
            $existing = DB::table('users')->where('username', $username)->first();
            if ($existing) {
                $ids[] = (int) $existing->id;
                continue;
            }

            $id = DB::table('users')->insertGetId([
                'username' => $username,
                'email' => $username . '@' . self::DUMMY_EMAIL_DOMAIN,
                // password acak: akun dummy tidak bisa dipakai login.
                'password' => Hash::make(Str::random(48)),
                'role' => 'user',
                'status' => 'active',
                'joined_at' => Carbon::now(),
                'created_at' => Carbon::now(),
                'updated_at' => Carbon::now(),
                'is_official' => false,
            ]);

            DB::table('user_profiles')->insert([
                'user_id' => $id,
                'display_name' => Str::headline(Str::after($username, self::DUMMY_PREFIX)),
                'created_at' => Carbon::now(),
                'updated_at' => Carbon::now(),
            ]);

            $ids[] = (int) $id;
            $created++;
        }

        $this->dummyCreatedThisRun = $created;

        if ($created > 0) {
            $this->command?->info("Dibuat {$created} akun dummy baru.");
        }

        return $ids;
    }

    /**
     * Username dummy natural dan deterministik: seed_<kata><kata>.
     *
     * @return string[]
     */
    private function dummyUsernames(int $needed): array
    {
        $names = [];
        $used = [];
        $aCount = count(self::WORD_A);

        for ($i = 0; count($names) < $needed && $i < 10000; $i++) {
            $name = self::DUMMY_PREFIX
                . self::WORD_A[$i % $aCount]
                . self::WORD_B[intdiv($i, $aCount) % count(self::WORD_B)];

            if (isset($used[$name])) {
                continue;
            }

            $used[$name] = true;
            $names[] = $name;
        }

        return $names;
    }

    /**
     * Jendela waktu like = 7 hari terakhir (dasar "Popular this week"),
     * bukan sejak tanggal review. Like tetap tidak boleh lebih awal dari
     * review dibuat maupun dari joined_at akunnya, dan tidak di masa depan.
     */
    private function likeWindow(Carbon $reviewCreatedAt, Carbon $now): array
    {
        $start = $now->copy()->subDays(7)->addMinutes(5);
        $reviewStart = $reviewCreatedAt->copy()->addMinutes(5);
        if ($reviewStart->greaterThan($start)) {
            $start = $reviewStart;
        }

        $end = $now->copy()->subMinute();
        if ($end->lessThanOrEqualTo($start)) {
            $start = $reviewCreatedAt->copy();
            $end = $now->copy();
        }
        if ($end->lessThanOrEqualTo($start)) {
            $start = $reviewCreatedAt->copy();
        }

        return [$start, $end];
    }

    /**
     * Waktu like per akun: di dalam jendela 7 hari terakhir, setelah review dibuat,
     * setelah akun bergabung, disebar merata + jitter deterministik supaya tidak
     * menumpuk di satu jam.
     *
     * @param  int[]  $likerIds  urutan liker (deterministik)
     * @param  array<int,string>  $joinedAt  map user_id => joined_at
     * @return array<int,string> map user_id => "Y-m-d H:i:s"
     */
    private function likeTimestamps(
        int $reviewId,
        Carbon $reviewCreatedAt,
        array $likerIds,
        array $joinedAt,
        Carbon $now
    ): array {
        $count = count($likerIds);
        if ($count === 0) {
            return [];
        }

        [$windowStart, $windowEnd] = $this->likeWindow($reviewCreatedAt, $now);

        $result = [];

        foreach ($likerIds as $i => $userId) {
            $joined = isset($joinedAt[$userId]) ? Carbon::parse($joinedAt[$userId]) : $windowStart;
            $from = $windowStart->copy();
            if ($joined->copy()->addMinute()->greaterThan($from)) {
                $from = $joined->copy()->addMinute();
            }

            $span = $windowEnd->getTimestamp() - $from->getTimestamp();
            if ($span <= 0) {
                $result[$userId] = $windowEnd->format('Y-m-d H:i:s');
                continue;
            }

            // Posisi merata (0..1) per liker + jitter deterministik.
            $position = ($i + 1) / ($count + 1);
            $jitterMax = (int) min(4 * 3600, max(0, $span / 12));
            $jitter = $jitterMax > 0
                ? (crc32($reviewId . ':' . $userId) % ($jitterMax * 2 + 1)) - $jitterMax
                : 0;

            $ts = (int) round($from->getTimestamp() + $span * $position) + $jitter;
            $ts = max($from->getTimestamp(), min($windowEnd->getTimestamp(), $ts));

            $result[$userId] = Carbon::createFromTimestamp($ts, config('app.timezone'))
                ->format('Y-m-d H:i:s');
        }

        return $result;
    }

    /**
     * Pindahkan like yang created_at-nya di luar 7 hari terakhir ke dalam jendela.
     * Idempotent: kalau semua sudah di dalam jendela, tidak ada baris yang diubah.
     *
     * @return int jumlah baris yang diperbaiki
     */
    private function normalizeLikeWindow(int $reviewId, Carbon $reviewCreatedAt, Carbon $now): int
    {
        [$windowStart, $windowEnd] = $this->likeWindow($reviewCreatedAt, $now);

        $rows = DB::table('review_likes')
            ->where('review_id', $reviewId)
            ->where(function ($query) use ($windowStart, $windowEnd) {
                $query->whereNull('created_at')
                    ->orWhere('created_at', '<', $windowStart->toDateTimeString())
                    ->orWhere('created_at', '>', $windowEnd->toDateTimeString());
            })
            ->orderBy('id')
            ->get(['id']);

        $count = $rows->count();
        if ($count === 0) {
            return 0;
        }

        $startTs = $windowStart->getTimestamp();
        $endTs = max($startTs, $windowEnd->getTimestamp());
        $span = $endTs - $startTs;

        foreach ($rows as $i => $row) {
            $position = ($i + 1) / ($count + 1);
            $jitterMax = (int) min(2 * 3600, max(0, $span / 12));
            $jitter = $jitterMax > 0
                ? (crc32($reviewId . ':fix:' . $row->id) % ($jitterMax * 2 + 1)) - $jitterMax
                : 0;

            $ts = (int) round($startTs + $span * $position) + $jitter;
            $ts = max($startTs, min($endTs, $ts));
            $stamp = Carbon::createFromTimestamp($ts, config('app.timezone'))->format('Y-m-d H:i:s');

            DB::table('review_likes')->where('id', $row->id)->update([
                'created_at' => $stamp,
                'updated_at' => $stamp,
            ]);
        }

        return $count;
    }
}
