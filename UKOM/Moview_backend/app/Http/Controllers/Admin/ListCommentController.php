<?php

namespace App\Http\Controllers\Admin;

use App\Http\Controllers\Controller;
use App\Http\Controllers\Api\V1\NotificationController;
use App\Models\FilmListComment;
use App\Support\ReturnUrl;
use Illuminate\Http\Request;

/**
 * Moderation for film-list comments ("list comments").
 *
 * Mirrors the review-comment moderation page (Admin\CommentController): same
 * filters, same stat cards, same Ban / Restore actions, so an admin sees the
 * report reason picked in the app and can take the comment down.
 *
 * Ban sets status to `hidden`: the API (FilmListApiController::comments) only
 * returns `published`, `deleted` and `flagged` rows – exactly the filter the
 * review-comment API uses – so a banned list comment disappears from Android.
 */
class ListCommentController extends Controller
{
    public function index(Request $request)
    {
        $search = $request->input('search');
        $status = $request->input('status');

        $query = FilmListComment::with(['user', 'list.user']);

        // Search in the comment body or the author's username/email.
        if ($search) {
            $like = '%' . str_replace(['|', '%', '_'], ['||', '|%', '|_'], $search) . '%';
            $query->where(function ($q) use ($like) {
                $q->whereRaw("LOWER(content) LIKE LOWER(?) ESCAPE '|'", [$like])
                  ->orWhereHas('user', function ($userQuery) use ($like) {
                      $userQuery->whereRaw("LOWER(username) LIKE LOWER(?) ESCAPE '|'", [$like])
                                ->orWhereRaw("LOWER(email) LIKE LOWER(?) ESCAPE '|'", [$like]);
                  });
            });
        }

        if ($status) {
            $query->where('status', $status);
        }

        $comments = $query->orderBy('created_at', 'desc')->paginate(15)->withQueryString();

        return view('admin.list-comments.index', [
            'comments' => $comments,
            'flaggedCount' => FilmListComment::where('status', 'flagged')->count(),
        ]);
    }

    /** Ban: hides the comment from the app (status = hidden). */
    public function ban(Request $request, $id)
    {
        $comment = FilmListComment::findOrFail($id);

        // Only notify on the first transition to hidden, so clicking Ban twice
        // (or banning an already hidden comment) cannot spam the owner.
        $wasHidden = $comment->status === 'hidden';

        $comment->status = 'hidden';
        $comment->save();

        if (!$wasHidden) {
            $this->notifyOwnerCommentRemoved($comment);
        }

        return ReturnUrl::redirect($request, route('admin.list-comments.index'))
            ->with('success', 'Komentar list dibanned. Komentar disembunyikan dari aplikasi.');
    }

    /**
     * Tell the comment's author that a moderator removed it.
     *
     * Same table and shape as every other notification (actor = the admin who
     * acted, related_id = the film list so the app can open it). Non-fatal: a
     * notification failure must never block moderation.
     */
    private function notifyOwnerCommentRemoved(FilmListComment $comment): void
    {
        $ownerId = (int) $comment->user_id;
        $adminId = (int) session('admin_user_id');

        if (!$ownerId || !$adminId || $ownerId === $adminId) {
            return;
        }

        $comment->loadMissing('list');
        $listTitle = trim((string) ($comment->list?->title ?? '')) ?: 'this list';

        NotificationController::createNotification(
            $ownerId,
            $adminId,
            'comment_list_removed',
            "Your comment on the {$listTitle} list was removed for violating our community guidelines.",
            null,
            $comment->film_list_id !== null ? (int) $comment->film_list_id : null
        );
    }

    /** Restore / unban: the comment is visible again. */
    public function restore(Request $request, $id)
    {
        $comment = FilmListComment::findOrFail($id);
        $comment->status = 'published';
        // Only touch the report columns once their migration has run.
        if (\App\Support\ReportColumns::exist('film_list_comments')) {
            $comment->report_reason = null;
            $comment->report_detail = null;
        }
        $comment->save();

        return ReturnUrl::redirect($request, route('admin.list-comments.index'))
            ->with('success', 'Komentar list dipulihkan.');
    }
}
