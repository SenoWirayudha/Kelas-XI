package com.komputerkit.moview.data.api

import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.Field
import retrofit2.http.FormUrlEncoded
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query

interface MovieApiService {
    
    // Authentication
    @POST("register")
    suspend fun register(@Body request: RegisterRequest): ApiResponse<RegisterOtpResponse>

    @POST("register/verify-otp")
    suspend fun verifyOtp(@Body request: VerifyOtpRequest): ApiResponse<LoginResponse>

    @POST("register/resend-otp")
    suspend fun resendOtp(@Body request: ResendOtpRequest): SimpleResponse

    @POST("login")
    suspend fun login(@Body request: LoginRequest): ApiResponse<LoginResponse>

    // Two-factor login: verify the short-lived temp token + emailed OTP, or
    // ask for a fresh code for the same challenge.
    @POST("login/verify-2fa")
    suspend fun verifyTwoFactorLogin(@Body request: TwoFactorVerifyRequest): ApiResponse<LoginResponse>

    @POST("login/resend-2fa")
    suspend fun resendTwoFactorLogin(@Body request: TwoFactorResendRequest): SimpleResponse

    // Two-factor settings (signed-in email/password accounts).
    @POST("two-factor/enable/request-otp")
    suspend fun requestTwoFactorEnableOtp(@Body request: TwoFactorPasswordRequest): SimpleResponse

    @POST("two-factor/enable")
    suspend fun confirmTwoFactorEnable(@Body request: TwoFactorEnableRequest): ApiResponse<Any>

    @POST("two-factor/disable/request-otp")
    suspend fun requestTwoFactorDisableOtp(@Body request: TwoFactorPasswordRequest): SimpleResponse

    @POST("two-factor/disable")
    suspend fun confirmTwoFactorDisable(@Body request: TwoFactorDisableRequest): ApiResponse<Any>
    
    @POST("google-login")
    suspend fun googleLogin(@Body request: GoogleLoginRequest): ApiResponse<LoginResponse>

    @POST("forgot-password")
    suspend fun forgotPassword(@Body request: ForgotPasswordRequest): SimpleResponse

    // Change password: request-otp sends/resends the code; the final call
    // carries the new password + the code so the server verifies the
    // purpose-bound OTP before changing anything.
    @POST("change-password/request-otp")
    suspend fun requestChangePasswordOtp(@Body request: ChangePasswordOtpRequest): SimpleResponse

    @POST("change-password")
    suspend fun changePassword(@Body request: ChangePasswordRequest): ApiResponse<Any>

    // Delete account: request-otp sends/resends the code; the final call
    // verifies proof (OTP code or fresh google_id) then removes the account.
    @POST("delete-account/request-otp")
    suspend fun requestDeleteAccountOtp(@Body request: DeleteAccountOtpRequest): SimpleResponse

    @POST("delete-account")
    suspend fun deleteAccount(@Body request: DeleteAccountRequest): ApiResponse<Any>

    @GET("auth-hero-credits")
    suspend fun getAuthHeroCredits(): ApiResponse<AuthHeroCreditsDto>
    
    @POST("logout")
    suspend fun logout(): ApiResponse<Any>
    
    @GET("me")
    suspend fun getCurrentUser(): ApiResponse<UserInfoDto>

    // Riwayat Login: the signed-in user's 20 newest successful logins.
    @GET("login-history")
    suspend fun getLoginHistory(): ApiResponse<LoginHistoryData>
    
    @GET("home")
    suspend fun getHome(): ApiResponse<HomeResponse>
    
    @GET("popular")
    suspend fun getPopular(
        @Query("page") page: Int = 1,
        @Query("per_page") perPage: Int = 20
    ): PaginatedResponse<MovieCardDto>
    
    @GET("popular-this-week")
    suspend fun getPopularThisWeek(
        @Query("limit") limit: Int = 50
    ): ApiResponse<List<MovieCardDto>>

