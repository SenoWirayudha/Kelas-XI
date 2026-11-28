<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;

class FilmListLike extends Model
{
    protected $fillable = [
        'film_list_id',
        'user_id',
    ];

    protected $casts = [
        'film_list_id' => 'integer',
        'user_id' => 'integer',
    ];

    public function filmList()
    {
        return $this->belongsTo(FilmList::class, 'film_list_id');
    }

    public function user()
    {
        return $this->belongsTo(User::class);
    }
}
