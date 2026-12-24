<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    public function up(): void
    {
        Schema::create('film_programs', function (Blueprint $table) {
            $table->id();
            $table->string('name');
            $table->string('cinema_network')->nullable();
            $table->text('description')->nullable();
            $table->timestamps();
        });

        Schema::create('film_program_movie', function (Blueprint $table) {
            $table->unsignedBigInteger('film_program_id');
            $table->unsignedBigInteger('movie_id');
            $table->primary(['film_program_id', 'movie_id']);
            $table->foreign('film_program_id')->references('id')->on('film_programs')->onDelete('cascade');
            $table->foreign('movie_id')->references('id')->on('movies')->onDelete('cascade');
        });
    }

    public function down(): void
    {
        Schema::dropIfExists('film_program_movie');
        Schema::dropIfExists('film_programs');
    }
};
