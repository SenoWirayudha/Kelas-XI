<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

/**
 * Report reason for REVIEW COMMENTS.
 *
 * When a user reports a comment, the app sends the reason code picked in the
 * report sheet ("spam", "harassment", "adult", "spoiler", "misinformation",
 * "other") plus an optional free-text detail. Both are nullable: rows flagged
 * before this feature have no reason and the admin shows "Tidak ada alasan".
 *
 * Guarded with hasColumn so it is safe to run even if a column already exists.
 */
return new class extends Migration
{
    private string $table = 'review_comments';

    public function up(): void
    {
        Schema::table($this->table, function (Blueprint $table) {
            if (!Schema::hasColumn($this->table, 'report_reason')) {
                $table->string('report_reason', 50)->nullable();
            }
            if (!Schema::hasColumn($this->table, 'report_detail')) {
                $table->string('report_detail', 300)->nullable();
            }
        });
    }

    public function down(): void
    {
        Schema::table($this->table, function (Blueprint $table) {
            $columns = [];
            if (Schema::hasColumn($this->table, 'report_reason')) {
                $columns[] = 'report_reason';
            }
            if (Schema::hasColumn($this->table, 'report_detail')) {
                $columns[] = 'report_detail';
            }
            if ($columns !== []) {
                $table->dropColumn($columns);
            }
        });
    }
};