    @GET("popular-this-week")
    suspend fun getPopularThisWeekPaged(
        @Query("page") page: Int = 1,
        @Query("per_page") perPage: Int = 20
    ): PaginatedResponse<MovieCardDto>
    
    @GET("recent-reviews")
    suspend fun getRecentReviews(
        @Query("page") page: Int = 1,
        @Query("per_page") perPage: Int = 20
    ): PaginatedResponse<FriendReviewDto>
    
    @GET("movies")
    suspend fun getMovies(
        @Query("page") page: Int = 1,
        @Query("per_page") perPage: Int = 20
    ): PaginatedResponse<MovieCardDto>
    
    @GET("movies/{id}")
    suspend fun getMovieDetail(
        @Path("id") id: Int
    ): ApiResponse<MovieDetailDto>

    @GET("movies/{id}/reviews")
    suspend fun getMovieReviews(
        @Path("id") id: Int,
        @Query("page") page: Int = 1,
        @Query("per_page") perPage: Int = 20,
        /** newest | earliest | rating_desc | rating_asc | likes_desc */
        @Query("sort") sort: String? = null,
        /** Exact star value (0.5 - 5.0); null = no exact filter. */
        @Query("rating") rating: Float? = null,
        /** Inclusive range bounds (0.5 - 5.0); null = unbounded on that side. */
        @Query("rating_min") ratingMin: Float? = null,
        @Query("rating_max") ratingMax: Float? = null,
        /** all | friends | own | liked - the review source tab. */
        @Query("filter") filter: String? = null,
        /** Current user, needed by the friends / own / liked tabs. */
        @Query("viewer_user_id") viewerUserId: Int? = null
    ): PaginatedResponse<MovieReviewDto>

    @GET("movies/{id}/watched-users")
    suspend fun getMovieWatchedUsers(
        @Path("id") id: Int,
        @Query("filter") filter: String = "everyone",
        @Query("viewer_user_id") viewerUserId: Int? = null,
        @Query("limit") limit: Int? = null,
        @Query("prioritize_review") prioritizeReview: Boolean? = null
    ): ApiResponse<List<MovieWatchedUserDto>>

    @GET("movies/{id}/friends-want-to-watch")
    suspend fun getMovieFriendsWantToWatch(
        @Path("id") id: Int,
        @Query("viewer_user_id") viewerUserId: Int? = null,
        @Query("limit") limit: Int = 10
    ): ApiResponse<List<MovieSimpleUserDto>>
    
    @GET("persons/{id}")
    suspend fun getPersonDetail(
        @Path("id") id: Int
    ): ApiResponse<PersonDetailDto>
    
    @GET("films/category")
    suspend fun getFilmsByCategory(
        @Query("type") type: String,
        @Query("value") value: String,
        @Query("page") page: Int? = null,
        @Query("per_page") perPage: Int? = null
    ): ApiResponse<List<MovieCardDto>>

    @GET("filters/options")
    suspend fun getFilterOptions(): ApiResponse<FilterOptionsDto>

    @GET("geo/country")
    suspend fun getGeoCountry(): ApiResponse<GeoCountryDto>
    
    @GET("movies/{id}/media")
    suspend fun getMovieMedia(
        @Path("id") id: Int
    ): ApiResponse<MovieMediaDto>
    
    @GET("users/{userId}/profile")
    suspend fun getUserProfile(
        @Path("userId") userId: Int,
        /** Current viewer, so the owner's private pinned lists can be shown. */
        @Query("viewer_id") viewerId: Int? = null
    ): ApiResponse<UserProfileResponse>
    
    @PUT("users/{userId}/profile")
    suspend fun updateUserProfile(
        @Path("userId") userId: Int,
        @Body request: UpdateProfileRequest
    ): ApiResponse<ProfilePhotoResponse>
    
    @Multipart
    @POST("users/{userId}/profile/photo")
    suspend fun uploadProfilePhoto(
        @Path("userId") userId: Int,
        @Part photo: okhttp3.MultipartBody.Part
    ): ApiResponse<ProfilePhotoResponse>
    
