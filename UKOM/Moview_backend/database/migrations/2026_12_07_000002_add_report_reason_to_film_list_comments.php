<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

/**
 * Report reason for FILM LIST COMMENTS (the comments on a list in Your List /
 * List By). Kept separate from the review-comment migration on purpose: each
 * reportable table has its own file, so one can be re-run without touching the
 * others.
 *
 * Guarded with hasColumn so it is safe to run even if a column already exists.
 */
return new class extends Migration
{
    private string $table = 'film_list_comments';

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
