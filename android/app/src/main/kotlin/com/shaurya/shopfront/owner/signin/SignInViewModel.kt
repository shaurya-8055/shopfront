package com.shaurya.shopfront.owner.signin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shaurya.shopfront.core.Mode
import com.shaurya.shopfront.core.ModeStore
import com.shaurya.shopfront.data.CredentialStore
import com.shaurya.shopfront.data.net.Api
import com.shaurya.shopfront.data.net.ApiResult
import com.shaurya.shopfront.data.net.GoogleSignInBody
import com.shaurya.shopfront.data.net.call
import com.shaurya.shopfront.sync.SyncResumer
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class Stage { Loading, SignIn, Waiting, Disabled, Catalog }
enum class SignInError { Network, Generic, NotConfigured }

data class SignInUi(
    val stage: Stage = Stage.Loading,
    val busy: Boolean = false,
    val error: SignInError? = null,
    /** "Check again" is disabled for 10 s after each tap (sign-in is limited per shop IP). */
    val checkLocked: Boolean = false,
)

@HiltViewModel
class SignInViewModel @Inject constructor(
    private val api: Api,
    private val creds: CredentialStore,
    private val modes: ModeStore,
    private val source: GoogleIdTokenSource,
    private val sync: SyncResumer,
) : ViewModel() {
    private val _ui = MutableStateFlow(SignInUi())
    val ui: StateFlow<SignInUi> = _ui

    private var lastAuthorizedOnly = false
    internal var refreshJob: Job? = null

    init {
        refreshJob = viewModelScope.launch {
            creds.ready()
            if (creds.state.value?.sessionToken == null) {
                _ui.update { it.copy(stage = Stage.SignIn) }
                return@launch
            }
            // Offline must still work: show the catalogue from the cached session, then refresh the role (S7).
            _ui.update { it.copy(stage = Stage.Catalog) }
            when (val r = call { api.me() }) {
                is ApiResult.Ok -> { creds.saveMe(r.value); sync.resume() }
                is ApiResult.Http -> when {
                    r.status == 401 -> signOut(Stage.SignIn)
                    r.status == 403 && r.error?.code == "pending_approval" -> signOut(Stage.Waiting)
                    r.status == 403 && r.error?.code == "disabled" -> signOut(Stage.Disabled)
                }
                else -> Unit // network or decode failure: keep the cached me
            }
        }
    }

    private suspend fun signOut(to: Stage) {
        creds.clear()
        _ui.update { it.copy(stage = to) }
    }

    fun signIn() = start(authorizedOnly = false)

    fun retry() = start(lastAuthorizedOnly)

    /** A PENDING user has no session, so this signs in afresh with an already-authorised account. */
    fun checkAgain() {
        val s = _ui.value
        if (s.checkLocked || s.busy) return
        _ui.update { it.copy(checkLocked = true) }
        viewModelScope.launch {
            delay(CHECK_COOLDOWN_MS)
            _ui.update { it.copy(checkLocked = false) }
        }
        start(authorizedOnly = true)
    }

    private fun start(authorizedOnly: Boolean) {
        if (_ui.value.busy) return
        lastAuthorizedOnly = authorizedOnly
        _ui.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                val token = source.idToken(authorizedOnly).getOrElse { e ->
                    _ui.update {
                        it.copy(error = when (e) {
                            is SignInCancelled -> null
                            is SignInNotConfigured -> SignInError.NotConfigured
                            else -> SignInError.Generic
                        })
                    }
                    return@launch
                }
                when (val r = call { api.signInGoogle(GoogleSignInBody(token)) }) {
                    is ApiResult.Ok -> {
                        creds.saveSession(r.value.sessionToken, r.value.user)
                        modes.set(Mode.OWNER)
                        _ui.update { it.copy(stage = Stage.Catalog) }
                        sync.resume()
                    }
                    is ApiResult.Http -> when {
                        r.status == 403 && r.error?.code == "pending_approval" -> _ui.update { it.copy(stage = Stage.Waiting) }
                        r.status == 403 && r.error?.code == "disabled" -> _ui.update { it.copy(stage = Stage.Disabled) }
                        else -> _ui.update { it.copy(error = SignInError.Generic) }
                    }
                    is ApiResult.Network -> _ui.update { it.copy(error = SignInError.Network) }
                    is ApiResult.Decode -> _ui.update { it.copy(error = SignInError.Generic) }
                }
            } finally {
                _ui.update { it.copy(busy = false) }
            }
        }
    }

    private companion object { const val CHECK_COOLDOWN_MS = 10_000L }
}
