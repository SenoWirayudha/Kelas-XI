package com.komputerkit.moview.ui.profile

/**
 * In-memory hand-off between the Setting switch and the OTP screen for the
 * two-factor activation/deactivation flow.
 *
 * The current password is kept ONLY in memory for the duration of the flow
 * (the disable endpoint re-checks it together with the OTP) — never written
 * to SharedPreferences or saved state. A process death loses it, and the OTP
 * screen then asks the user to restart the flow from Settings.
 */
object TwoFactorFlowStore {

    var password: String? = null

    /** True when the pending flow is enabling 2FA (false = disabling). */
    var targetEnable: Boolean = false

    fun set(password: String, enable: Boolean) {
        this.password = password
        this.targetEnable = enable
    }

    fun clear() {
        password = null
    }
}
