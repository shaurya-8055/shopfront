package com.shaurya.shopfront.sync

import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import android.content.Context
import com.shaurya.shopfront.data.CredentialStore
import com.shaurya.shopfront.display.PrefetchWorker
import dagger.hilt.android.qualifiers.ApplicationContext
import com.shaurya.shopfront.data.db.MiscDao
import com.shaurya.shopfront.data.net.Api
import com.shaurya.shopfront.data.net.ApiResult
import com.shaurya.shopfront.data.net.call
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

sealed interface PullOutcome {
    data class Ok(val changed: Int) : PullOutcome
    /** Network, 5xx, 429, undecodable body, or a feed that did not advance. Safe to try again later. */
    data object Failed : PullOutcome
    /** 401, or 403 pending_approval/disabled/forbidden: stop all background calls until sign-in or pairing (C17). */
    data object Unauthorized : PullOutcome
}

/** "Auth blocked" flag in DataStore: set on [PullOutcome.Unauthorized], cleared by [SyncScheduler.resume]. */
@Singleton
class AuthBlock @Inject constructor(private val store: DataStore<Preferences>) {
    suspend fun isBlocked(): Boolean =
        store.data.catch { emit(emptyPreferences()) }.first()[KEY] == true

    val blocked: Flow<Boolean> = store.data.catch { emit(emptyPreferences()) }.map { it[KEY] == true }

    suspend fun set(blocked: Boolean) { store.edit { it[KEY] = blocked } }

    private companion object { val KEY = booleanPreferencesKey("sync_auth_blocked") }
}

@Singleton // one instance: its mutex serializes the worker, pullNow and the foreground loop
class PullSync(
    private val api: Api,
    private val applier: ChangeApplier,
    private val misc: MiscDao,
    private val block: AuthBlock,
    private val hasToken: suspend () -> Boolean,
    private val now: () -> Long = System::currentTimeMillis,
    /** Called after a clean pull that changed rows (display mode prefetches photos). */
    private val onChanged: () -> Unit = {},
) {
    @Inject constructor(
        api: Api, applier: ChangeApplier, misc: MiscDao, block: AuthBlock, creds: CredentialStore,
        @ApplicationContext context: Context,
    ) : this(api, applier, misc, block, { creds.ready(); creds.currentToken() != null }, System::currentTimeMillis,
        { PrefetchWorker.enqueue(context) })

    private val lock = Mutex() // the 2-min loop, pullNow and the worker never run two pulls at once

    suspend fun canPull(): Boolean = hasToken() && !block.isBlocked()

    /** Pulls every page. [onPage] gets the rows applied by each page (C13). `lastSuccessAt` is set only on a clean finish. */
    suspend fun pullAll(onPage: (Int) -> Unit = {}): PullOutcome = lock.withLock {
        try {
            pull(onPage)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) { // Room / DataStore failure: report it, never crash the caller's loop
            Log.w("PullSync", "pull failed", e)
            PullOutcome.Failed
        }
    }

    private suspend fun pull(onPage: (Int) -> Unit): PullOutcome {
        if (!canPull()) return PullOutcome.Unauthorized
        var changed = applier.applyDeferred() // rows parked while ops were pending; the outbox may have drained since
        while (true) {
            val since = misc.syncState()?.cursor ?: 0L
            val page = when (val r = call { api.changes(since) }) {
                is ApiResult.Ok -> r.value
                is ApiResult.Http -> return if (r.isAuthFailure()) unauthorized() else PullOutcome.Failed
                is ApiResult.Network, is ApiResult.Decode -> return PullOutcome.Failed
            }
            val n = applier.apply(page)
            changed += n
            onPage(n)
            if (!page.hasMore) break
            if (page.next <= since) return PullOutcome.Failed // would loop forever
        }
        misc.setLastSuccess(now())
        if (changed > 0) onChanged()
        return PullOutcome.Ok(changed)
    }

    private suspend fun unauthorized(): PullOutcome { block.set(true); return PullOutcome.Unauthorized }

    // `forbidden` only blocks background calls (AuthBlock); credentials are never cleared here, sign-in lifts the block.
    private fun ApiResult.Http.isAuthFailure() =
        status == 401 || (status == 403 && error?.code in AUTH_403)

    private companion object { val AUTH_403 = setOf("pending_approval", "disabled", "forbidden") }
}
