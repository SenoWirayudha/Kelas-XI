<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

/** List comments gain the same reply/status shape as review comments. */
return new class extends Migration
{
    public function up(): void
    {
        Schema::table('film_list_comments', function (Blueprint $table) {
            $table->unsignedBigInteger('parent_id')->nullable()->after('user_id');
            $table->string('status', 20)->default('published')->after('content');

            $table->index('parent_id');
            $table->index('status');
        });
    }

    public function down(): void
    {
        Schema::table('film_list_comments', function (Blueprint $table) {
            $table->dropIndex(['parent_id']);
            $table->dropIndex(['status']);
            $table->dropColumn(['parent_id', 'status']);
        });
    }
};