    @retrofit2.http.DELETE("users/{userId}/profile/photo")
    suspend fun deleteProfilePhoto(
        @Path("userId") userId: Int
    ): SimpleResponse
    
    @PUT("users/{userId}/profile/backdrop")
    suspend fun updateUserBackdrop(
        @Path("userId") userId: Int,
        @Body request: UpdateBackdropRequest
    ): SimpleResponse
    
    @GET("users/{userId}/favorites")
    suspend fun getUserFavorites(
        @Path("userId") userId: Int
    ): ApiResponse<List<FavoriteMovieDetailDto>>
    
    @PUT("users/{userId}/favorites")
    suspend fun updateUserFavorites(
        @Path("userId") userId: Int,
        @Body request: UpdateFavoritesRequest
    ): SimpleResponse
    
    // User Activity Endpoints
    @GET("users/{userId}/films")
    suspend fun getUserFilms(
        @Path("userId") userId: Int,
        @Query("page") page: Int? = null,
        @Query("per_page") perPage: Int? = null
    ): ApiResponse<List<UserFilmDto>>
    
    @GET("users/{userId}/diary")
    suspend fun getUserDiary(
        @Path("userId") userId: Int,
        @Query("page") page: Int? = null,
        @Query("per_page") perPage: Int? = null
    ): ApiResponse<List<DiaryEntryDto>>
    
    @GET("popular-reviews")
    suspend fun getPopularReviews(
        @Query("limit") limit: Int = 10
    ): ApiResponse<List<UserReviewDto>>

    /** Home > Review > "New from friends": reviews by the people this user follows. */
    @GET("home/reviews-from-friends")
    suspend fun getReviewsFromFriends(
        @Query("user_id") userId: Int,
        @Query("limit") limit: Int = 10
    ): ApiResponse<List<UserReviewDto>>

    /** Home > List: the three public-list sections (no pagination, 10 rows each). */
    @GET("home/lists")
    suspend fun getHomeListSections(
        @Query("user_id") userId: Int,
        @Query("limit") limit: Int = 10
    ): ApiResponse<HomeListSectionsDto>

    @GET("home/popular-with-friends")
    suspend fun getPopularWithFriends(
        @Query("user_id") userId: Int
    ): ApiResponse<List<MovieCardDto>>

    @GET("home/film-interest")
    suspend fun getFilmInterest(
        @Query("user_id") userId: Int
    ): ApiResponse<List<MovieCardDto>>

    @GET("users/{userId}/reviews")
    suspend fun getUserReviews(
        @Path("userId") userId: Int
    ): ApiResponse<List<UserReviewDto>>
    
    @GET("users/{userId}/reviews/{reviewId}")
    suspend fun getReviewDetail(
        @Path("userId") userId: Int,
        @Path("reviewId") reviewId: Int
    ): ApiResponse<ReviewDetailDto>

    @GET("users/{userId}/diary/{diaryId}")
    suspend fun getDiaryDetail(
        @Path("userId") userId: Int,
        @Path("diaryId") diaryId: Int
    ): ApiResponse<ReviewDetailDto>
    
    @GET("users/{userId}/movies/{movieId}/watch-count")
    suspend fun getWatchCount(
        @Path("userId") userId: Int,
        @Path("movieId") movieId: Int
    ): ApiResponse<WatchCountDto>
    
    @DELETE("users/{userId}/reviews/{reviewId}")
    suspend fun deleteReview(
        @Path("userId") userId: Int,
        @Path("reviewId") reviewId: Int
    ): ApiResponse<Unit>
    
    @DELETE("users/{userId}/diary/{diaryId}")
    suspend fun deleteDiary(
        @Path("userId") userId: Int,
        @Path("diaryId") diaryId: Int
    ): ApiResponse<Unit>
    
    @POST("users/{userId}/reviews/{reviewId}/flag")
    suspend fun flagReview(
        @Path("userId") userId: Int,
        @Path("reviewId") reviewId: Int,
        @Body request: com.komputerkit.moview.data.api.FlagContentRequest
    ): ApiResponse<Unit>

