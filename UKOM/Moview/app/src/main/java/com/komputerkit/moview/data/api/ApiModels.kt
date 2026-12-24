package com.komputerkit.moview.data.api

data class ApiResponse<T>(
    val success: Boolean,
    val data: T?,
    val message: String? = null,
    val pagination: Pagination? = null,
    /** Optional row total (e.g. lists for a movie), used for card counters. */
    val total: Int? = null
)

data class SimpleResponse(
    val success: Boolean,
    val message: String? = null
)

data class SaveReviewResponse(
    val success: Boolean,
    val message: String? = null,
    val review_id: Int? = null,
    val diary_id: Int? = null
)

data class SaveReviewResult(
    val success: Boolean,
    val diaryId: Int = 0,
    val reviewId: Int? = null,
    val message: String? = null
)

data class PaginatedResponse<T>(
    val success: Boolean,
    val data: List<T>,
    val pagination: Pagination
)

data class Pagination(
    val current_page: Int,
    val last_page: Int,
    val per_page: Int,
    val total: Int
)

data class HomeResponse(
    val popular_this_week: List<MovieCardDto>,
    val new_from_friends: List<FriendReviewDto>
)

/**
 * Home > List tab: the three list sections in one payload. Each section is
 * already capped at 10 rows server-side and a list never appears twice.
 */
data class HomeListSectionsDto(
    val popular_this_week: List<FilmListDto> = emptyList(),
    val new_from_friends: List<FilmListDto> = emptyList(),
    val popular_with_friends: List<FilmListDto> = emptyList()
)

data class ScheduleDto(
    val schedule_id: Int,
    val cinema_name: String,
    val cinema_location: String,
    val service_name: String?,
    val studio_name: String,
    val studio_type: String?,
    val status: String?,
    val is_open: Boolean? = null,
    val show_date: String,
    val show_time: String,
    val ticket_price: Double,
    /** Cheapest / priciest seat in the studio (base price + seat type surcharge). */
    val price_min: Double? = null,
    val price_max: Double? = null
)

data class SeatTypeDefinitionDto(
    val key: String,
    val label: String? = null,
    val color: String? = null,
    val price_multiplier: Double? = null,
    val purchase_mode: String? = null,
    val is_builtin: Boolean? = null
)

data class SeatLayoutResponseDto(
    val studio_id: Int,
    val row_direction: String? = null,
    val rows: Int,
    val columns: Int,
    val seat_type_definitions: List<SeatTypeDefinitionDto>? = null,
    val seats: List<SeatLayoutSeatDto>
)

data class SeatLayoutSeatDto(
    val seat_id: Int?,
    val seat_code: String?,
    val row: String?,
    val row_index: Int,
    val column: Int,
    val seat_type: String,
    val seat_group: String? = null,
    val is_active: Boolean? = null,
    val price: Double? = null,
    val status: String?
)

data class CreatePaymentRequest(
    val user_id: Int,
    val schedule_id: Int,
    val selected_seats: List<Int>,
    val promo_code: String? = null
)

data class CreatePaymentResponseDto(
    val order_id: Int,
    val order_code: String,
    val snap_token: String,
    val redirect_url: String?,
    val discount_amount: Int? = null,
    val gross_amount: Int? = null
)

data class ValidatePromoRequest(
    val user_id: Int,
    val schedule_id: Int,
    val selected_seats: List<Int>,
    val promo_code: String
)

data class ValidatePromoResponseDto(
    val code: String,
    val description: String?,
    val discount_amount: Int
)

data class SyncPaymentStatusRequest(
    val order_code: String
)

data class SyncPaymentStatusResponseDto(
    val order_code: String,
    val order_status: String,
    val transaction_status: String?,
    val payment_type: String?,
    val actions: List<MidtransActionDto>? = null,
    val redirect_url: String? = null
)

data class MidtransActionDto(
    val name: String?,
    val method: String?,
    val url: String?
)

