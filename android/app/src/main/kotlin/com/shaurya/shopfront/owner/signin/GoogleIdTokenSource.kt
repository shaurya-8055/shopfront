package com.shaurya.shopfront.owner.signin

import android.app.Activity
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.shaurya.shopfront.BuildConfig
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import java.lang.ref.WeakReference
import javax.inject.Inject
import javax.inject.Singleton

/** The one seam the view model needs: a Google ID token, or a failure. */
interface GoogleIdTokenSource {
    suspend fun idToken(authorizedOnly: Boolean): Result<String>
}

class SignInCancelled : Exception()
class SignInNotConfigured : Exception()

/** Credential Manager needs an Activity; MainActivity attaches itself here (no UI context in a view model). */
@Singleton
class CredentialManagerTokenSource @Inject constructor() : GoogleIdTokenSource {
    @Volatile private var activity: WeakReference<Activity>? = null
    fun attach(a: Activity?) { activity = a?.let(::WeakReference) }

    override suspend fun idToken(authorizedOnly: Boolean): Result<String> {
        if (BuildConfig.WEB_CLIENT_ID.isEmpty()) return Result.failure(SignInNotConfigured())
        val act = activity?.get() ?: return Result.failure(IllegalStateException("no activity"))
        return try {
            val option = GetGoogleIdOption.Builder()
                .setServerClientId(BuildConfig.WEB_CLIENT_ID)
                .setFilterByAuthorizedAccounts(authorizedOnly)
                .setAutoSelectEnabled(authorizedOnly)
                .build()
            val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
            val cred = CredentialManager.create(act).getCredential(act, request).credential
            if (cred is CustomCredential && cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                Result.success(GoogleIdTokenCredential.createFrom(cred.data).idToken)
            } else {
                Result.failure(IllegalStateException("unexpected credential"))
            }
        } catch (e: GetCredentialCancellationException) {
            Result.failure(SignInCancelled())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class SignInModule {
    @Binds abstract fun tokenSource(impl: CredentialManagerTokenSource): GoogleIdTokenSource
}
