<?php

namespace App\Support;

use Illuminate\Support\Facades\Schema;

/**
 * Guard for the `report_reason` / `report_detail` columns.
 *
 * Those columns come from these migrations (one per reportable table):
 *   database/migrations/2026_12_07_000001_add_report_reason_to_review_comments.php
 *   database/migrations/2026_12_07_000002_add_report_reason_to_film_list_comments.php
 *   database/migrations/2026_12_07_000003_add_report_reason_to_reviews.php
 *
 * Until they are run, the admin panel and the API must keep working: reporting
 * still flags the content, the admin pages just do not show a reason yet (and a
 * warning banner plus a log line point at the pending migration).
 */
class ReportColumns
{
    /** table name => columns exist (checked once per request). */
    private static array $cache = [];

    public static function exist(string $table): bool
    {
        if (!array_key_exists($table, self::$cache)) {
            try {
                self::$cache[$table] = Schema::hasColumn($table, 'report_reason')
                    && Schema::hasColumn($table, 'report_detail');
            } catch (\Throwable $e) {
                // Unknown table / connection problem: treat as "not available".
                self::$cache[$table] = false;
            }

            if (!self::$cache[$table]) {
                // Never fail silently: a report stored without its reason is the
                // symptom of a pending migration, not of a broken client.
                \Illuminate\Support\Facades\Log::warning(
                    "ReportColumns: {$table} has no report_reason/report_detail columns. "
                    . 'Run `php artisan migrate` so report reasons are stored.'
                );
            }
        }

        return self::$cache[$table];
    }
}