data class UserTicketHistoryDto(
    val order_id: Int,
    val order_code: String,
    val ticket_code: String?,
    val order_status: String,
    val total_price: Double?,
    val payment_method: String?,
    val is_scanned: Boolean,
    val scanned_at: String?,
    val movie: UserTicketMovieDto,
    val cinema: UserTicketCinemaDto,
    val studio: UserTicketStudioDto,
    val schedule: UserTicketScheduleDto,
    val seats: List<UserTicketSeatDto>,
    /** Festival sessions: session title, else the first film title. */
    val judul_tampil: String? = null,
    /** Festival sessions: session poster, else the first film poster. */
    val poster_url: String? = null,
    /** Ordered line-up, only for multi-film sessions. */
    val films: List<TicketMovieRefDto> = emptyList(),
    /** LSF classification of the session (SU / 13+ / 17+ / 21+). */
    val usia: String? = null
)

data class TicketMovieRefDto(
    val id: Int = 0,
    val title: String
)

data class UserTicketMovieDto(
    val id: Int,
    val title: String,
    val poster_path: String?
)

data class UserTicketCinemaDto(
    val name: String
)

data class UserTicketStudioDto(
    val name: String,
    val type: String?
)

data class UserTicketScheduleDto(
    val show_date: String?,
    val show_time: String?
)

data class UserTicketSeatDto(
    val seat_id: Int,
    val seat_code: String?
)

data class TicketQrDetailDto(
    val order_id: Int,
    val ticket_code: String,
    val qr_token: String? = null,
    val order_status: String,
    val is_scanned: Boolean = false,
    val is_used: Boolean = false,
    val is_expired: Boolean = false,
    val scanned_at: String? = null,
    val movie: UserTicketMovieDto,
    val cinema: TicketQrCinemaDto,
    val studio: UserTicketStudioDto,
    val schedule: UserTicketScheduleDto,
    val seats: List<UserTicketSeatDto> = emptyList(),
    val judul_tampil: String? = null,
    val poster_url: String? = null,
    val films: List<TicketMovieRefDto> = emptyList(),
    val usia: String? = null
)

data class TicketQrCinemaDto(
    val name: String,
    val location: String?
)

data class TicketScanRequest(
    val ticket_code: String? = null,
    val qr_code: String? = null
)

data class TicketScanResponseDto(
    val order_id: Int,
    val ticket_code: String,
    val is_scanned: Boolean,
    val scanned_at: String?
)

// Gson leaves Kotlin non-null primitives at 0 (no constructor is called), so
// fields that not every endpoint returns must stay nullable and be defaulted
// by the mapper — a non-null Int here would arrive as 0 on /films/category.
data class MovieCardDto(
    val id: Int,
    val title: String?,
    val year: Int?,
    val duration: String?,
    val rating: String?,
    val poster_path: String?,
    val backdrop_path: String?,
    val genres: List<String>?,
    val countries: List<String>?,
    val languages: List<String>?,
    val themes: List<String>? = null,
    val average_rating: Float?,
    val watched_count: Int?,
    val primary_release_date: String? = null,
    val friend_count: Int? = null,
    val production_houses: List<String>? = null
)

data class FriendReviewDto(
    val review_id: Int,
    val user: UserDto,
    val movie: MovieCardDto,
    val rating: Float,
    val created_at: String
)

data class FriendActivityDto(
    val id: Int,
    val activity_type: String, // "diary" or "review"
    val user: FriendActivityUserDto,
    val movie: FriendActivityMovieDto,
    val rating: Float,
    val is_rewatched: Boolean,
    val has_review: Boolean,
    val review_id: Int,
    val diary_id: Int,
    val timestamp: Long,
    val like_count: Int
)

data class FriendActivityUserDto(
    val id: Int,
    val username: String,
    val display_name: String?,
    val profile_photo: String?
)

data class FriendActivityMovieDto(
    val id: Int,
    val title: String,
    val poster_path: String?,
    val year: Int? = null
)

data class UserDto(
    val id: Int,
    val username: String
)

data class MovieDetailDto(
    val id: Int,
    val title: String?,
    val original_title: String? = null,
    val year: Int?,
    val duration: String?,
    val rating: String?,
    val lsf_rating: String? = null,
    val synopsis: String?,
    val poster_path: String?,
    val backdrop_path: String?,
    val trailer_url: String?,
    val genres: List<String>?,
    val themes: List<String>? = null,
    val directors: List<DirectorDto>?,
    val cast: List<CastDto>?,
    val crew: List<CrewJobDto>?,
    val statistics: StatisticsDto?,
    val streaming_services: List<StreamingServiceDto>?,
    val theatrical_services: List<TheatricalServiceDto>?,
    val details: MovieDetailsDto?,
    val release_status: String? = null,
    val movie_releases: List<MovieReleaseDto>? = null,
    val related_movies: List<RelatedMovieDto>? = null,
    val similar_movies: List<RelatedMovieDto>? = null
)

