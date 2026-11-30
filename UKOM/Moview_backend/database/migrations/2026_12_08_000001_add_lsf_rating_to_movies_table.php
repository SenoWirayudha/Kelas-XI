<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    public function up(): void
    {
        Schema::table('movies', function (Blueprint $table) {
            // LSF (Indonesian age classification). Nullable: older films keep
            // showing their existing international age_rating.
            $table->string('lsf_rating', 10)->nullable()->after('age_rating');
        });
    }

    public function down(): void
    {
        Schema::table('movies', function (Blueprint $table) {
            $table->dropColumn('lsf_rating');
        });
    }
};
