package com.shaurya.shopfront.display

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import com.shaurya.shopfront.R
import com.shaurya.shopfront.kiosk.KioskChrome
import com.shaurya.shopfront.ui.PlaceholderScreen

@Composable
fun DisplayGraph() {
    Box {
        PlaceholderScreen(R.string.display_placeholder)
        // Task 11 keeps this on its real display screen. Re-sync (Task 5) and update check (Task 14) are stubs until then.
        KioskChrome(onResync = {}, onCheckUpdate = {})
    }
}