data class RelatedMovieDto(
    val id: Int,
    val title: String?,
    val original_title: String? = null,
    val year: Int?,
    val poster_path: String?,
    val backdrop_path: String? = null
)

data class MovieReleaseDto(
    val type: String,
    val type_label: String,
    val country_code: String? = null,
    val country_name: String? = null,
    val flag_emoji: String? = null,
    val name: String? = null,
    val release_date: String? = null
)

data class DirectorDto(
    val id: Int,
    val name: String,
    val photo_url: String?
)

data class CastDto(
    val id: Int,
    val name: String,
    val character: String,
    val photo_url: String?
)

data class CrewJobDto(
    val job: String,
    val people: List<CrewPersonDto>
)

data class CrewPersonDto(
    val id: Int,
    val name: String,
    val photo_url: String?
)

data class StatisticsDto(
    val watched_count: Int,
    val reviews_count: Int,
    val average_rating: Float,
    val rating_distribution: Map<String, Int>
)

data class StreamingServiceDto(
    val id: Int,
    val name: String,
    val logo_url: String?,
    val availability_type: String,
    val release_date: String?,
    val is_coming_soon: Boolean = false,
    val type: String? = null,
    val countries: List<CountryAvailabilityDto>? = null,
    val availabilities: List<AvailabilityEntryDto>? = null
)

data class AvailabilityEntryDto(
    val availability_type: String,
    val available_from: String? = null,
    val is_coming_soon: Boolean = false,
    val countries: List<CountryAvailabilityDto>? = null
)

data class TheatricalServiceDto(
    val id: Int,
    val name: String,
    val logo_url: String?,
    val release_date: String?,
    val is_coming_soon: Boolean = false,
    val type: String? = null
)

data class CountryAvailabilityDto(
    val code: String? = null,
    val name: String? = null
)

data class GeoCountryDto(
    val country_code: String?,
    val country_name: String? = null,
    val source: String? = null
)

data class MovieDetailsDto(
    val original_language: String?,
    val spoken_languages: List<String>,
    val production_countries: List<String>,
    val production_companies: List<String>
)

data class PersonDetailDto(
    val id: Int,
    val name: String,
    val photo_url: String?,
    val bio: String?,
    val date_of_birth: String?,
    val nationality: String?,
    val primary_role: String?,
    val filmography: Map<String, List<FilmographyItemDto>>
)

data class FilmographyItemDto(
    val id: Int,
    val title: String,
    val year: Int,
    val poster_path: String?,
    val character: String?
)

data class MovieMediaDto(
    val posters: List<MediaItemDto>,
    val backdrops: List<MediaItemDto>
)

data class MediaItemDto(
    val id: Int,
    val file_path: String,
    val is_default: Boolean
)

// Authentication DTOs
data class LoginRequest(
    val identifier: String,
    val password: String,
    // Cloudflare Turnstile token from the embedded widget page.
    val turnstile_token: String? = null
)

data class GoogleLoginRequest(
    val email: String,
    val display_name: String,
    val google_id: String
)

data class ForgotPasswordRequest(
    val email: String,
    val turnstile_token: String? = null
)

// Auth hero credits ("Scene from [Title] ([Year])") + each page's backdrop URL
// (database movie backdrop served at TMDB w1280).
data class AuthHeroCreditsDto(
    val login: HeroCreditDto? = null,
    val register: HeroCreditDto? = null,
    val forgot: HeroCreditDto? = null,
    val otp: HeroCreditDto? = null
)

data class HeroCreditDto(
    val movie_id: Int? = null,
    val title: String? = null,
    val year: Int? = null,
    val backdrop_url: String? = null
)

data class RegisterRequest(
    val username: String,
    val email: String,
    val password: String,
    val turnstile_token: String? = null
)

// Register step 1 responds with the OTP destination email (no session yet).
data class RegisterOtpResponse(
    val email: String
)

data class VerifyOtpRequest(
    val email: String,
    val code: String
)

data class ResendOtpRequest(
    val email: String,
    val turnstile_token: String? = null
)

