package com.shaurya.shopfront.owner.admin

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.shaurya.shopfront.R
import com.shaurya.shopfront.core.Uuid7
import com.shaurya.shopfront.data.net.ApiResult
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.time.Instant

/** Why an admin call did not finish. [Offline] gets the "no internet" message with Retry. */
sealed interface AdminErr {
    data object Offline : AdminErr
    data class Server(val status: Int, val code: String?, val field: String? = null) : AdminErr
}

fun ApiResult<*>.err(): AdminErr? = when (this) {
    is ApiResult.Ok -> null
    is ApiResult.Network -> AdminErr.Offline
    is ApiResult.Http -> AdminErr.Server(status, error?.code, (error?.extra?.get("field") as? JsonPrimitive)?.contentOrNull)
    is ApiResult.Decode -> AdminErr.Server(0, "decode")
}

/**
 * C6: one Idempotency-Key per user intent. [keyFor] returns the same key until [done], so a retry after a
 * network failure replays the same request; once the server answered, call [done] so the next intent is fresh.
 */
class IntentKeys {
    private val keys = HashMap<String, String>()
    fun keyFor(intent: String): String = keys.getOrPut(intent) { Uuid7.next() }
    fun done(intent: String) { keys.remove(intent) }
    /**
     * A new intent on one item ("id|...") forgets that item's other kept keys: replaying one later would return
     * its old reply without applying it.
     */
    fun dropOthers(intent: String) {
        val item = intent.substringBefore('|') + "|"
        keys.keys.removeAll { it != intent && it.startsWith(item) }
    }
}

/** The message for a refusal that has its own wording; null: "server refused (code)". */
@StringRes
fun adminErrRes(err: AdminErr.Server): Int? = when (err.code) {
    "already_undone" -> R.string.admin_err_already_undone
    "undo_expired" -> R.string.admin_err_undo_expired
    "forbidden" -> R.string.admin_err_forbidden
    "too_many_banners" -> R.string.admin_err_too_many_banners
    "validation" -> if (err.field == "link_id") R.string.admin_err_link_gone else R.string.admin_err_check_form
    else -> null
}

/** Seconds left until [expiresAt] (never negative); an unreadable timestamp counts as expired. */
fun secondsLeft(expiresAt: String, now: Instant): Long {
    val t = runCatching { Instant.parse(expiresAt) }.getOrNull() ?: return 0
    return (t.epochSecond - now.epochSecond).coerceAtLeast(0)
}

fun mmss(seconds: Long) = "%d:%02d".format(seconds / 60, seconds % 60)

@Composable
fun AdminErrorBox(err: AdminErr, onRetry: () -> Unit) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            when (err) {
                AdminErr.Offline -> stringResource(R.string.admin_offline)
                is AdminErr.Server -> adminErrRes(err)?.let { stringResource(it) }
                    ?: stringResource(R.string.admin_err_server, err.code ?: err.status.toString())
            },
            color = MaterialTheme.colorScheme.error,
        )
        Button(onClick = onRetry) { Text(stringResource(R.string.admin_retry)) }
    }
}
