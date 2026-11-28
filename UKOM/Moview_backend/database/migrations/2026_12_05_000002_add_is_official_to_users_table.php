<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    /**
     * Official accounts (studios, curators, press) whose lists get an
     * "Official" tab on the Lists screen of a film.
     */
    public function up(): void
    {
        Schema::table('users', function (Blueprint $table) {
            $table->boolean('is_official')->default(false)->after('status');
            $table->index('is_official');
        });
    }

    public function down(): void
    {
        Schema::table('users', function (Blueprint $table) {
            $table->dropIndex(['is_official']);
            $table->dropColumn('is_official');
        });
    }
};
