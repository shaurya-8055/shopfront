package com.shaurya.shopfront.update

import android.content.Intent
import kotlinx.coroutines.flow.MutableStateFlow

sealed interface InstallEvent {
    /** The system wants the user to confirm; the UI launches [intent] from an Activity. */
    data class Confirm(val intent: Intent) : InstallEvent
    data class Failed(val status: Int, val message: String?) : InstallEvent
}

/** App-scoped hand-off from the install-status receiver / installer to the UI. Consumed by setting null. */
object InstallEvents {
    val latest = MutableStateFlow<InstallEvent?>(null)
}