// --- Change password: step 1 emails the code; step 2 sends the new password
// AND the code in one request. The server verifies the purpose-bound OTP
// (expiry + max 3 wrong attempts) before replacing the password, so the
// password is never transmitted or stored before verification. ---
data class ChangePasswordOtpRequest(
    val email: String
)

data class ChangePasswordRequest(
    val email: String,
    val code: String,
    val password: String
)

// --- Delete account: proof is either a verified OTP code (email/password
// account, verified in this very call) or a fresh google_id from a
// re-login (Google account). ---
data class DeleteAccountOtpRequest(
    val email: String
)

data class DeleteAccountRequest(
    val email: String,
    val code: String? = null,
    val google_id: String? = null
)

data class LoginResponse(
    val user: UserInfoDto? = null,
    val token: String? = null,
    // 2FA challenge: no user/token yet, only a short-lived temporary token.
    val requires_two_factor: Boolean = false,
    val two_factor_token: String? = null,
    val email: String? = null,
    val expires_in: Int? = null
)

// --- Two-factor authentication ---
data class TwoFactorVerifyRequest(
    val two_factor_token: String,
    val code: String
)

data class TwoFactorResendRequest(
    val two_factor_token: String
)

data class TwoFactorPasswordRequest(
    val password: String
)

data class TwoFactorEnableRequest(
    val code: String
)

data class TwoFactorDisableRequest(
    val password: String,
    val code: String
)

data class UserInfoDto(
    val id: Int,
    val username: String,
    val email: String,
    val role: String,
    val joined_at: String
)

// Profile DTOs
data class UserProfileResponse(
    val user: UserBasicInfoDto,
    val profile: ProfileInfoDto,
    val favorites: List<FavoriteMovieDto>,
    val statistics: UserStatisticsDto,
    /** Pinned lists on the profile, oldest pin first (max 2). */
    val pinned_lists: List<FilmListDto> = emptyList()
)

data class UserBasicInfoDto(
    val id: Int,
    val username: String,
    val email: String,
    val role: String,
    val joined_at: String,
    /** "google" for Google Sign-In accounts, otherwise "manual". */
    val auth_provider: String? = null,
    /** Official (verified) account: shows the badge next to the name. */
    val is_official: Boolean = false,
    /** Email/password accounts: whether login requires an emailed OTP. */
    val two_factor_enabled: Boolean = false
)

data class ProfileInfoDto(
    val display_name: String,
    val profile_photo_url: String?,
    val backdrop_url: String?,
    val backdrop_enabled: Boolean = false,
    /** The custom backdrop exactly as stored; null when the user never picked one. */
    val custom_backdrop_url: String? = null,
    /** True when the user explicitly chose the backdrop above. */
    val backdrop_is_custom: Boolean = false,
    val bio: String,
    val location: String,
    val social_link: String? = null
)

data class FavoriteMovieDto(
    val id: Int,
    val title: String,
    val year: Int,
    val poster_path: String?,
    val backdrop_path: String?,
    val position: Int,
    val favorite_id: Int? = null
)

data class UserStatisticsDto(
    val films: Int,
    val diary: Int,
    val reviews: Int,
    val watchlist: Int,
    val lists: Int = 0,
    val likes: Int,
    val followers: Int,
    val following: Int,
    val total_ratings: Int? = 0,
    val rating_distribution: Map<String, Int>? = emptyMap()
)

// User Activity DTOs
data class UserFilmDto(
    val id: Int,
    val title: String,
    val year: Int,
    val poster_path: String?,
    val rating: Float? = null,
    val average_rating: Float? = null,
    val genres: List<String> = emptyList(),
    val countries: List<String> = emptyList(),
    val languages: List<String> = emptyList(),
    val themes: List<String> = emptyList(),
    val rated_at: String? = null,
    val liked_at: String? = null,
    val added_at: String? = null,
    val is_liked: Boolean? = null,
    val is_in_watchlist: Boolean? = null,
    val primary_release_date: String? = null,
    // Filter metadata: same duration/popularity sources as the list payload.
    // Nullable on purpose: Gson skips Kotlin defaults for absent fields.
    val duration: String? = null,
    val watched_count: Int? = null,
    val production_houses: List<String>? = null
)

