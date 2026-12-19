<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;

/**
 * A single successful login on a user's account. Rows are append-only: they
 * power the "Riwayat Login" screen in the app and the new-device email check.
 */
class LoginHistory extends Model
{
    protected $table = 'login_history';

    /** Rows are never updated, so only created_at exists. */
    public const UPDATED_AT = null;

    protected $fillable = [
        'user_id',
        'ip_address',
        'user_agent',
        'device_label',
        'login_method',
        'created_at',
    ];

    protected function casts(): array
    {
        return [
            'created_at' => 'datetime',
        ];
    }
}
