<?php

namespace App\Exceptions;

use RuntimeException;

/**
 * Friendly, user-facing TMDB error. The message is safe to show in the admin UI
 * (never contains the API key or raw upstream stack traces).
 */
class TmdbException extends RuntimeException
{
}