data class FilterOptionsDto(
    val genres: List<String> = emptyList(),
    val countries: List<String> = emptyList(),
    val languages: List<String> = emptyList(),
    val themes: List<String> = emptyList(),
    val production_houses: List<String> = emptyList()
)

data class DiaryEntryDto(
    val diary_id: Int,
    val film_id: Int,
    val movie_id: Int,
    val title: String,
    val year: String,
    val poster_path: String?,
    val watched_at: String,
    val note: String?,
    val review_id: Int?,
    val rating: Float?,
    val review_content: String?,
    val is_liked: Boolean,
    val is_rewatched: Boolean = false,
    val type: String,  // "review" or "log"
    val created_at: String
)

data class WatchCountDto(
    val watch_count: Int,
    val rewatch_count: Int = 0,
    val entry_type: String = "none",       // "reviewed", "logged", or "none"
    val latest_review_id: Int? = null,
    val latest_diary_id: Int? = null
)

data class MovieReviewUserDto(
    val id: Int,
    val username: String,
    val profile_photo: String?
)

data class MovieReviewDto(
    val id: Int,
    val user: MovieReviewUserDto,
    val rating: Float?,
    val title: String?,
    val content: String?,
    val is_spoiler: Boolean = false,
    val is_liked: Boolean = false,
    val created_at: String
)

data class MovieWatchedUserDto(
    val user: MovieReviewUserDto,
    val rating: Float?,
    val review_id: Int?,
    val has_like: Boolean,
    val has_review: Boolean
)

data class MovieSimpleUserDto(
    val id: Int,
    val username: String,
    val profile_photo: String?
)

data class UserReviewDto(
    val review_id: Int,
    val id: Int,
    val title: String,
    val year: String,  // Changed from Int to String to match backend
    val poster_path: String?,
    val backdrop_path: String? = null,
    val rating: Float?,  // 0.5 increments, supports half-star
    val is_liked: Boolean = false,
    val is_rewatched: Boolean = false,
    val watched_at: String?,
    val review_title: String?,
    val content: String,
    val is_spoiler: Boolean,
    val created_at: String,
    val diary_id: Int = 0,
    // Author block: sent by the review endpoints that show whose review it is
    // (liked reviews, Home > Review sections), so the row can show the author's
    // avatar and @username.
    val user_id: Int = 0,
    val username: String? = null,
    val display_name: String? = null,
    val profile_photo: String? = null,
    val is_official: Boolean = false,
    /** Likes the review received in the last 7 days (0 when not sent). */
    val like_count: Int = 0
)

data class ReviewDetailDto(
    val review_id: Int = 0,
    val diary_id: Int = 0,
    val user_id: Int,
    val movie_id: Int,
    val rating: Float?,
    val snapshot_is_liked: Boolean = false,  // Snapshot for icon next to stars
    val is_liked: Boolean = false,  // Current like status from review_likes
    val is_rewatched: Boolean = false,  // Whether review was written during rewatch
    val review_text: String?,
    val watched_at: String? = null,
    val created_at: String,
    val id: Int,
    val title: String,
    val year: String,
    val poster_path: String?,
    val backdrop_path: String?,
    val username: String,
    val display_name: String?,
    val profile_photo: String?,
    val like_count: Int = 0,
    val comment_count: Int = 0,
    val is_spoiler: Boolean = false
)

data class ReviewCommentDto(
    val id: Int,
    val review_id: Int,
    val user_id: Int,
    val content: String,
    val created_at: String,
    val username: String,
    val display_name: String?,
    val profile_photo: String?,
    val parent_id: Int? = null,
    val status: String = "published",
    val replies: List<ReviewCommentDto>? = null
)

data class UserFollowDto(
    val id: Int,
    val username: String,
    val display_name: String?,
    val profile_photo: String?,
    val bio: String?,
    val followed_at: String,
    val is_following: Boolean = false
)

data class ReviewLikeResponse(
    val is_liked: Boolean,
    val like_count: Int
)

data class LikedReviewDto(
    val review_id: Int,
    val user_id: Int,
    val username: String,
    val display_name: String?,
    val profile_photo: String?,
    val rating: Float
)

// Edit Profile DTOs
data class FavoriteMovieDetailDto(
    val id: Int,
    val title: String,
    val year: Int,
    val poster_path: String?,
    val backdrop_path: String?,
    val position: Int
)

data class ProfilePhotoResponse(
    val profile_photo_url: String
)

