<?php

use Illuminate\Http\Request;
use Illuminate\Support\Facades\Route;
use App\Http\Controllers\Api\MovieApiController;
use App\Http\Controllers\Api\FilmListController;
use App\Http\Controllers\Api\GeoController;
use App\Http\Controllers\Api\ScheduleController;
use App\Http\Controllers\Api\CinemaController;
use App\Http\Controllers\Api\SeatController;
use App\Http\Controllers\Api\OrderController;
use App\Http\Controllers\Api\TicketController;
use App\Http\Controllers\Api\PaymentController;
use App\Http\Controllers\Api\V1\MovieMediaController;
use App\Http\Controllers\Api\V1\AuthController;
use App\Http\Controllers\Api\V1\AccountController;
use App\Http\Controllers\Api\V1\TwoFactorController;
use App\Http\Controllers\Api\V1\LoginHistoryController;
use App\Http\Controllers\Api\V1\ForgotPasswordController;
use App\Http\Controllers\Api\V1\ProfileController;
use App\Http\Controllers\Api\V1\UserActivityController;
use App\Http\Controllers\Api\V1\NotificationController;
use App\Http\Controllers\Api\V1\PosterBackdropController;

Route::get('/user', function (Request $request) {
    return $request->user();
})->middleware('auth:sanctum');

