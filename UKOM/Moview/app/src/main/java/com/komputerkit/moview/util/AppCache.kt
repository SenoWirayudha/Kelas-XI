package com.komputerkit.moview.util

/**
 * Tiny in-memory cache bookkeeping shared by the main-tab ViewModels.
 *
 * Data itself lives in each ViewModel's LiveData (kept alive because the tab
 * fragments are preserved by the navigation back stacks). This object tracks
 * a global version that is bumped whenever a mutating API call succeeds and
 * is cleared on logout / account switch, so each tab can decide whether its
 * cached data must be refreshed silently on resume.
 */
object AppCache {

    /** Monotonic version of the cache; changed means "invalidate". */
    @Volatile
    var version: Long = 0L
        private set

    /** Called after any successful non-GET API request. */
    fun invalidate() {
        version += 1L
    }

    /** Clears all cache state (logout / account switch). */
    fun clear() {
        version += 1L
    }
}