data class UpdateProfileRequest(
    val username: String,
    val bio: String,
    val location: String,
    val backdrop_enabled: Boolean,
    val social_link: String? = null,
    /**
     * Custom backdrop to keep. Only sent while the film it was chosen for is
     * still favorite #1; null when there is nothing to keep.
     */
    val backdrop_path: String? = null,
    /**
     * Explicit instruction to drop the stored custom backdrop (the user moved a
     * different film to position 1). The backend must not guess on its own.
     */
    val backdrop_clear: Boolean = false
)

data class UpdateBackdropRequest(
    val backdrop_path: String
)

data class UpdateFavoritesRequest(
    val favorites: List<Int?>  // film_ids in order [0-3], null for empty slots
)

data class SaveRatingRequest(
    val rating: Float  // 0-5 in 0.5 increments, 0 = watched without rating
)

data class RatingResponse(
    val rating: Float?,
    val is_watched: Boolean,
    val created_at: String? = null,
    val updated_at: String? = null
)

data class LikeResponse(
    val is_liked: Boolean
)

data class WatchlistResponse(
    val is_in_watchlist: Boolean
)

// Search Response Models
data class SearchResponse(
    val movies: List<MovieCardDto>? = null,
    val cast_crew: List<SearchPersonDto>? = null,
    val production_houses: List<SearchProductionHouseDto>? = null,
    val people: List<SearchUserDto>? = null,
    /** Paging metadata for the movie grid (null on older payloads). */
    val movies_pagination: Pagination? = null
)

data class SearchPersonDto(
    val id: Int,
    val name: String,
    val role: String,
    val known_for: String,
    val avatar_url: String?
)

data class SearchProductionHouseDto(
    val id: Int,
    val name: String
)

data class SearchUserDto(
    val id: Int,
    val username: String,
    val full_name: String,
    val avatar_url: String?,
    val films_count: Int,
    val reviews_count: Int
)

data class FollowStatusResponse(
    val isFollowing: Boolean
)

data class NotificationDto(
    val id: Int,
    val user_id: Int,
    val actor_id: Int,
    val actor_username: String,
    val actor_display_name: String?,
    val actor_profile_photo: String?,
    val type: String,
    val film_id: Int?,
    val related_id: Int?,
    val review_id: Int?,
    val comment_content: String?,
    val message: String,
    val rating: Float? = null,
    val list_id: Int? = null,
    val list_title: String? = null,
    val is_read: Boolean,
    val time_ago: String,
    val section: String,
    val movie_title: String?,
    val movie_poster: String?,
    val created_at: String
)

data class NotificationResponse(
    val today: List<NotificationDto>,
    val yesterday: List<NotificationDto>,
    val last_week: List<NotificationDto>
)

data class UnreadCountData(
    val unread_count: Int = 0
)

data class TheatricalMovieDto(
    val id: Int,
    val title: String,
    val program_name: String? = null,
    val poster: String?,
    val year: Int,
    val age_rating: String?,
    val lsf_rating: String? = null,
    val genre: String?,
    val release_date: String?,
    val is_coming_soon: Int,
    val is_preorder: Boolean,
    val has_schedule: Boolean,
    val release_type: String? = null,
    val country_code: String? = null,
    val country_name: String? = null
)

// Rewatch and User Film Activity
data class HasRewatchResponse(
    val has_rewatch: Boolean,
    val diary_count: Int
)

data class UserFilmActivityResponse(
    val movie: MovieInfoDto,
    val user: UserActivityInfoDto,
    val diaries: List<DiaryActivityDto>,
    val reviews: List<ReviewActivityDto>,
    val diary_count: Int,
    val review_count: Int
)

data class MovieInfoDto(
    val id: Int,
    val title: String,
    val year: Int,
    val poster_path: String?
)

data class UserActivityInfoDto(
    val id: Int,
    val username: String,
    val display_name: String
)

data class DiaryActivityDto(
    val diary_id: Int,
    val film_id: Int,
    val movie_id: Int,
    val title: String,
    val year: Int,
    val poster_path: String?,
    val watched_at: String,
    val note: String?,
    val rating: Float,
    val is_liked: Boolean,
    val is_rewatched: Boolean,
    val review_id: Int,
    val review_content: String?,
    val type: String,
    val created_at: String
)

