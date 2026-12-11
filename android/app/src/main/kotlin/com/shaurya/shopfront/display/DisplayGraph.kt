package com.shaurya.shopfront.display

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import com.shaurya.shopfront.R
import com.shaurya.shopfront.update.UpdateWorker
import com.shaurya.shopfront.kiosk.KioskChrome
import com.shaurya.shopfront.ui.PlaceholderScreen

@Composable
fun DisplayGraph() {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { UpdateWorker.scheduleNightly(ctx) }
    Box {
        PlaceholderScreen(R.string.display_placeholder)
        // Task 11 keeps this on its real display screen. Re-sync (Task 5) and update check (Task 14) are stubs until then.
        KioskChrome(onResync = {}, onCheckUpdate = { UpdateWorker.checkNow(ctx) })
    }
}
