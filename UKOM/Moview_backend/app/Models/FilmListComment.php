<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;

class FilmListComment extends Model
{
    protected $fillable = [
        'film_list_id',
        'user_id',
        'content',
        'parent_id',
        'status',
        'report_reason',
        'report_detail',
    ];

    protected $casts = [
        'film_list_id' => 'integer',
        'user_id' => 'integer',
        'parent_id' => 'integer',
    ];

    public function user()
    {
        return $this->belongsTo(User::class);
    }

    public function list()
    {
        return $this->belongsTo(FilmList::class, 'film_list_id');
    }

    /** Comment this one answers (null for top-level comments). */
    public function parent()
    {
        return $this->belongsTo(FilmListComment::class, 'parent_id');
    }

    /** Direct replies, same one-level nesting reviews use. */
    public function replies()
    {
        return $this->hasMany(FilmListComment::class, 'parent_id')->orderBy('created_at');
    }
}
