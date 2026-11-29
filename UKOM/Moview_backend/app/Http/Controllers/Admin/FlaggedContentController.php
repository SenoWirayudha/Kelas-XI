<?php

namespace App\Http\Controllers\Admin;

use App\Http\Controllers\Controller;
use App\Models\FilmListComment;
use App\Models\Review;
use App\Models\ReviewComment;
use Illuminate\Http\Request;
use Illuminate\Pagination\LengthAwarePaginator;

/**
 * "View all flagged content": one page for every kind of reported content
 * (review comments, list comments and reviews).
 *
 * The rows are normalised into the same shape so the table, the report-reason
 * block and the Ban / Approve actions read identically for each type. The
 * actions reuse the per-type moderation routes that already exist.
 */
class FlaggedContentController extends Controller
{
    /** Type filter keys used by the page. */
    public const TYPES = [
        'review_comment' => 'Komentar review',
        'list_comment' => 'Komentar list',
        'review' => 'Review',
    ];

    public function index(Request $request)
    {
        $type = (string) $request->input('type', '');
        $search = trim((string) $request->input('search', ''));

        // Eloquent selects every column, so a row reported before the
        // report_reason migration ran still loads (its reason is simply null).
        $reviewComments = ReviewComment::with(['user', 'review.movie'])
            ->where('status', 'flagged')
            ->get();

        $listComments = FilmListComment::with(['user', 'list'])
            ->where('status', 'flagged')
            ->get();

        $reviews = Review::with(['user', 'movie'])
            ->where('status', 'flagged')
            ->get();

        $rows = collect()
            ->merge($reviewComments->map(fn (ReviewComment $comment) => [
                'type' => 'review_comment',
                'content' => (string) $comment->content,
                'context' => $comment->review?->movie?->title,
                'context_note' => $comment->parent_id ? 'Reply' : null,
                'author' => $comment->user?->username,
                'author_email' => $comment->user?->email,
                'reported_at' => $comment->updated_at ?? $comment->created_at,
                'reason' => $comment->report_reason ?? null,
                'detail' => $comment->report_detail ?? null,
                'report_count' => 1,
                'ban_route' => route('admin.comments.delete', $comment->id),
                'ban_method' => 'POST',
                'restore_route' => route('admin.comments.restore', $comment->id),
            ]))
            ->merge($listComments->map(fn (FilmListComment $comment) => [
                'type' => 'list_comment',
                'content' => (string) $comment->content,
                'context' => $comment->list?->title,
                'context_note' => $comment->parent_id ? 'Reply' : null,
                'author' => $comment->user?->username,
                'author_email' => $comment->user?->email,
                'reported_at' => $comment->updated_at ?? $comment->created_at,
                'reason' => $comment->report_reason ?? null,
                'detail' => $comment->report_detail ?? null,
                'report_count' => 1,
                'ban_route' => route('admin.list-comments.ban', $comment->id),
                'ban_method' => 'POST',
                'restore_route' => route('admin.list-comments.restore', $comment->id),
            ]))
            ->merge($reviews->map(fn (Review $review) => [
                'type' => 'review',
                'content' => (string) $review->content,
                'context' => $review->movie?->title,
                'context_note' => null,
                'author' => $review->user?->username,
                'author_email' => $review->user?->email,
                'reported_at' => $review->updated_at ?? $review->created_at,
                'reason' => $review->report_reason ?? null,
                'detail' => $review->report_detail ?? null,
                'report_count' => 1,
                'ban_route' => route('admin.reviews.delete', $review->id),
                'ban_method' => 'DELETE',
                'restore_route' => route('admin.reviews.restore', $review->id),
            ]));

        // Per-type totals for the stat cards (never filtered by search).
        $counts = [
            'review_comment' => $reviewComments->count(),
            'list_comment' => $listComments->count(),
            'review' => $reviews->count(),
        ];

        $filtered = $rows
            ->when($type !== '' && $type !== 'all', fn ($c) => $c->where('type', $type))
            ->when($search !== '', function ($c) use ($search) {
                $needle = mb_strtolower($search);
                return $c->filter(fn (array $row) =>
                    str_contains(mb_strtolower($row['content']), $needle)
                    || str_contains(mb_strtolower((string) $row['author']), $needle)
                    || str_contains(mb_strtolower((string) $row['context']), $needle)
                );
            })
            ->sortByDesc(fn (array $row) => optional($row['reported_at'])->timestamp ?? 0)
            ->values();

        $perPage = 15;
        $page = max(1, (int) $request->input('page', 1));

        $items = new LengthAwarePaginator(
            $filtered->forPage($page, $perPage)->values(),
            $filtered->count(),
            $perPage,
            $page,
            ['path' => $request->url(), 'query' => $request->query()]
        );

        return view('admin.flagged.index', [
            'items' => $items,
            'counts' => $counts,
            'totalFlagged' => array_sum($counts),
            'types' => self::TYPES,
            'activeType' => $type !== '' ? $type : 'all',
            'search' => $search,
        ]);
    }
}
