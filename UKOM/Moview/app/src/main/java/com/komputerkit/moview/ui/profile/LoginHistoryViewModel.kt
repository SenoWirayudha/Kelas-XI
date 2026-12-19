package com.komputerkit.moview.ui.profile

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.komputerkit.moview.data.api.LoginHistoryDto
import com.komputerkit.moview.data.repository.AuthRepository
import kotlinx.coroutines.launch

/**
 * State for the "Riwayat Login" screen: the signed-in user's 20 newest
 * successful logins (newest first), loaded once per screen entry.
 */
class LoginHistoryViewModel : ViewModel() {

    private val repository = AuthRepository()

    private val _history = MutableLiveData<List<LoginHistoryDto>>(emptyList())
    val history: LiveData<List<LoginHistoryDto>> = _history

    private val _isLoading = MutableLiveData<Boolean>(false)
    val isLoading: LiveData<Boolean> = _isLoading

    /** Failure for the screen's Snackbar; cleared once shown. */
    private val _error = MutableLiveData<Throwable?>()
    val error: LiveData<Throwable?> = _error

    private var loadedOnce = false

    fun load() {
        if (loadedOnce || _isLoading.value == true) return

        _isLoading.value = true
        viewModelScope.launch {
            repository.getLoginHistory()
                .onSuccess {
                    _history.value = it
                    loadedOnce = true
                }
                .onFailure { _error.value = it }
            _isLoading.value = false
        }
    }

    fun errorShown() {
        _error.value = null
    }
}