    @GET("users/{userId}/likes")
    suspend fun getUserLikes(
        @Path("userId") userId: Int,
        @Query("page") page: Int? = null,
        @Query("per_page") perPage: Int? = null
    ): ApiResponse<List<UserFilmDto>>
    
    @GET("users/{userId}/watchlist")
    suspend fun getUserWatchlist(
        @Path("userId") userId: Int,
        @Query("page") page: Int? = null,
        @Query("per_page") perPage: Int? = null
    ): ApiResponse<List<UserFilmDto>>

    /** Profile "Liked → Reviews": other people's reviews this user liked. */
    @GET("users/{userId}/liked-reviews")
    suspend fun getUserLikedReviews(
        @Path("userId") userId: Int,
        @Query("page") page: Int? = null,
        @Query("per_page") perPage: Int? = null
    ): ApiResponse<List<UserReviewDto>>

    /** Profile "Liked → Lists": public lists this user liked. */
    @GET("users/{userId}/liked-lists")
    suspend fun getUserLikedLists(
        @Path("userId") userId: Int,
        @Query("page") page: Int? = null,
        @Query("per_page") perPage: Int? = null
    ): ApiResponse<List<FilmListDto>>
    
    @GET("events")
    suspend fun getEvents(): ApiResponse<List<EventDto>>

    @GET("events/sessions/{sessionId}/status")
    suspend fun getEventSessionStatus(
        @Path("sessionId") sessionId: Int
    ): ApiResponse<EventSessionStatusDto>

    @GET("events/{id}")
    suspend fun getEventDetail(@Path("id") id: Int): ApiResponse<EventDetailDto>

    /** Sessions of one date only, so switching dates never refetches the festival. */
    @GET("events/{id}/sessions")
    suspend fun getEventSessions(
        @Path("id") id: Int,
        @Query("tanggal") tanggal: String
    ): ApiResponse<List<EventSessionDto>>

    @GET("users/{userId}/followers")
    suspend fun getUserFollowers(
        @Path("userId") userId: Int,
        @Query("viewer_id") viewerId: Int? = null
    ): ApiResponse<List<UserFollowDto>>
    
    @GET("users/{userId}/following")
    suspend fun getUserFollowing(
        @Path("userId") userId: Int,
        @Query("viewer_id") viewerId: Int? = null
    ): ApiResponse<List<UserFollowDto>>
    
    @GET("users/{userId}/friends-activity")
    suspend fun getFriendsActivity(
        @Path("userId") userId: Int
    ): ApiResponse<List<FriendActivityDto>>
    
    @GET("users/{userId}/friends-activity-all")
    suspend fun getAllFriendsActivity(
        @Path("userId") userId: Int,
        @Query("page") page: Int? = null,
        @Query("per_page") perPage: Int? = null
    ): ApiResponse<List<FriendActivityDto>>
    
    @POST("users/{userId}/follow/{targetUserId}")
    suspend fun followUser(
        @Path("userId") userId: Int,
        @Path("targetUserId") targetUserId: Int
    ): SimpleResponse
    
    @DELETE("users/{userId}/follow/{targetUserId}")
    suspend fun unfollowUser(
        @Path("userId") userId: Int,
        @Path("targetUserId") targetUserId: Int
    ): SimpleResponse
    
    @GET("users/{userId}/is-following/{targetUserId}")
    suspend fun isFollowing(
        @Path("userId") userId: Int,
        @Path("targetUserId") targetUserId: Int
    ): ApiResponse<FollowStatusResponse>
    
    // Rating endpoints
    @POST("users/{userId}/movies/{movieId}/rating")
    suspend fun saveRating(
        @Path("userId") userId: Int,
        @Path("movieId") movieId: Int,
        @Body request: SaveRatingRequest
    ): ApiResponse<RatingResponse>
    
    @GET("users/{userId}/movies/{movieId}/rating")
    suspend fun getRating(
        @Path("userId") userId: Int,
        @Path("movieId") movieId: Int
    ): ApiResponse<RatingResponse>
    