// Public API endpoints for Android app
Route::prefix('v1')->group(function () {
    // Authentication
    Route::post('/register', [AuthController::class, 'register'])->middleware('throttle:10,1');
    Route::post('/register/verify-otp', [AuthController::class, 'verifyOtp'])->middleware('throttle:10,1');
    Route::post('/register/resend-otp', [AuthController::class, 'resendOtp'])->middleware('throttle:10,1');
    Route::post('/login', [AuthController::class, 'login']);
    Route::post('/login/verify-2fa', [AuthController::class, 'verifyTwoFactorLogin'])->middleware('throttle:10,1');
    Route::post('/login/resend-2fa', [AuthController::class, 'resendTwoFactorLogin'])->middleware('throttle:10,1');

    // Two-factor authentication settings (signed-in email/password accounts)
    Route::post('/two-factor/enable/request-otp', [TwoFactorController::class, 'requestEnableOtp'])->middleware('throttle:10,1');
    Route::post('/two-factor/enable', [TwoFactorController::class, 'enable'])->middleware('throttle:10,1');
    Route::post('/two-factor/disable/request-otp', [TwoFactorController::class, 'requestDisableOtp'])->middleware('throttle:10,1');
    Route::post('/two-factor/disable', [TwoFactorController::class, 'disable'])->middleware('throttle:10,1');
    Route::post('/google-login', [AuthController::class, 'googleLogin']);
    Route::post('/logout', [AuthController::class, 'logout']);
    Route::get('/me', [AuthController::class, 'me']);
    // Riwayat Login: own successful logins (20 newest, newest first).
    Route::get('/login-history', [LoginHistoryController::class, 'index']);

    // Password reset (public)
    Route::post('/forgot-password', [ForgotPasswordController::class, 'forgot'])->middleware('throttle:10,1');
    Route::post('/reset-password', [ForgotPasswordController::class, 'reset'])->middleware('throttle:10,1');

    // Account maintenance (signed-in user actions)
    Route::post('/change-password/request-otp', [AccountController::class, 'requestChangePasswordOtp'])->middleware('throttle:10,1');
    Route::post('/change-password', [AccountController::class, 'changePassword'])->middleware('throttle:10,1');
    Route::post('/delete-account/request-otp', [AccountController::class, 'requestDeleteAccountOtp'])->middleware('throttle:10,1');
    Route::post('/delete-account', [AccountController::class, 'deleteAccount'])->middleware('throttle:10,1');
    
    // Home Screen
    Route::get('/home', [MovieApiController::class, 'home']);
    Route::get('/popular', [MovieApiController::class, 'popular']);
    Route::get('/popular-this-week', [MovieApiController::class, 'popularThisWeek']);
    Route::get('/recent-reviews', [MovieApiController::class, 'recentReviews']);
    Route::get('/popular-reviews', [MovieApiController::class, 'popularReviews']);
    Route::get('/home/reviews-from-friends', [MovieApiController::class, 'reviewsFromFriends']);
    Route::get('/home/popular-with-friends', [MovieApiController::class, 'popularWithFriends']);
    Route::get('/home/film-interest', [MovieApiController::class, 'filmInterest']);
    // Home > List: Popular this week / New from friends / Popular with friends.
    Route::get('/home/lists', [\App\Http\Controllers\Api\FilmListApiController::class, 'homeListSections']);
    Route::get('/now-showing', [MovieApiController::class, 'nowShowing']);
    Route::get('/preorder', [MovieApiController::class, 'preorder']);
    Route::get('/upcoming', [MovieApiController::class, 'upcoming']);
    Route::get('/coming-soon', [MovieApiController::class, 'comingSoon']);
    Route::get('/movies/now-showing', [MovieApiController::class, 'nowShowing']);
    Route::get('/movies/preorder', [MovieApiController::class, 'preorder']);
    Route::get('/movies/upcoming', [MovieApiController::class, 'upcoming']);
    Route::get('/movies/coming-soon', [MovieApiController::class, 'comingSoon']);
    Route::get('/academy-award-nominees', [MovieApiController::class, 'academyAwardNominees']);
    Route::get('/auth-hero-credits', [MovieApiController::class, 'authHeroCredits']);
    
    // Movies
    Route::get('/movies', [MovieApiController::class, 'index']);
    Route::get('/movies/{id}', [MovieApiController::class, 'show']);
    Route::get('/movies/{id}/reviews', [MovieApiController::class, 'reviews']);
    Route::get('/movies/{id}/watched-users', [MovieApiController::class, 'watchedUsers']);
    Route::get('/movies/{id}/friends-want-to-watch', [MovieApiController::class, 'friendsWantToWatch']);
    Route::get('/movies/{id}/cast-crew', [MovieApiController::class, 'castCrew']);
    Route::get('/movies/{id}/media', [MovieMediaController::class, 'getMovieMedia']);
    
    // Persons (Cast & Crew)
    Route::get('/persons/{id}', [MovieApiController::class, 'personDetail']);
    
    // Profile
    Route::get('/users/{userId}/profile', [ProfileController::class, 'getProfile']);
    Route::put('/users/{userId}/profile', [ProfileController::class, 'updateProfile']);
    Route::post('/users/{userId}/profile/photo', [ProfileController::class, 'uploadProfilePhoto']);
    Route::delete('/users/{userId}/profile/photo', [ProfileController::class, 'deleteProfilePhoto']);
    Route::get('/users/{userId}/profile/photo/image', [ProfileController::class, 'getProfilePhoto']);
    Route::put('/users/{userId}/profile/backdrop', [ProfileController::class, 'updateBackdrop']);
    Route::put('/users/{userId}/favorites', [ProfileController::class, 'updateFavorites']);
    Route::get('/users/{userId}/favorites', [ProfileController::class, 'getFavorites']);
    
    // User Activity
    Route::get('/users/{userId}/films', [UserActivityController::class, 'getFilms']);
    
    // Diary routes - specific before general
    Route::get('users/{userId}/diary/{diaryId}', [UserActivityController::class, 'getDiaryDetail'])->where('diaryId', '[0-9]+');
    Route::get('users/{userId}/diary', [UserActivityController::class, 'getDiary']);
    Route::delete('users/{userId}/diary/{diaryId}', [UserActivityController::class, 'deleteDiary'])->where('diaryId', '[0-9]+');
    Route::get('users/{userId}/movies/{movieId}/watch-count', [UserActivityController::class, 'getWatchCount'])->where(['userId' => '[0-9]+', 'movieId' => '[0-9]+']);
    
    // User Film Activity (for rewatch badge)
    Route::get('users/{userId}/films/{filmId}/has-rewatch', [UserActivityController::class, 'hasRewatch'])->where(['userId' => '[0-9]+', 'filmId' => '[0-9]+']);
    Route::get('users/{userId}/films/{filmId}/activity', [UserActivityController::class, 'getUserFilmActivity'])->where(['userId' => '[0-9]+', 'filmId' => '[0-9]+']);
    
    // Reviews routes - specific before general
    Route::get('users/{userId}/reviews/{reviewId}', [UserActivityController::class, 'getReviewDetail'])->where('reviewId', '[0-9]+');
    Route::get('users/{userId}/reviews', [UserActivityController::class, 'getReviews']);
    
    Route::get('/users/{userId}/likes', [UserActivityController::class, 'getLikes']);
    // Profile "Liked" screen: the reviews and the lists this user liked.
    Route::get('users/{userId}/liked-reviews', [UserActivityController::class, 'getLikedReviews'])->where('userId', '[0-9]+');
    Route::get('users/{userId}/liked-lists', [\App\Http\Controllers\Api\FilmListApiController::class, 'likedLists'])->where('userId', '[0-9]+');
    Route::get('/users/{userId}/watchlist', [UserActivityController::class, 'getWatchlist']);
    Route::get('/users/{userId}/followers', [UserActivityController::class, 'getFollowers']);
    Route::get('/users/{userId}/following', [UserActivityController::class, 'getFollowing']);
    Route::get('/users/{userId}/friends-activity', [UserActivityController::class, 'getFriendsRecentActivity']);
    Route::get('/users/{userId}/friends-activity-all', [UserActivityController::class, 'getAllFriendsActivity']);

    // Film lists
    Route::get('/users/{userId}/lists', [\App\Http\Controllers\Api\FilmListApiController::class, 'index'])->where('userId', '[0-9]+');
    Route::post('/users/{userId}/lists', [\App\Http\Controllers\Api\FilmListApiController::class, 'store'])->where('userId', '[0-9]+');
    Route::put('/users/{userId}/lists/{listId}', [\App\Http\Controllers\Api\FilmListApiController::class, 'update'])->where(['userId' => '[0-9]+', 'listId' => '[0-9]+']);
    Route::delete('/users/{userId}/lists/{listId}', [\App\Http\Controllers\Api\FilmListApiController::class, 'destroy'])->where(['userId' => '[0-9]+', 'listId' => '[0-9]+']);
    Route::post('/users/{userId}/lists/{listId}/items', [\App\Http\Controllers\Api\FilmListApiController::class, 'addItems'])->where(['userId' => '[0-9]+', 'listId' => '[0-9]+']);
    Route::delete('/users/{userId}/lists/{listId}/items/{movieId}', [\App\Http\Controllers\Api\FilmListApiController::class, 'removeItem'])->where(['userId' => '[0-9]+', 'listId' => '[0-9]+', 'movieId' => '[0-9]+']);
    Route::put('/users/{userId}/lists/{listId}/order', [\App\Http\Controllers\Api\FilmListApiController::class, 'reorder'])->where(['userId' => '[0-9]+', 'listId' => '[0-9]+']);
    Route::put('/users/{userId}/lists/{listId}/backdrop', [\App\Http\Controllers\Api\FilmListApiController::class, 'setListBackdrop'])->where(['userId' => '[0-9]+', 'listId' => '[0-9]+']);
    Route::put('/users/{userId}/lists/{listId}/items/{movieId}/media', [\App\Http\Controllers\Api\FilmListApiController::class, 'setItemMedia'])->where(['userId' => '[0-9]+', 'listId' => '[0-9]+', 'movieId' => '[0-9]+']);
    Route::get('/lists/{listId}', [\App\Http\Controllers\Api\FilmListApiController::class, 'show'])->where('listId', '[0-9]+');
    Route::get('/lists/{listId}/backdrop-movies', [\App\Http\Controllers\Api\FilmListApiController::class, 'backdropMovies'])->where('listId', '[0-9]+');
    Route::get('/lists/{listId}/comments', [\App\Http\Controllers\Api\FilmListApiController::class, 'comments'])->where('listId', '[0-9]+');
    Route::post('/users/{userId}/lists/{listId}/comments', [\App\Http\Controllers\Api\FilmListApiController::class, 'addComment'])->where(['userId' => '[0-9]+', 'listId' => '[0-9]+']);
    Route::delete('/users/{userId}/lists/{listId}/comments/{commentId}', [\App\Http\Controllers\Api\FilmListApiController::class, 'deleteComment'])->where(['userId' => '[0-9]+', 'listId' => '[0-9]+', 'commentId' => '[0-9]+']);
    Route::post('/users/{userId}/lists/{listId}/comments/{commentId}/flag', [\App\Http\Controllers\Api\FilmListApiController::class, 'flagComment'])->where(['userId' => '[0-9]+', 'listId' => '[0-9]+', 'commentId' => '[0-9]+']);
    Route::post('/users/{userId}/lists/{listId}/like', [\App\Http\Controllers\Api\FilmListApiController::class, 'toggleLike'])->where(['userId' => '[0-9]+', 'listId' => '[0-9]+']);
    Route::get('/users/{userId}/lists/{listId}/like', [\App\Http\Controllers\Api\FilmListApiController::class, 'checkLike'])->where(['userId' => '[0-9]+', 'listId' => '[0-9]+']);
    Route::post('/users/{userId}/lists/{listId}/pin', [\App\Http\Controllers\Api\FilmListApiController::class, 'pin'])->where(['userId' => '[0-9]+', 'listId' => '[0-9]+']);
    Route::delete('/users/{userId}/lists/{listId}/pin', [\App\Http\Controllers\Api\FilmListApiController::class, 'unpin'])->where(['userId' => '[0-9]+', 'listId' => '[0-9]+']);
    Route::get('/movies/{movieId}/list-artwork', [\App\Http\Controllers\Api\FilmListApiController::class, 'movieArtwork'])->where('movieId', '[0-9]+');
    Route::get('/movies/{movieId}/lists', [\App\Http\Controllers\Api\FilmListApiController::class, 'listsForMovie'])->where('movieId', '[0-9]+');

    
    // Follow/Unfollow
    Route::post('/users/{userId}/follow/{targetUserId}', [UserActivityController::class, 'followUser']);
    Route::delete('/users/{userId}/follow/{targetUserId}', [UserActivityController::class, 'unfollowUser']);
    Route::get('/users/{userId}/is-following/{targetUserId}', [UserActivityController::class, 'isFollowing']);
    
    // Ratings
    Route::post('/users/{userId}/movies/{movieId}/rating', [UserActivityController::class, 'saveRating']);
    Route::get('/users/{userId}/movies/{movieId}/rating', [UserActivityController::class, 'getRating']);
    Route::delete('/users/{userId}/movies/{movieId}/rating', [UserActivityController::class, 'deleteRating']);
    
    // Likes
    Route::post('/users/{userId}/movies/{movieId}/like', [UserActivityController::class, 'toggleLike']);
    Route::get('/users/{userId}/movies/{movieId}/like', [UserActivityController::class, 'checkLike']);
    
    // Review Likes
    Route::post('/users/{userId}/reviews/{reviewId}/like', [UserActivityController::class, 'toggleReviewLike']);
    Route::get('/users/{userId}/reviews/{reviewId}/like', [UserActivityController::class, 'checkReviewLike']);
    Route::get('/users/{userId}/movies/{movieId}/liked-reviews', [UserActivityController::class, 'getLikedReviewsForMovie']);
    
    // Watchlist
    Route::post('/users/{userId}/movies/{movieId}/watchlist', [UserActivityController::class, 'toggleWatchlist']);
    Route::get('/users/{userId}/movies/{movieId}/watchlist', [UserActivityController::class, 'checkWatchlist']);
    
    // Reviews
    Route::post('/users/{userId}/movies/{movieId}/review', [UserActivityController::class, 'saveReview']);
    Route::put('users/{userId}/reviews/{reviewId}', [UserActivityController::class, 'updateReview'])->where('reviewId', '[0-9]+');
    Route::delete('users/{userId}/reviews/{reviewId}', [UserActivityController::class, 'deleteReview'])->where('reviewId', '[0-9]+');
    Route::post('users/{userId}/reviews/{reviewId}/flag', [UserActivityController::class, 'flagReview'])->where(['userId' => '[0-9]+', 'reviewId' => '[0-9]+']);
    
    // Review Comments
    Route::get('reviews/{reviewId}/comments', [UserActivityController::class, 'getReviewComments'])->where('reviewId', '[0-9]+');
    Route::post('users/{userId}/reviews/{reviewId}/comments', [UserActivityController::class, 'addReviewComment'])->where('reviewId', '[0-9]+');
    Route::delete('users/{userId}/comments/{commentId}', [UserActivityController::class, 'deleteReviewComment'])->where(['userId' => '[0-9]+', 'commentId' => '[0-9]+']);
    Route::post('users/{userId}/comments/{commentId}/flag', [UserActivityController::class, 'flagReviewComment'])->where(['userId' => '[0-9]+', 'commentId' => '[0-9]+']);
    
    // Notifications
    Route::get('users/{userId}/notifications', [NotificationController::class, 'getNotifications'])->where('userId', '[0-9]+');
    Route::get('users/{userId}/notifications/unread-count', [NotificationController::class, 'unreadCount'])->where('userId', '[0-9]+');
    Route::put('users/{userId}/notifications/{notificationId}/read', [NotificationController::class, 'markAsRead'])->where(['userId' => '[0-9]+', 'notificationId' => '[0-9]+']);
    Route::put('users/{userId}/notifications/read-all', [NotificationController::class, 'markAllAsRead'])->where('userId', '[0-9]+');
    
    // Film List by Category
    Route::get('/films/category', [FilmListController::class, 'getFilmsByCategory']);
    Route::get('/filters/options', [FilmListController::class, 'getFilterOptions']);

    // Country detection (IP geolocation / Accept-Language fallback)
    Route::get('/geo/country', [GeoController::class, 'country']);
    
    // Search
    Route::get('/search', [MovieApiController::class, 'search']);

    // Change Media (custom poster/backdrop)
    Route::post('users/{userId}/change-media', [PosterBackdropController::class, 'setMedia'])->where('userId', '[0-9]+');
    Route::get('users/{userId}/movies/{movieId}/custom-media', [PosterBackdropController::class, 'getMedia'])->where(['userId' => '[0-9]+', 'movieId' => '[0-9]+']);
    Route::delete('users/{userId}/movies/{movieId}/change-media', [PosterBackdropController::class, 'deleteMedia'])->where(['userId' => '[0-9]+', 'movieId' => '[0-9]+']);
    Route::post('users/{userId}/batch-display-media', [PosterBackdropController::class, 'batchDisplayMedia'])->where('userId', '[0-9]+');
    Route::get('movies/{movieId}/display-media', [PosterBackdropController::class, 'getDisplayMedia'])->where('movieId', '[0-9]+');

    // Cinema Booking
    Route::get('/cinema-cities', [CinemaController::class, 'cities']);
    // Film festival events (published & not finished)
    Route::get('/events', [\App\Http\Controllers\Api\EventApiController::class, 'index']);
    Route::get('/events/sessions/{sessionId}/status', [\App\Http\Controllers\Api\EventApiController::class, 'sessionStatusCheck'])->where('sessionId', '[0-9]+');
    Route::get('/events/{id}', [\App\Http\Controllers\Api\EventApiController::class, 'show'])->where('id', '[0-9]+');
    // One date at a time: switching dates never re-downloads the whole festival.
    Route::get('/events/{id}/sessions', [\App\Http\Controllers\Api\EventApiController::class, 'sessions'])->where('id', '[0-9]+');

    Route::get('/schedules', [ScheduleController::class, 'index']);
    Route::get('/seats/layout', [SeatController::class, 'layout']);
    Route::get('/seats',     [SeatController::class,    'index']);
    Route::post('/payment/create', [PaymentController::class, 'create']);
    Route::post('/payment/status', [PaymentController::class, 'status']);
    Route::post('/promos/validate', [\App\Http\Controllers\Api\PromoController::class, 'validateCode']);
    Route::post('/orders',   [OrderController::class,   'store']);
    Route::get('/users/{userId}/tickets', [TicketController::class, 'history'])->where('userId', '[0-9]+');
    Route::get('/users/{userId}/tickets/{orderId}/qr', [TicketController::class, 'qrDetail'])
        ->where(['userId' => '[0-9]+', 'orderId' => '[0-9]+']);
    Route::post('/tickets/scan/preview', [TicketController::class, 'scanPreview']);
    Route::post('/tickets/scan', [TicketController::class, 'scan']);
    Route::get('/ticket',    [TicketController::class,  'show']);
});

Route::post('/payment/callback', [PaymentController::class, 'callback']);
Route::post('/tickets/scan/preview', [TicketController::class, 'scanPreview']);
Route::post('/tickets/scan', [TicketController::class, 'scan']);
Route::get('/schedules', [ScheduleController::class, 'index']);
Route::get('/movies/now-showing', [MovieApiController::class, 'nowShowing']);
Route::get('/movies/preorder', [MovieApiController::class, 'preorder']);
Route::get('/movies/upcoming', [MovieApiController::class, 'upcoming']);
Route::get('/movies/coming-soon', [MovieApiController::class, 'comingSoon']);