data class ReviewActivityDto(
    val review_id: Int,
    val film_id: Int,
    val movie_id: Int,
    val title: String,
    val year: Int,
    val poster_path: String?,
    val rating: Float,
    val is_liked: Boolean,
    val watched_at: String?,
    val review_title: String?,
    val content: String,
    val is_spoiler: Boolean,
    val created_at: String,
    val updated_at: String,
    val diary_id: Int? = null
)

// Change Media DTOs
data class ChangeMediaRequest(
    val film_id: Int,
    val media_id: Int,
    val type: String,
    val diaries_id: Int? = null,
    val favorite_id: Int? = null
)

data class ChangeMediaResponseDto(
    val id: Int,
    val user_id: Int,
    val film_id: Int,
    val media_id: Int,
    val media_category: String,
    val media_path: String?,
    val type: String,
    val diaries_id: Int?,
    val favorite_id: Int?,
    val updated_at: String?
)

data class DisplayMediaItem(
    val id: Int?,
    val path: String?,
    val is_default: Boolean
)

data class DisplayMediaEntry(
    val poster: DisplayMediaItem?,
    val backdrop: DisplayMediaItem?
)

data class BatchDisplayMediaRequest(
    val film_ids: List<Int>,
    val type: String = "films"
)


// ---- Festival events ----

data class EventDto(
    val id: Int,
    val judul: String,
    val deskripsi: String?,
    val banner_url: String?,
    val tanggal_mulai: String,
    val tanggal_selesai: String,
    val nama_bioskop: String?,
    val harga_mulai: Double? = null,
    /** Server-computed (WIB): coming_soon | berlangsung | selesai. */
    val status_event: String? = null,
    /** Server-computed (WIB): the festival is over. */
    val selesai: Boolean = false,
    val sale_starts_at: String? = null,
    /** Server-computed (WIB): false while the sale window has not opened yet. */
    val penjualan_dibuka: Boolean? = null
)

data class EventFilmDto(
    val judul: String,
    val sinopsis: String?,
    val poster_url: String?,
    val durasi_menit: Int = 0,
    val usia: String? = null
)

data class EventSessionDto(
    val id: Int,
    val starts_at: String,
    val judul_sesi: String?,
    val poster_url: String?,
    val durasi_total_menit: Int,
    val usia: String?,
    val is_surprise: Boolean = false,
    val films: List<EventFilmDto> = emptyList(),
    val harga_min: Double? = null,
    val harga_maks: Double? = null,
    val sold_out: Boolean = false,
    /** tersedia | sold_out | belum_dibuka | selesai (computed on the server clock, WIB). */
    val status: String? = null,
    /** Studio + venue line next to the show time. */
    val nama_studio: String? = null,
    val tipe_studio: String? = null,
    val lokasi: String? = null
)

data class EventSessionStatusDto(
    val id: Int,
    val status: String,
    val tersedia: Boolean
)

data class EventDetailDto(
    val id: Int,
    val judul: String,
    val deskripsi: String?,
    val banner_url: String?,
    val tanggal_mulai: String,
    val tanggal_selesai: String,
    val nama_bioskop: String?,
    val alamat_bioskop: String? = null,
    val sale_starts_at: String?,
    /** Server-computed (WIB): false while the sale window has not opened yet. */
    val penjualan_dibuka: Boolean? = null,
    /** Server-computed (WIB): coming_soon | berlangsung | selesai. */
    val status_event: String? = null,
    /** Server-computed (WIB): the festival is over. */
    val selesai: Boolean = false,
    /** Dates (YYYY-MM-DD) that actually have a session. */
    val tanggal_sesi: List<String> = emptyList(),
    val sessions: List<EventSessionDto> = emptyList()
)

// ---------------------------------------------------------------------------
// Film lists
// ---------------------------------------------------------------------------

data class FilmListDto(
    val id: Int = 0,
    val user_id: Int = 0,
    /** Owner block: username + profile photo of the list author. */
    val user: FilmListCommentUserDto? = null,
    val title: String? = null,
    val description: String? = null,
    val type: String? = null,
    val visibility: String? = null,
    val use_backdrop: Boolean = false,
    val backdrop_media_id: Int? = null,
    val items_count: Int = 0,
    val poster_url: String? = null,
    val backdrop_url: String? = null,
    val poster_urls: List<String>? = null,
    val updated_at: String? = null,
    /** Present when the request was scoped to a movie_id. */
    val contains_movie: Boolean = false,
    val is_pinned: Boolean = false,
    val pinned_at: String? = null,
    val items: List<FilmListItemDto>? = null
)

