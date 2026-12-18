<?php

namespace App\Models;

use App\Support\FestivalSchedule;
use Carbon\Carbon;
use Illuminate\Database\Eloquent\Model;

class Event extends Model
{
    protected $fillable = [
        'cinema_id',
        'title',
        'description',
        'banner',
        'start_date',
        'end_date',
        'sale_starts_at',
        'is_published',
    ];

    protected $casts = [
        'start_date' => 'date',
        'end_date' => 'date',
        'sale_starts_at' => 'datetime',
        'is_published' => 'boolean',
    ];

    public function cinema()
    {
        return $this->belongsTo(Cinema::class);
    }

    /** Festival sessions (schedule rows tagged with this event). */
    public function sessions()
    {
        return $this->hasMany(Schedule::class)->orderBy('show_date')->orderBy('show_time');
    }

    public function scopeForCinema($query, ?int $cinemaId)
    {
        return $cinemaId === null ? $query : $query->where('cinema_id', $cinemaId);
    }

    public function isPublished(): bool
    {
        return (bool) $this->is_published;
    }

    /** First session start (used to validate the sales opening time). */
    public function firstSessionStart(): ?Carbon
    {
        $first = $this->sessions()->first();

        return $first?->startsAt();
    }

    /**
     * Finished once the end date passed, or every active session has ended.
     * Same status rule as the mobile API (WIB server clock).
     */
    public function isFinished($sessions = null): bool
    {
        if ($this->end_date->format('Y-m-d') < FestivalSchedule::today()) {
            return true;
        }

        $sessions = $sessions ?? $this->sessions()->where('status', 'active')->get();
        $sessions = $sessions->filter(fn (Schedule $session) => $session->status === 'active');

        if ($sessions->isEmpty()) {
            return false;
        }

        $now = FestivalSchedule::now();
        $lastEnd = $sessions->map(fn (Schedule $session) => $session->endsAt())->max();

        return $lastEnd !== null && $now->greaterThanOrEqualTo($lastEnd);
    }
}