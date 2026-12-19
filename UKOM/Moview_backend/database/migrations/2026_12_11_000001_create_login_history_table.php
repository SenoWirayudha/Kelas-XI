<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    /**
     * One row per successful login (email+password or Google, app or web).
     * Failed logins are never stored here.
     */
    public function up(): void
    {
        Schema::create('login_history', function (Blueprint $table) {
            $table->id();
            $table->foreignId('user_id')->constrained()->cascadeOnDelete();
            $table->string('ip_address', 45)->nullable();
            $table->string('user_agent', 500)->nullable();
            // Friendly label shown in the app and in the "new login" email,
            // e.g. "Android • Pixel 7" or "Chrome • Windows".
            $table->string('device_label', 100);
            // email | google
            $table->string('login_method', 20);
            $table->timestamp('created_at')->nullable();

            $table->index(['user_id', 'created_at']);
            $table->index(['user_id', 'device_label', 'ip_address'], 'login_history_user_device_ip_index');
        });
    }

    public function down(): void
    {
        Schema::dropIfExists('login_history');
    }
};
