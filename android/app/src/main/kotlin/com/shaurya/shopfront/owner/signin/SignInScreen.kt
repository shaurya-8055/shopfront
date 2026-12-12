package com.shaurya.shopfront.owner.signin

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.shaurya.shopfront.R
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.graphics.Color
import com.shaurya.shopfront.ui.kit.BrandHero

@Composable
fun SignInScreen(ui: SignInUi, onSignIn: () -> Unit, onRetry: () -> Unit) {
    val errorText = when (ui.error) {
        SignInError.Network -> R.string.signin_error_network
        SignInError.Generic -> R.string.signin_error_generic
        SignInError.NotConfigured -> R.string.signin_not_configured
        null -> null
    }
    SignInColumn(R.string.signin_title) {
        errorText?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) }
        val retryable = ui.error == SignInError.Network || ui.error == SignInError.Generic
        BigButton(if (retryable) R.string.signin_retry else R.string.signin_button, !ui.busy, if (retryable) onRetry else onSignIn)
    }
}

@Composable
fun WaitingScreen(ui: SignInUi, onCheckAgain: () -> Unit) = SignInColumn(R.string.signin_waiting) {
    val errorText = when (ui.error) {
        SignInError.Network -> R.string.signin_error_network
        SignInError.NotConfigured -> R.string.signin_not_configured
        null -> null
        else -> R.string.signin_error_generic
    }
    errorText?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) }
    BigButton(R.string.signin_check_again, !ui.busy && !ui.checkLocked, onCheckAgain)
}

@Composable
fun DisabledScreen() = SignInColumn(R.string.signin_disabled) {}

@Composable
private fun SignInColumn(@StringRes title: Int, content: @Composable () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = Color.White) {
      Column(Modifier.fillMaxSize()) {
        BrandHero()
        Column(
            Modifier.fillMaxWidth().weight(0.6f).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringResource(title), style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
            content()
        }
      }
    }
}

@Composable
private fun BigButton(@StringRes label: Int, enabled: Boolean, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled, modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth().heightIn(min = 56.dp)) {
        Text(stringResource(label), style = MaterialTheme.typography.titleMedium)
    }
}