/** Response of the list pin / unpin endpoints. */
data class ListPinDto(
    val is_pinned: Boolean = false,
    val pinned_count: Int = 0
)

/** Response of the list like toggle / check endpoints. */
data class ListLikeDto(
    val is_liked: Boolean = false,
    val like_count: Int = 0
)

data class FilmListItemDto(
    val movie_id: Int,
    val position: Int,
    val title: String? = null,
    val release_year: Int? = null,
    val age_rating: String? = null,
    val poster_url: String? = null,
    val backdrop_url: String? = null,
    val custom_poster: Boolean = false,
    val custom_backdrop: Boolean = false,
    val poster_media_id: Int? = null,
    val backdrop_media_id: Int? = null,
    // Display-only metadata for the list filter sheet (never sent back).
    val duration: String? = null,
    val watched_count: Int = 0,
    val average_rating: Float = 0f,
    val user_rating: Float? = null,
    val added_at: String? = null,
    val genres: List<String>? = null,
    val themes: List<String>? = null,
    val countries: List<String>? = null,
    val languages: List<String>? = null,
    val production_houses: List<String>? = null
)

data class CreateFilmListRequest(
    val title: String,
    val description: String? = null,
    val type: String = "plain",
    val visibility: String = "public",
    val movie_ids: List<Int>? = null,
    val backdrop_media_id: Int? = null,
    val use_backdrop: Boolean = false
)

data class UpdateFilmListRequest(
    val title: String,
    val description: String? = null,
    val type: String = "plain",
    val visibility: String = "public",
    val use_backdrop: Boolean = false,
    /** Full line-up: replaces the stored one when present. */
    val movie_ids: List<Int>? = null,
    val backdrop_media_id: Int? = null
)

data class SetListBackdropRequest(val backdrop_media_id: Int?)

data class AddListItemsRequest(val movie_ids: List<Int>)

data class ReorderListRequest(val movie_ids: List<Int>)

data class SetItemMediaRequest(
    val poster_media_id: Int? = null,
    val backdrop_media_id: Int? = null
)

data class MovieArtworkDto(
    val posters: List<ArtworkOptionDto>? = null,
    val backdrops: List<ArtworkOptionDto>? = null
)

data class ArtworkOptionDto(
    val id: Int,
    val url: String,
    val is_default: Boolean = false
)

data class BackdropMovieDto(
    val movie_id: Int = 0,
    val title: String? = null,
    val backdrops: List<ArtworkOptionDto>? = null
)

data class FilmListCommentDto(
    val id: Int = 0,
    val user: FilmListCommentUserDto? = null,
    val content: String = "",
    val created_at: String? = null,
    val time_ago: String? = null,
    val parent_id: Int? = null,
    val status: String = "published",
    val replies: List<FilmListCommentDto>? = null
)

data class FilmListCommentUserDto(
    val id: Int = 0,
    val username: String? = null,
    val profile_photo: String? = null,
    /** Owner is an official account (verified badge). */
    val is_official: Boolean = false
)

data class AddListCommentRequest(
    val content: String,
    val parent_id: Int? = null
)

/**
 * Body for the report/flag endpoints: the reason picked in the shared report
 * sheet plus the optional free-text detail (used by "Lainnya").
 */
data class FlagContentRequest(
    val reason: String? = null,
    val detail: String? = null
)

/**
 * One row of GET /login-history: a successful login on the signed-in account.
 * `is_current` marks the row of the device that is showing the screen.
 */
data class LoginHistoryDto(
    val id: Int = 0,
    val device_label: String? = null,
    val ip_address: String? = null,
    val login_method: String? = null,
    val created_at: String? = null,
    /** Epoch milliseconds (server-computed), used for relative time. */
    val created_at_ts: Long? = null,
    val is_current: Boolean = false
)

data class LoginHistoryData(
    val current_device: CurrentDeviceDto? = null,
    val history: List<LoginHistoryDto> = emptyList()
)

data class CurrentDeviceDto(
    val device_label: String? = null,
    val ip_address: String? = null
)
