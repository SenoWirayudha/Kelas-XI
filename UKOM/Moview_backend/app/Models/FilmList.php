<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;

class FilmList extends Model
{
    public const TYPE_RANKED = 'ranked';
    public const TYPE_PLAIN = 'plain';

    public const VISIBILITY_PUBLIC = 'public';
    public const VISIBILITY_PRIVATE = 'private';

    protected $fillable = [
        'user_id',
        'title',
        'description',
        'type',
        'visibility',
        'use_backdrop',
        'backdrop_media_id',
        'is_pinned',
        'pinned_at',
    ];

    protected $casts = [
        'user_id' => 'integer',
        'use_backdrop' => 'boolean',
        'backdrop_media_id' => 'integer',
        'is_pinned' => 'boolean',
        'pinned_at' => 'datetime',
    ];

    public function items()
    {
        return $this->hasMany(FilmListItem::class)->orderBy('position');
    }

    public function user()
    {
        return $this->belongsTo(User::class);
    }

    public function likes()
    {
        return $this->hasMany(FilmListLike::class, 'film_list_id');
    }

    public function isRanked(): bool
    {
        return $this->type === self::TYPE_RANKED;
    }

    public function isVisibleTo(?int $viewerId): bool
    {
        return $this->visibility === self::VISIBILITY_PUBLIC
            || (int) $this->user_id === (int) $viewerId;
    }
}
