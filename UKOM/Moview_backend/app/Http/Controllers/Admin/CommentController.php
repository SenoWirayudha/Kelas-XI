<?php

namespace App\Http\Controllers\Admin;

use App\Http\Controllers\Controller;
use App\Models\ReviewComment;
use App\Support\ReturnUrl;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\DB;

class CommentController extends Controller
{
    public function index(Request $request)
    {
        // Get filter parameters
        $search = $request->input('search');
        $status = $request->input('status');
        
        // Build query
        $query = ReviewComment::with(['user', 'review.movie']);
        
        // Apply search filter (search in content or username)
        if ($search) {
            $like = '%' . str_replace(['|', '%', '_'], ['||', '|%', '|_'], $search) . '%';
            $query->where(function($q) use ($like) {
                $q->whereRaw("LOWER(content) LIKE LOWER(?) ESCAPE '|'", [$like])
                  ->orWhereHas('user', function($userQuery) use ($like) {
                      $userQuery->whereRaw("LOWER(username) LIKE LOWER(?) ESCAPE '|'", [$like]);
                  });
            });
        }
        
        // Apply status filter
        if ($status) {
            $query->where('status', $status);
        }
        
        // Order by latest first
        $comments = $query->orderBy('created_at', 'desc')->paginate(15)->withQueryString();
        
        // Get flagged count for notification badge
        $flaggedCount = ReviewComment::where('status', 'flagged')->count();
        
        return view('admin.comments.index', compact('comments', 'flaggedCount'));
    }
    
    public function flag(Request $request, $id)
    {
        $comment = ReviewComment::findOrFail($id);
        $comment->status = 'flagged';
        $comment->save();
        
        return ReturnUrl::redirect($request, route('admin.comments.index'))->with('success', 'Comment flagged successfully!');
    }
    
    public function delete(Request $request, $id)
    {
        $comment = ReviewComment::findOrFail($id);
        $comment->status = 'deleted';
        $comment->save();
        
        return ReturnUrl::redirect($request, route('admin.comments.index'))->with('success', 'Comment marked as deleted!');
    }
    
    public function restore(Request $request, $id)
    {
        $comment = ReviewComment::findOrFail($id);
        $comment->status = 'published';
        $comment->save();
        
        return ReturnUrl::redirect($request, route('admin.comments.index'))->with('success', 'Comment restored!');
    }
    
    public function notifications()
    {
        // Get recent flagged comments (last 10)
        $flaggedComments = ReviewComment::with(['user', 'review.movie'])
            ->where('status', 'flagged')
            ->orderBy('updated_at', 'desc')
            ->limit(10)
            ->get();

        // Get recent flagged film-list comments (last 10). Same treatment as
        // review comments: the model selects every column, so a pending
        // report_reason migration cannot break this dropdown.
        $flaggedListComments = \App\Models\FilmListComment::with(['user', 'list'])
            ->where('status', 'flagged')
            ->orderBy('updated_at', 'desc')
            ->limit(10)
            ->get();
            
        // Get recent flagged reviews (last 10)
        // The report columns are only selected once their migration has run, so
        // the notification dropdown never 500s on a pending migration.
        $reviewSelect = ['reviews.id', 'reviews.content'];
        if (\App\Support\ReportColumns::exist('reviews')) {
            $reviewSelect[] = 'reviews.report_reason';
            $reviewSelect[] = 'reviews.report_detail';
        }
        $reviewSelect = array_merge($reviewSelect, [
            'reviews.updated_at',
            'user_profiles.display_name',
            'users.username',
            'movies.title as movie_title',
        ]);

        $flaggedReviews = DB::table('reviews')
            ->join('users', 'reviews.user_id', '=', 'users.id')
            ->leftJoin('user_profiles', 'users.id', '=', 'user_profiles.user_id')
            ->join('movies', 'reviews.film_id', '=', 'movies.id')
            ->where('reviews.status', 'flagged')
            ->select($reviewSelect)
            ->orderBy('reviews.updated_at', 'desc')
            ->limit(10)
            ->get();
            
        $flaggedCount = $flaggedComments->count() + $flaggedReviews->count() + $flaggedListComments->count();

        return view('admin.partials.notifications', compact(
            'flaggedComments',
            'flaggedReviews',
            'flaggedListComments',
            'flaggedCount'
        ));
    }
}
