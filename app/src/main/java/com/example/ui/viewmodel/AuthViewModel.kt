package com.example.ui.viewmodel

import android.app.Activity
import android.content.Context
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.UserProfile
import com.example.data.repository.AuthRepository
import com.example.data.repository.PhoneOtpEvent
import com.example.data.repository.UserRepository
import com.example.notifications.NotificationChannels
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.PhoneAuthProvider
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class AuthUiState(
    val isLoading: Boolean = false,
    val isLinkingAccount: Boolean = false,
    val verificationId: String? = null,
    val resendToken: PhoneAuthProvider.ForceResendingToken? = null,
    val pendingPhoneNumber: String = "",
    val resendCountdownSeconds: Int = 0,
    val errorMessage: String? = null,
    val infoMessage: String? = null
)

class AuthViewModel(
    private val authRepository: AuthRepository,
    private val userRepository: UserRepository
) : ViewModel() {

    private val _currentUser = MutableStateFlow<FirebaseUser?>(authRepository.currentUser)
    val currentUser: StateFlow<FirebaseUser?> = _currentUser.asStateFlow()

    private val _myProfile = MutableStateFlow<UserProfile?>(null)
    val myProfile: StateFlow<UserProfile?> = _myProfile.asStateFlow()

    private val _profileChecked = MutableStateFlow(false)
    val profileChecked: StateFlow<Boolean> = _profileChecked.asStateFlow()

    private val _authUiState = MutableStateFlow(AuthUiState())
    val authUiState: StateFlow<AuthUiState> = _authUiState.asStateFlow()

    private var timerJob: Job? = null

    init {
        viewModelScope.launch {
            authRepository.observeAuthState().collect { user ->
                _currentUser.value = user
                if (user == null) {
                    _myProfile.value = null
                    _profileChecked.value = true
                } else {
                    refreshProfileStatus(user.uid)
                }
            }
        }
    }

    fun refreshProfileStatus(uid: String) {
        viewModelScope.launch {
            _profileChecked.value = false
            val res = userRepository.getUserProfileOnce(uid)
            _myProfile.value = res.getOrNull()
            _profileChecked.value = true
        }
    }

    fun attemptAutoSignIn(context: Context) {
        if (authRepository.currentUser != null) return
        viewModelScope.launch {
            authRepository.attemptSilentGoogleSignIn(context)
        }
    }

    fun signInWithGoogle(activity: Activity, linkToExisting: Boolean = false) {
        viewModelScope.launch {
            _authUiState.value = _authUiState.value.copy(
                isLoading = true,
                isLinkingAccount = linkToExisting,
                errorMessage = null,
                infoMessage = null
            )
            val result = authRepository.signInWithGoogleInteractive(activity, linkToExisting)
            if (result.isSuccess) {
                val user = result.getOrNull()
                _currentUser.value = user
                if (user != null) {
                    refreshProfileStatus(user.uid)
                    NotificationChannels.syncDeviceToken(activity)
                }
                _authUiState.value = _authUiState.value.copy(
                    isLoading = false,
                    infoMessage = if (linkToExisting) "Google account linked successfully." else null
                )
            } else {
                val err = result.exceptionOrNull()
                val msg = if (err is GetCredentialCancellationException) {
                    "Sign-in cancelled. Tap Sign in with Google to try again."
                } else {
                    err?.localizedMessage ?: "Google Sign-In failed."
                }
                _authUiState.value = _authUiState.value.copy(
                    isLoading = false,
                    errorMessage = msg
                )
            }
        }
    }

    fun sendPhoneOtp(
        activity: Activity,
        countryCode: String,
        rawPhone: String,
        isResend: Boolean = false,
        linkToExisting: Boolean = false
    ) {
        val digits = rawPhone.filter { it.isDigit() }
        if (digits.length < 6) {
            _authUiState.value = _authUiState.value.copy(errorMessage = "Enter a valid phone number.")
            return
        }
        val e164 = if (rawPhone.trim().startsWith("+")) rawPhone.trim() else "${countryCode.trim()}$digits"
        _authUiState.value = _authUiState.value.copy(
            isLoading = true,
            isLinkingAccount = linkToExisting,
            pendingPhoneNumber = e164,
            errorMessage = null,
            infoMessage = null
        )

        authRepository.sendPhoneOtp(
            activity = activity,
            e164PhoneNumber = e164,
            resendToken = if (isResend) _authUiState.value.resendToken else null
        ) { event ->
            when (event) {
                is PhoneOtpEvent.CodeSent -> {
                    _authUiState.value = _authUiState.value.copy(
                        isLoading = false,
                        verificationId = event.verificationId,
                        resendToken = event.resendToken,
                        infoMessage = "Verification code sent to $e164"
                    )
                    startResendCountdown()
                }
                is PhoneOtpEvent.AutoVerified -> {
                    viewModelScope.launch {
                        val res = authRepository.verifyPhoneCredential(
                            event.credential,
                            linkToCurrentUser = linkToExisting
                        )
                        handleVerificationResult(res, activity, linkToExisting)
                    }
                }
                is PhoneOtpEvent.Failed -> {
                    _authUiState.value = _authUiState.value.copy(
                        isLoading = false,
                        errorMessage = event.message
                    )
                }
            }
        }
    }

    fun verifyOtpCode(activity: Activity, code: String) {
        val vid = _authUiState.value.verificationId
        if (vid.isNullOrBlank()) {
            _authUiState.value = _authUiState.value.copy(errorMessage = "No active verification session. Request a new code.")
            return
        }
        val clean = code.filter { it.isDigit() }
        if (clean.length != 6) {
            _authUiState.value = _authUiState.value.copy(errorMessage = "Enter the 6-digit verification code.")
            return
        }
        val linking = _authUiState.value.isLinkingAccount
        viewModelScope.launch {
            _authUiState.value = _authUiState.value.copy(isLoading = true, errorMessage = null)
            val res = authRepository.verifyPhoneOtp(vid, clean, linkToCurrentUser = linking)
            handleVerificationResult(res, activity, linking)
        }
    }

    private suspend fun handleVerificationResult(
        res: Result<FirebaseUser>,
        context: Context,
        linking: Boolean
    ) {
        if (res.isSuccess) {
            val user = res.getOrNull()
            _currentUser.value = user
            if (user != null) {
                refreshProfileStatus(user.uid)
                NotificationChannels.syncDeviceToken(context)
            }
            _authUiState.value = AuthUiState(
                infoMessage = if (linking) "Phone number linked to your Hello account." else null
            )
        } else {
            _authUiState.value = _authUiState.value.copy(
                isLoading = false,
                errorMessage = res.exceptionOrNull()?.localizedMessage ?: "Verification failed."
            )
        }
    }

    fun saveInitialProfile(
        displayName: String,
        username: String,
        about: String,
        photoThumbBase64: String? = null
    ) {
        viewModelScope.launch {
            _authUiState.value = _authUiState.value.copy(isLoading = true, errorMessage = null)
            val res = userRepository.createOrUpdateProfile(displayName, username, about, photoThumbBase64)
            if (res.isSuccess) {
                _myProfile.value = res.getOrNull()
                _profileChecked.value = true
                _authUiState.value = AuthUiState()
            } else {
                _authUiState.value = _authUiState.value.copy(
                    isLoading = false,
                    errorMessage = res.exceptionOrNull()?.localizedMessage ?: "Failed to save profile."
                )
            }
        }
    }

    fun clearMessages() {
        _authUiState.value = _authUiState.value.copy(errorMessage = null, infoMessage = null)
    }

    fun signOut(context: Context) {
        viewModelScope.launch {
            userRepository.setOnlineStatus(false)
            authRepository.signOut(context)
            _authUiState.value = AuthUiState()
        }
    }

    fun deleteAccount(context: Context) {
        viewModelScope.launch {
            _authUiState.value = _authUiState.value.copy(isLoading = true, errorMessage = null)
            val res = authRepository.deleteAccount()
            if (res.isSuccess) {
                authRepository.signOut(context)
                _authUiState.value = AuthUiState()
            } else {
                _authUiState.value = _authUiState.value.copy(
                    isLoading = false,
                    errorMessage = res.exceptionOrNull()?.localizedMessage ?: "Recent sign-in required before deleting account."
                )
            }
        }
    }

    private fun startResendCountdown() {
        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            var remaining = 60
            while (isActive && remaining > 0) {
                _authUiState.value = _authUiState.value.copy(resendCountdownSeconds = remaining)
                delay(1000L)
                remaining--
            }
            _authUiState.value = _authUiState.value.copy(resendCountdownSeconds = 0)
        }
    }
}
