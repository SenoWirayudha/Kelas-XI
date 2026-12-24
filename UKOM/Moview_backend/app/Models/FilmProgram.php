<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;

class FilmProgram extends Model
{
    protected $table = 'film_programs';

    protected $fillable = [
        'name',
        'cinema_network',
        'description',
    ];

    public function movies()
    {
        return $this->belongsToMany(Movie::class, 'film_program_movie', 'film_program_id', 'movie_id');
    }
}
