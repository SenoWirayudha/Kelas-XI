<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    public function up(): void
    {
        Schema::table('movie_media', function (Blueprint $table) {
            $table->string('tmdb_path', 255)->nullable()->after('media_path');
            $table->string('image_hash', 64)->nullable()->after('tmdb_path');
        });
    }

    public function down(): void
    {
        Schema::table('movie_media', function (Blueprint $table) {
            $table->dropColumn(['tmdb_path', 'image_hash']);
        });
    }
};
