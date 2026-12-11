package com.shaurya.shopfront.data.net

import com.shaurya.shopfront.data.CredentialStore
import okhttp3.Interceptor
import okhttp3.Response
import javax.inject.Inject

/** Session token if present, else device token. Reads the store's in-memory cache; never touches disk. */
class AuthInterceptor @Inject constructor(private val creds: CredentialStore) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val token = creds.currentToken()
        val req = if (token == null) chain.request()
        else chain.request().newBuilder().header("Authorization", "Bearer $token").build()
        return chain.proceed(req)
    }
}