    @DELETE("users/{userId}/movies/{movieId}/rating")
    suspend fun deleteRating(
        @Path("userId") userId: Int,
        @Path("movieId") movieId: Int
    ): SimpleResponse
    
    // Like endpoints
    @POST("users/{userId}/movies/{movieId}/like")
    suspend fun toggleLike(
        @Path("userId") userId: Int,
        @Path("movieId") movieId: Int
    ): ApiResponse<LikeResponse>
    
    @GET("users/{userId}/movies/{movieId}/like")
    suspend fun checkLike(
        @Path("userId") userId: Int,
        @Path("movieId") movieId: Int
    ): ApiResponse<LikeResponse>
    
    // Watchlist endpoints
    @POST("users/{userId}/movies/{movieId}/watchlist")
    suspend fun toggleWatchlist(
        @Path("userId") userId: Int,
        @Path("movieId") movieId: Int
    ): ApiResponse<WatchlistResponse>
    
    @GET("users/{userId}/movies/{movieId}/watchlist")
    suspend fun checkWatchlist(
        @Path("userId") userId: Int,
        @Path("movieId") movieId: Int
    ): ApiResponse<WatchlistResponse>
    
    // Review endpoints
    @POST("users/{userId}/movies/{movieId}/review")
    @FormUrlEncoded
    suspend fun saveReview(
        @Path("userId") userId: Int,
        @Path("movieId") movieId: Int,
        @Field("review") review: String,
        @Field("rating") rating: Float,
        @Field("contains_spoilers") containsSpoilers: Int,
        @Field("watched_at") watchedAt: String? = null,
        @Field("is_rewatch") isRewatch: Int = 0,
        @Field("diary_id") diaryId: Int? = null
    ): SaveReviewResponse
    
    @PUT("users/{userId}/reviews/{reviewId}")
    @FormUrlEncoded
    suspend fun updateReview(
        @Path("userId") userId: Int,
        @Path("reviewId") reviewId: Int,
        @Field("review") review: String,
        @Field("rating") rating: Float,
        @Field("contains_spoilers") containsSpoilers: Int,
        @Field("watched_at") watchedAt: String? = null
    ): SimpleResponse
    
    @GET("search")
    suspend fun search(
        @Query("q") query: String,
        @Query("type") type: String = "all",
        @Query("page") page: Int = 1,
        @Query("per_page") perPage: Int = 20
    ): ApiResponse<SearchResponse>
    
    // Review Comments
    @GET("reviews/{reviewId}/comments")
    suspend fun getReviewComments(
        @Path("reviewId") reviewId: Int
    ): ApiResponse<List<ReviewCommentDto>>
    
    @FormUrlEncoded
    @POST("users/{userId}/reviews/{reviewId}/comments")
    suspend fun addReviewComment(
        @Path("userId") userId: Int,
        @Path("reviewId") reviewId: Int,
        @Field("comment") comment: String,
        @Field("parent_id") parentId: Int? = null
    ): ApiResponse<ReviewCommentDto>
    
    @DELETE("users/{userId}/comments/{commentId}")
    suspend fun deleteReviewComment(
        @Path("userId") userId: Int,
        @Path("commentId") commentId: Int
    ): ApiResponse<Any>
    
    @POST("users/{userId}/comments/{commentId}/flag")
    suspend fun flagReviewComment(
        @Path("userId") userId: Int,
        @Path("commentId") commentId: Int,
        @Body request: com.komputerkit.moview.data.api.FlagContentRequest
    ): ApiResponse<Any>
    
    // Review Likes
    @POST("users/{userId}/reviews/{reviewId}/like")
    suspend fun toggleReviewLike(
        @Path("userId") userId: Int,
        @Path("reviewId") reviewId: Int
    ): ApiResponse<ReviewLikeResponse>
    
    @GET("users/{userId}/reviews/{reviewId}/like")
    suspend fun checkReviewLike(
        @Path("userId") userId: Int,
        @Path("reviewId") reviewId: Int
    ): ApiResponse<ReviewLikeResponse>
    
