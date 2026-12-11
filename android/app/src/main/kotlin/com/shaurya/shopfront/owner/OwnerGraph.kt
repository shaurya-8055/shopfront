package com.shaurya.shopfront.owner

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shaurya.shopfront.owner.signin.DisabledScreen
import com.shaurya.shopfront.owner.signin.SignInScreen
import com.shaurya.shopfront.owner.signin.SignInViewModel
import com.shaurya.shopfront.owner.signin.Stage
import com.shaurya.shopfront.owner.signin.WaitingScreen

@Composable
fun OwnerGraph(vm: SignInViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    when (ui.stage) {
        Stage.Loading -> Unit
        Stage.SignIn -> SignInScreen(ui, vm::signIn, vm::retry)
        Stage.Waiting -> WaitingScreen(ui, vm::checkAgain)
        Stage.Disabled -> DisabledScreen()
        Stage.Catalog -> OwnerNav()
    }
}
