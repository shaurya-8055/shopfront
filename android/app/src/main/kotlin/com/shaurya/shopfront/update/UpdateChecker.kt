package com.shaurya.shopfront.update

import com.shaurya.shopfront.BuildConfig
import com.shaurya.shopfront.data.net.Api
import com.shaurya.shopfront.data.net.ApiResult
import com.shaurya.shopfront.data.net.AppLatestDto
import com.shaurya.shopfront.data.net.call
import javax.inject.Inject
import javax.inject.Singleton

sealed interface Fetch {
    /** The feed answered. [feed] is null when nothing is published (404). */
    data class Feed(val feed: AppLatestDto?) : Fetch
    /** Network trouble: worth retrying later. */
    data object Retry : Fetch
    /** 429, or any other answer we can't use: skip until the next scheduled time. */
    data object Skip : Fetch
}

/** `/app/latest` needs no auth, so this works even when credentials are blocked (C17). */
@Singleton
class UpdateChecker @Inject constructor(private val api: Api) {
    suspend fun fetch(): Fetch = if (!BuildConfig.BACKGROUND_SYNC) Fetch.Skip // benchmark builds never call the server
    else when (val r = call { api.appLatest() }) {
        is ApiResult.Ok -> Fetch.Feed(r.value)
        is ApiResult.Http -> if (r.status == 404) Fetch.Feed(null) else Fetch.Skip // 429 lands here: never hammer a limited IP
        is ApiResult.Network -> Fetch.Retry
        is ApiResult.Decode -> Fetch.Skip
    }

    fun decide(feed: AppLatestDto?) = UpdateDecision.decide(BuildConfig.VERSION_CODE.toLong(), feed)
}