    @GET("users/{userId}/movies/{movieId}/liked-reviews")
    suspend fun getLikedReviewsForMovie(
        @Path("userId") userId: Int,
        @Path("movieId") movieId: Int
    ): ApiResponse<List<LikedReviewDto>>
    
    // Rewatch check for activity badge
    @GET("users/{userId}/films/{filmId}/has-rewatch")
    suspend fun hasRewatch(
        @Path("userId") userId: Int,
        @Path("filmId") filmId: Int
    ): ApiResponse<HasRewatchResponse>
    
    @GET("users/{userId}/films/{filmId}/activity")
    suspend fun getUserFilmActivity(
        @Path("userId") userId: Int,
        @Path("filmId") filmId: Int
    ): ApiResponse<UserFilmActivityResponse>
    
    // Notifications
    @GET("users/{userId}/notifications")
    suspend fun getNotifications(
        @Path("userId") userId: Int
    ): ApiResponse<NotificationResponse>

    @GET("users/{userId}/notifications/unread-count")
    suspend fun getUnreadNotificationCount(
        @Path("userId") userId: Int
    ): ApiResponse<UnreadCountData>
    
    @PUT("users/{userId}/notifications/{notificationId}/read")
    suspend fun markNotificationAsRead(
        @Path("userId") userId: Int,
        @Path("notificationId") notificationId: Int
    ): ApiResponse<Any>
    
    @PUT("users/{userId}/notifications/read-all")
    suspend fun markAllNotificationsAsRead(
        @Path("userId") userId: Int
    ): ApiResponse<Any>

    @GET("schedules")
    suspend fun getSchedules(
        @Query("movie_id") movieId: Int
    ): ApiResponse<List<ScheduleDto>>

    @GET("cinema-cities")
    suspend fun getCinemaCities(): ApiResponse<List<String>>

    @GET("seats/layout")
    suspend fun getSeatLayout(
        @Query("schedule_id") scheduleId: Int
    ): ApiResponse<SeatLayoutResponseDto>

    @POST("payment/create")
    suspend fun createPayment(
        @Body request: CreatePaymentRequest
    ): ApiResponse<CreatePaymentResponseDto>

    @POST("payment/status")
    suspend fun syncPaymentStatus(
        @Body request: SyncPaymentStatusRequest
    ): ApiResponse<SyncPaymentStatusResponseDto>

    @POST("promos/validate")
    suspend fun validatePromo(
        @Body request: ValidatePromoRequest
    ): ApiResponse<ValidatePromoResponseDto>

    @GET("users/{userId}/tickets")
    suspend fun getUserTickets(
        @Path("userId") userId: Int
    ): ApiResponse<List<UserTicketHistoryDto>>

    @GET("users/{userId}/tickets/{orderId}/qr")
    suspend fun getTicketQrDetail(
        @Path("userId") userId: Int,
        @Path("orderId") orderId: Int,
        @Query("ticket_code") ticketCode: String
    ): ApiResponse<TicketQrDetailDto>

    @POST("tickets/scan")
    suspend fun scanTicket(
        @Body request: TicketScanRequest
    ): ApiResponse<TicketScanResponseDto>

    @GET("movies/now-showing")
    suspend fun getNowShowing(
        @Query("limit") limit: Int = 10
    ): ApiResponse<List<TheatricalMovieDto>>

    @GET("movies/now-showing")
    suspend fun getNowShowingPaged(
        @Query("page") page: Int = 1,
        @Query("per_page") perPage: Int = 20
    ): PaginatedResponse<TheatricalMovieDto>

    @GET("movies/preorder")
    suspend fun getPreorder(
        @Query("limit") limit: Int = 0
    ): ApiResponse<List<TheatricalMovieDto>>

    @GET("movies/upcoming")
    suspend fun getUpcoming(
        @Query("limit") limit: Int = 0
    ): ApiResponse<List<TheatricalMovieDto>>

