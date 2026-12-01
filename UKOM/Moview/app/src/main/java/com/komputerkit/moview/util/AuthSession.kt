package com.komputerkit.moview.util

/**
 * Holds the opaque bearer token issued at login so the HTTP interceptor can
 * attach it to every API call (ownership checks on orders/tickets need it).
 *
 * Populated from SharedPreferences on app start and updated on login/logout.
 */
object AuthSession {
    @Volatile
    var token: String? = null

    fun set(value: String?) {
        token = value?.takeIf { it.isNotBlank() }
    }

    fun clear() {
        token = null
    }
}
