<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    /**
     * Likes for film lists (used by the "Liked" tab and the popularity sort
     * on the Lists screen of a film).
     */
    public function up(): void
    {
        Schema::create('film_list_likes', function (Blueprint $table) {
            $table->id();
            $table->foreignId('film_list_id')->constrained('film_lists')->cascadeOnDelete();
            $table->foreignId('user_id')->constrained()->cascadeOnDelete();
            $table->timestamps();

            $table->unique(['film_list_id', 'user_id'], 'unique_film_list_user_like');
            $table->index('film_list_id');
            $table->index('user_id');
        });
    }

    public function down(): void
    {
        Schema::dropIfExists('film_list_likes');
    }
};