    @GET("movies/upcoming")
    suspend fun getUpcomingPaged(
        @Query("page") page: Int = 1,
        @Query("per_page") perPage: Int = 20
    ): PaginatedResponse<TheatricalMovieDto>

    @GET("movies/coming-soon")
    suspend fun getComingSoon(
        @Query("limit") limit: Int = 0
    ): ApiResponse<List<TheatricalMovieDto>>

    @GET("movies/coming-soon")
    suspend fun getComingSoonPaged(
        @Query("page") page: Int = 1,
        @Query("per_page") perPage: Int = 20
    ): PaginatedResponse<TheatricalMovieDto>

    @GET("academy-award-nominees")
    suspend fun getAcademyAwardNominees(): ApiResponse<List<MovieCardDto>>

    // Change Media endpoints
    @POST("users/{userId}/change-media")
    suspend fun setChangeMedia(
        @Path("userId") userId: Int,
        @Body request: ChangeMediaRequest
    ): ApiResponse<ChangeMediaResponseDto>

    @GET("users/{userId}/movies/{movieId}/custom-media")
    suspend fun getCustomMedia(
        @Path("userId") userId: Int,
        @Path("movieId") movieId: Int,
        @Query("type") type: String = "films",
        @Query("diaries_id") diariesId: Int? = null,
        @Query("favorite_id") favoriteId: Int? = null
    ): ApiResponse<Map<String, ChangeMediaResponseDto?>>

    @DELETE("users/{userId}/movies/{movieId}/change-media")
    suspend fun deleteChangeMedia(
        @Path("userId") userId: Int,
        @Path("movieId") movieId: Int,
        @Query("type") type: String = "films",
        @Query("media_category") mediaCategory: String? = null
    ): SimpleResponse

    @POST("users/{userId}/batch-display-media")
    suspend fun batchDisplayMedia(
        @Path("userId") userId: Int,
        @Body request: BatchDisplayMediaRequest
    ): ApiResponse<Map<String, DisplayMediaEntry>>

    @GET("movies/{movieId}/display-media")
    suspend fun getDisplayMedia(
        @Path("movieId") movieId: Int,
        @Query("viewer_user_id") viewerUserId: Int? = null,
        @Query("type") type: String = "films",
        @Query("diaries_id") diariesId: Int? = null,
        @Query("favorite_id") favoriteId: Int? = null
    ): ApiResponse<DisplayMediaEntry>

    // -----------------------------------------------------------------------
    // Film lists
    // -----------------------------------------------------------------------

    @GET("users/{userId}/lists")
    suspend fun getUserLists(
        @Path("userId") userId: Int,
        @Query("viewer_id") viewerId: Int? = null,
        /** When set, each list reports whether it already contains this film. */
        @Query("movie_id") movieId: Int? = null
    ): ApiResponse<List<FilmListDto>>

    @POST("users/{userId}/lists")
    suspend fun createFilmList(
        @Path("userId") userId: Int,
        @Body request: CreateFilmListRequest
    ): ApiResponse<FilmListDto>

    @PUT("users/{userId}/lists/{listId}")
    suspend fun updateFilmList(
        @Path("userId") userId: Int,
        @Path("listId") listId: Int,
        @Body request: UpdateFilmListRequest
    ): ApiResponse<FilmListDto>

    @DELETE("users/{userId}/lists/{listId}")
    suspend fun deleteFilmList(
        @Path("userId") userId: Int,
        @Path("listId") listId: Int
    ): SimpleResponse

    @GET("lists/{listId}")
    suspend fun getFilmList(
        @Path("listId") listId: Int,
        @Query("viewer_id") viewerId: Int? = null
    ): ApiResponse<FilmListDto>

    @POST("users/{userId}/lists/{listId}/items")
    suspend fun addFilmListItems(
        @Path("userId") userId: Int,
        @Path("listId") listId: Int,
        @Body request: AddListItemsRequest
    ): ApiResponse<FilmListDto>

    @DELETE("users/{userId}/lists/{listId}/items/{movieId}")
    suspend fun removeFilmListItem(
        @Path("userId") userId: Int,
        @Path("listId") listId: Int,
        @Path("movieId") movieId: Int
    ): ApiResponse<FilmListDto>

