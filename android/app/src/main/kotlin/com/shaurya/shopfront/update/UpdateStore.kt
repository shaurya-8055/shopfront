package com.shaurya.shopfront.update

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.shaurya.shopfront.data.net.ApiJson
import com.shaurya.shopfront.data.net.AppLatestDto
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.decodeFromString
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/** Update bookkeeping in the settings DataStore: last owner check, last nightly run, and the last feed seen. */
@Singleton
class UpdateStore @Inject constructor(private val store: DataStore<Preferences>) {
    val lastFeed: Flow<AppLatestDto?> = store.data.map { p ->
        p[FEED]?.let { runCatching { ApiJson.decodeFromString<AppLatestDto>(it) }.getOrNull() }
    }

    suspend fun lastCheckMs(): Long = store.data.first()[CHECKED] ?: 0L
    suspend fun lastNight(): LocalDate? = store.data.first()[NIGHT]?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    suspend fun setChecked(nowMs: Long, feed: AppLatestDto?) = store.edit {
        it[CHECKED] = nowMs
        if (feed == null) it.remove(FEED) else it[FEED] = ApiJson.encodeToString(AppLatestDto.serializer(), feed)
    }

    suspend fun setNight(d: LocalDate) = store.edit { it[NIGHT] = d.toString() }

    private companion object {
        val CHECKED = longPreferencesKey("update_checked_ms")
        val NIGHT = stringPreferencesKey("update_night")
        val FEED = stringPreferencesKey("update_feed")
    }
}
