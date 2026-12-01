package com.komputerkit.moview.util

/**
 * One password policy shared by every screen that creates or changes a
 * password. The backend enforces the same rule, so this is only the instant
 * feedback layer (checklist + submit gating).
 *
 * Login is deliberately not validated here: existing accounts with an older
 * password must still be able to sign in.
 */
object PasswordPolicy {

    const val MIN_LENGTH = 8
    const val MAX_LENGTH = 64

    const val MESSAGE =
        "Password minimal 8 karakter dan harus mengandung huruf, angka, dan simbol."

    fun hasLength(password: String) =
        password.length in MIN_LENGTH..MAX_LENGTH

    fun hasLetter(password: String) = password.any { it.isLetter() }

    fun hasDigit(password: String) = password.any { it.isDigit() }

    fun hasSymbol(password: String) = password.any { !it.isLetterOrDigit() }

    fun isValid(password: String) =
        hasLength(password) && hasLetter(password) && hasDigit(password) && hasSymbol(password)
}
