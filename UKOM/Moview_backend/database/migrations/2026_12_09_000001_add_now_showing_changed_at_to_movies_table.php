<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

/**
 * Landing hero "film baru": when a film's now-showing status last changed.
 *
 * movie_services rows are deleted + recreated on every services save (and that
 * table has no maintained timestamps), while movies.updated_at moves on any
 * edit. So the status change gets its own stamp, written by the admin services
 * save only when the computed now-showing status really flips.
 */
return new class extends Migration
{
    public function up(): void
    {
        Schema::table('movies', function (Blueprint $table) {
            $table->timestamp('now_showing_changed_at')->nullable()->after('status');
            $table->index('now_showing_changed_at');
        });
    }

    public function down(): void
    {
        Schema::table('movies', function (Blueprint $table) {
            $table->dropIndex(['now_showing_changed_at']);
            $table->dropColumn('now_showing_changed_at');
        });
    }
};