    @PUT("users/{userId}/lists/{listId}/order")
    suspend fun reorderFilmList(
        @Path("userId") userId: Int,
        @Path("listId") listId: Int,
        @Body request: ReorderListRequest
    ): SimpleResponse

    @PUT("users/{userId}/lists/{listId}/backdrop")
    suspend fun setFilmListBackdrop(
        @Path("userId") userId: Int,
        @Path("listId") listId: Int,
        @Body request: SetListBackdropRequest
    ): ApiResponse<FilmListDto>

    @PUT("users/{userId}/lists/{listId}/items/{movieId}/media")
    suspend fun setFilmListItemMedia(
        @Path("userId") userId: Int,
        @Path("listId") listId: Int,
        @Path("movieId") movieId: Int,
        @Body request: SetItemMediaRequest
    ): ApiResponse<FilmListDto>

    @GET("movies/{movieId}/list-artwork")
    suspend fun getMovieArtwork(
        @Path("movieId") movieId: Int
    ): ApiResponse<MovieArtworkDto>

    @GET("lists/{listId}/backdrop-movies")
    suspend fun getListBackdropMovies(
        @Path("listId") listId: Int,
        @Query("viewer_id") viewerId: Int? = null
    ): ApiResponse<List<BackdropMovieDto>>

    @GET("lists/{listId}/comments")
    suspend fun getListComments(
        @Path("listId") listId: Int,
        @Query("viewer_id") viewerId: Int? = null
    ): ApiResponse<List<FilmListCommentDto>>

    /** Toggle the viewer's like on a list. */
    @POST("users/{userId}/lists/{listId}/like")
    suspend fun toggleListLike(
        @Path("userId") userId: Int,
        @Path("listId") listId: Int
    ): ApiResponse<ListLikeDto>

    /** Current like state + total like count for a list. */
    @GET("users/{userId}/lists/{listId}/like")
    suspend fun checkListLike(
        @Path("userId") userId: Int,
        @Path("listId") listId: Int
    ): ApiResponse<ListLikeDto>

    /** Pin a list to the profile (max 2 per user). */
    @POST("users/{userId}/lists/{listId}/pin")
    suspend fun pinList(
        @Path("userId") userId: Int,
        @Path("listId") listId: Int
    ): ApiResponse<ListPinDto>

    /** Remove a list from the profile's pinned lists. */
    @DELETE("users/{userId}/lists/{listId}/pin")
    suspend fun unpinList(
        @Path("userId") userId: Int,
        @Path("listId") listId: Int
    ): ApiResponse<ListPinDto>

    /** Public lists that contain a film; [scope] = all | friends | own | liked. */
    @GET("movies/{movieId}/lists")
    suspend fun getMovieLists(
        @Path("movieId") movieId: Int,
        @Query("viewer_id") viewerId: Int? = null,
        @Query("scope") scope: String = "all",
        /** latest | earliest | popular (like count) */
        @Query("sort") sort: String = "latest"
    ): ApiResponse<List<FilmListDto>>

    @POST("users/{userId}/lists/{listId}/comments")
    suspend fun addListComment(
        @Path("userId") userId: Int,
        @Path("listId") listId: Int,
        @Body request: AddListCommentRequest
    ): ApiResponse<FilmListCommentDto>

    @DELETE("users/{userId}/lists/{listId}/comments/{commentId}")
    suspend fun deleteListComment(
        @Path("userId") userId: Int,
        @Path("listId") listId: Int,
        @Path("commentId") commentId: Int
    ): ApiResponse<Any>

    @POST("users/{userId}/lists/{listId}/comments/{commentId}/flag")
    suspend fun flagListComment(
        @Path("userId") userId: Int,
        @Path("listId") listId: Int,
        @Path("commentId") commentId: Int,
        @Body request: com.komputerkit.moview.data.api.FlagContentRequest
    ): ApiResponse<Any>
}
