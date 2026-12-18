package com.shaurya.shopfront

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shaurya.shopfront.core.Mode
import com.shaurya.shopfront.display.AppLocale
import com.shaurya.shopfront.display.DisplayGraph
import com.shaurya.shopfront.display.PairScreen
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.shaurya.shopfront.owner.OwnerGraph
import com.shaurya.shopfront.update.UpdateHost
import com.shaurya.shopfront.ui.ChooserScreen
import com.shaurya.shopfront.ui.theme.ShopfrontTheme
import androidx.lifecycle.lifecycleScope
import com.shaurya.shopfront.kiosk.ShopHoursStore
import com.shaurya.shopfront.kiosk.WakeAlarm
import com.shaurya.shopfront.owner.signin.CredentialManagerTokenSource
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var tokenSource: CredentialManagerTokenSource
    @Inject lateinit var shopHours: ShopHoursStore

    override fun attachBaseContext(newBase: android.content.Context) = super.attachBaseContext(AppLocale.wrap(newBase))

    override fun onDestroy() {
        tokenSource.attach(null)
        super.onDestroy()
    }

    /** The wake alarm opens us with an extra: light the screen, then set up tomorrow's alarm. */
    private fun handleWake(intent: Intent?) {
        if (intent?.getBooleanExtra(WakeAlarm.EXTRA_WAKE, false) != true) return
        WakeAlarm.onWakeIntent(this, intent)
        lifecycleScope.launch { WakeAlarm.schedule(this@MainActivity, shopHours.hours.first()) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleWake(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tokenSource.attach(this)
        // Benchmark build types only (BACKGROUND_SYNC is false there). The seed class exists only in src/benchmark, hence reflection.
        if (!BuildConfig.BACKGROUND_SYNC) {
            Class.forName("com.shaurya.shopfront.core.BenchmarkSeed").getMethod("maybeSeed", android.app.Activity::class.java).invoke(null, this)
        }
        handleWake(intent)
        // The theme is light only, so the bars must not follow the system's dark setting: light status icons for the
        // blue headers, dark navigation buttons for the white screens.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
        setContent {
            ShopfrontTheme {
                val vm: MainViewModel = hiltViewModel()
                val mode by vm.mode.collectAsStateWithLifecycle()
                when (mode) {
                    null -> Unit
                    Mode.UNSET -> {
                        var pairing by rememberSaveable { mutableStateOf(false) }
                        if (pairing) PairScreen(onCancel = { pairing = false }) // success sets Mode.DISPLAY itself
                        else ChooserScreen(
                            onSignIn = { vm.choose(Mode.OWNER) }, // placeholder until the sign-in task
                            onPairTablet = { pairing = true },
                        )
                    }
                    Mode.OWNER -> UpdateHost { OwnerGraph() }
                    Mode.DISPLAY -> DisplayGraph()
                }
            }
        }
    }
}
