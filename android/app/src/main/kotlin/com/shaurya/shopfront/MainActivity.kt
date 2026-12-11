package com.shaurya.shopfront

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shaurya.shopfront.core.Mode
import com.shaurya.shopfront.display.DisplayGraph
import com.shaurya.shopfront.owner.OwnerGraph
import com.shaurya.shopfront.ui.ChooserScreen
import com.shaurya.shopfront.ui.theme.ShopfrontTheme
import com.shaurya.shopfront.owner.signin.CredentialManagerTokenSource
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var tokenSource: CredentialManagerTokenSource

    override fun onDestroy() {
        tokenSource.attach(null)
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tokenSource.attach(this)
        enableEdgeToEdge()
        setContent {
            ShopfrontTheme {
                val vm: MainViewModel = hiltViewModel()
                val mode by vm.mode.collectAsStateWithLifecycle()
                when (mode) {
                    null -> Unit
                    Mode.UNSET -> ChooserScreen(
                        onSignIn = { vm.choose(Mode.OWNER) }, // placeholder until the sign-in task
                        onPairTablet = { vm.choose(Mode.DISPLAY) }, // placeholder until the pairing task
                    )
                    Mode.OWNER -> OwnerGraph()
                    Mode.DISPLAY -> DisplayGraph()
                }
            }
        }
    }
}
