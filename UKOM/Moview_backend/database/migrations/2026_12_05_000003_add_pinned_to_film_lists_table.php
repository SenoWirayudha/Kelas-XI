<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    /**
     * Pinned lists: at most 2 per user, shown on the profile screen.
     */
    public function up(): void
    {
        Schema::table('film_lists', function (Blueprint $table) {
            $table->boolean('is_pinned')->default(false)->after('visibility');
            $table->timestamp('pinned_at')->nullable()->after('is_pinned');
            $table->index(['user_id', 'is_pinned']);
        });
    }

    public function down(): void
    {
        Schema::table('film_lists', function (Blueprint $table) {
            $table->dropIndex(['user_id', 'is_pinned']);
            $table->dropColumn(['is_pinned', 'pinned_at']);
        });
    }
};
