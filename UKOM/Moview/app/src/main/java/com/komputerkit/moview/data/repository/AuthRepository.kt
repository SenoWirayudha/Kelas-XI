package com.komputerkit.moview.data.repository

import com.komputerkit.moview.data.api.AuthHeroCreditsDto
import com.komputerkit.moview.data.api.ChangePasswordOtpRequest
import com.komputerkit.moview.data.api.ChangePasswordRequest
import com.komputerkit.moview.data.api.DeleteAccountOtpRequest
import com.komputerkit.moview.data.api.DeleteAccountRequest
import com.komputerkit.moview.data.api.ForgotPasswordRequest
import com.komputerkit.moview.data.api.GoogleLoginRequest
import com.komputerkit.moview.data.api.LoginHistoryDto
import com.komputerkit.moview.data.api.LoginRequest
import com.komputerkit.moview.data.api.RegisterRequest
import com.komputerkit.moview.data.api.ResendOtpRequest
import com.komputerkit.moview.data.api.RetrofitClient
import com.komputerkit.moview.data.api.TwoFactorDisableRequest
import com.komputerkit.moview.data.api.TwoFactorEnableRequest
import com.komputerkit.moview.data.api.TwoFactorPasswordRequest
import com.komputerkit.moview.data.api.TwoFactorResendRequest
import com.komputerkit.moview.data.api.TwoFactorVerifyRequest
import com.komputerkit.moview.data.api.VerifyOtpRequest
import com.komputerkit.moview.util.AppCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class AuthRepository {
    
    private val apiService = RetrofitClient.movieApiService
    
    /**
     * Register step 1: asks the backend to email a 6-digit OTP. Success only
     * means "OTP sent" — the account is created after verifyOtp() succeeds.
     */
    suspend fun register(username: String, email: String, password: String, turnstileToken: String? = null): Result<RegisterOtpData> = withContext(Dispatchers.IO) {
        try {
            val request = RegisterRequest(username, email, password, turnstileToken)
            val response = apiService.register(request)
            
            if (response.success && response.data != null) {
                Result.success(RegisterOtpData(response.data.email))
            } else {
                Result.failure(Exception(response.message ?: "Registration failed"))
            }
        } catch (e: Exception) {
            e.printStackTrace()
            Result.failure(e)
        }
    }

    /** Register step 2: verify the 6-digit OTP; on success the account is
     *  created and a full session (token) is returned. */
    suspend fun verifyOtp(email: String, code: String): Result<LoginData> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.verifyOtp(VerifyOtpRequest(email, code))
            
            val user = response.data?.user
            val token = response.data?.token
            if (response.success && user != null && token != null) {
                val loginData = LoginData(
                    userId = user.id,
                    username = user.username,
                    email = user.email,
                    role = user.role,
                    token = token,
                    joinedAt = user.joined_at
                )
                Result.success(loginData)
            } else {
                Result.failure(Exception(response.message ?: "Verifikasi gagal"))
            }
        } catch (e: Exception) {
            e.printStackTrace()
            Result.failure(e)
        }
    }

    /** Requests a fresh OTP for a pending registration (60s server cooldown). */
    suspend fun resendOtp(email: String, turnstileToken: String? = null): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.resendOtp(ResendOtpRequest(email, turnstileToken))
            if (response.success) {
                Result.success(Unit)
            } else {
                Result.failure(Exception(response.message ?: "Gagal mengirim ulang kode"))
            }
        } catch (e: Exception) {
            e.printStackTrace()
            Result.failure(e)
        }
    }
    
    suspend fun login(identifier: String, password: String, turnstileToken: String? = null): Result<LoginOutcome> = withContext(Dispatchers.IO) {
        try {
            val request = LoginRequest(identifier, password, turnstileToken)
            val response = apiService.login(request)
            val data = response.data

            if (response.success && data != null) {
                // 2FA: server returned a short-lived temp token instead of a session.
                if (data.requires_two_factor) {
                    val tempToken = data.two_factor_token
                    if (tempToken.isNullOrBlank()) {
                        Result.failure(Exception("Gagal memulai verifikasi dua faktor"))
                    } else {
                        Result.success(
                            LoginOutcome.TwoFactorRequired(
                                email = data.email.orEmpty(),
                                tempToken = tempToken
                            )
                        )
                    }
                } else {
                    val user = data.user
                    val token = data.token
                    if (user != null && token != null) {
                        Result.success(
                            LoginOutcome.Session(
                                LoginData(
                                    userId = user.id,
                                    username = user.username,
                                    email = user.email,
                                    role = user.role,
                                    token = token,
                                    joinedAt = user.joined_at
                                )
                            )
                        )
                    } else {
                        Result.failure(Exception(response.message ?: "Login failed"))
                    }
                }
            } else {
                Result.failure(Exception(response.message ?: "Login failed"))
            }
        } catch (e: Exception) {
            e.printStackTrace()
            Result.failure(e)
        }
    }

    /** 2FA login step 2: verifies the temp token + emailed OTP and returns the
     *  real session. Login history is recorded by the server only here. */
    suspend fun verifyTwoFactorLogin(tempToken: String, code: String): Result<LoginData> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.verifyTwoFactorLogin(TwoFactorVerifyRequest(tempToken, code))
            val user = response.data?.user
            val token = response.data?.token
            if (response.success && user != null && token != null) {
                Result.success(
                    LoginData(
                        userId = user.id,
                        username = user.username,
                        email = user.email,
                        role = user.role,
                        token = token,
                        joinedAt = user.joined_at
                    )
                )
            } else {
                Result.failure(Exception(response.message ?: "Kode OTP salah. Coba lagi."))
            }
        } catch (e: Exception) {
            e.printStackTrace()
            Result.failure(e)
        }
    }

    /** 2FA login resend: emails a fresh code for the same temp token. */
    suspend fun resendTwoFactorLogin(tempToken: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.resendTwoFactorLogin(TwoFactorResendRequest(tempToken))
            if (response.success) Result.success(Unit)
            else Result.failure(Exception(response.message ?: "Gagal mengirim ulang kode"))
        } catch (e: Exception) {
            e.printStackTrace()
            Result.failure(e)
        }
    }

    suspend fun requestTwoFactorEnableOtp(password: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.requestTwoFactorEnableOtp(TwoFactorPasswordRequest(password))
            if (response.success) Result.success(Unit)
            else Result.failure(Exception(response.message ?: "Gagal mengirim kode OTP"))
        } catch (e: Exception) {
            e.printStackTrace()
            Result.failure(e)
        }
    }

    suspend fun confirmTwoFactorEnable(code: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.confirmTwoFactorEnable(TwoFactorEnableRequest(code))
            if (response.success) Result.success(Unit)
            else Result.failure(Exception(response.message ?: "Gagal mengaktifkan autentikasi dua faktor"))
        } catch (e: Exception) {
            e.printStackTrace()
            Result.failure(e)
        }
    }

    suspend fun requestTwoFactorDisableOtp(password: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.requestTwoFactorDisableOtp(TwoFactorPasswordRequest(password))
            if (response.success) Result.success(Unit)
            else Result.failure(Exception(response.message ?: "Gagal mengirim kode OTP"))
        } catch (e: Exception) {
            e.printStackTrace()
            Result.failure(e)
        }
    }

    suspend fun confirmTwoFactorDisable(password: String, code: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.confirmTwoFactorDisable(TwoFactorDisableRequest(password, code))
            if (response.success) Result.success(Unit)
            else Result.failure(Exception(response.message ?: "Gagal menonaktifkan autentikasi dua faktor"))
        } catch (e: Exception) {
            e.printStackTrace()
            Result.failure(e)
        }
    }
    
    suspend fun logout(): Boolean = withContext(Dispatchers.IO) {
        try {
            val response = apiService.logout()
            AppCache.clear()
            response.success
        } catch (e: Exception) {
            e.printStackTrace()
            AppCache.clear()
            false
        }
    }

    /**
     * Requests a password reset link. The backend always answers generically,
     * so success here only means "request accepted" — never "email exists".
     */
    suspend fun forgotPassword(email: String, turnstileToken: String? = null): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.forgotPassword(ForgotPasswordRequest(email, turnstileToken))
            if (response.success) {
                Result.success(Unit)
            } else {
                Result.failure(Exception(response.message ?: "Gagal mengirim link reset"))
            }
        } catch (e: Exception) {
            e.printStackTrace()
            Result.failure(e)
        }
    }

    /** Change password step 1 (also used as resend): emails a 6-digit OTP for
     *  the account. The server may reject Google-only accounts here. */
    suspend fun requestChangePasswordOtp(email: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.requestChangePasswordOtp(ChangePasswordOtpRequest(email))
            if (response.success) Result.success(Unit)
            else Result.failure(Exception(response.message ?: "Gagal mengirim kode OTP"))
        } catch (e: Exception) {
            e.printStackTrace()
            Result.failure(e)
        }
    }

    /** Change password step 2: the new password AND the OTP travel together.
     *  The server verifies the purpose-bound, attempt-limited code before
     *  replacing the password (client-side checks alone are never trusted). */
    suspend fun changePassword(email: String, code: String, password: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.changePassword(ChangePasswordRequest(email, code, password))
            if (response.success) Result.success(Unit)
            else Result.failure(Exception(response.message ?: "Gagal mengubah password"))
        } catch (e: Exception) {
            e.printStackTrace()
            Result.failure(e)
        }
    }

    /** Delete-account step 1 (also used as resend): emails a 6-digit OTP. */
    suspend fun requestDeleteAccountOtp(email: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.requestDeleteAccountOtp(DeleteAccountOtpRequest(email))
            if (response.success) Result.success(Unit)
            else Result.failure(Exception(response.message ?: "Gagal mengirim kode OTP"))
        } catch (e: Exception) {
            e.printStackTrace()
            Result.failure(e)
        }
    }

    /** Delete-account final call: the server verifies the proof (OTP code for
     *  email/password accounts, or a fresh google_id from a re-login for
     *  Google accounts) before removing user data + the auth account. */
    suspend fun deleteAccount(
        email: String,
        code: String? = null,
        googleId: String? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.deleteAccount(
                DeleteAccountRequest(email = email, code = code, google_id = googleId)
            )
            if (response.success) Result.success(Unit)
            else Result.failure(Exception(response.message ?: "Gagal menghapus akun"))
        } catch (e: Exception) {
            e.printStackTrace()
            Result.failure(e)
        }
    }

    /** Title + year for the static auth hero images (login/register/forgot). */
    suspend fun authHeroCredits(): Result<AuthHeroCreditsDto> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getAuthHeroCredits()
            if (response.success && response.data != null) {
                Result.success(response.data)
            } else {
                Result.failure(Exception("Failed to load hero credits"))
            }
        } catch (e: Exception) {
            e.printStackTrace()
            Result.failure(e)
        }
    }
    
    /** Riwayat Login: the signed-in user's 20 newest successful logins (newest first). */
    suspend fun getLoginHistory(): Result<List<LoginHistoryDto>> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getLoginHistory()
            if (response.success) {
                Result.success(response.data?.history ?: emptyList())
            } else {
                Result.failure(Exception(response.message ?: "Gagal memuat riwayat login"))
            }
        } catch (e: Exception) {
            e.printStackTrace()
            Result.failure(e)
        }
    }

    suspend fun googleLogin(email: String, displayName: String, googleId: String): Result<LoginData> = withContext(Dispatchers.IO) {
        try {
            val request = GoogleLoginRequest(email, displayName, googleId)
            val response = apiService.googleLogin(request)
            
            val user = response.data?.user
            val token = response.data?.token
            if (response.success && user != null && token != null) {
                val loginData = LoginData(
                    userId = user.id,
                    username = user.username,
                    email = user.email,
                    role = user.role,
                    token = token,
                    joinedAt = user.joined_at
                )
                Result.success(loginData)
            } else {
                Result.failure(Exception(response.message ?: "Google login failed"))
            }
        } catch (e: Exception) {
            e.printStackTrace()
            Result.failure(e)
        }
    }
}

sealed class LoginOutcome {
    data class Session(val data: LoginData) : LoginOutcome()
    data class TwoFactorRequired(val email: String, val tempToken: String) : LoginOutcome()
}

data class LoginData(
    val userId: Int,
    val username: String,
    val email: String,
    val role: String,
    val token: String,
    val joinedAt: String
)

data class RegisterOtpData(
    val email: String
)
