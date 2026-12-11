package com.shaurya.shopfront.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.shaurya.shopfront.R

@Composable
fun ChooserScreen(onSignIn: () -> Unit, onPairTablet: () -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                stringResource(R.string.chooser_title),
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center,
            )
            // 56 dp minimum touch targets (tablet requirement) on both buttons.
            Button(onClick = onSignIn, modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth().heightIn(min = 56.dp)) {
                Text(stringResource(R.string.chooser_sign_in), style = MaterialTheme.typography.titleMedium)
            }
            OutlinedButton(onClick = onPairTablet, modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth().heightIn(min = 56.dp)) {
                Text(stringResource(R.string.chooser_pair_tablet), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable
fun PlaceholderScreen(@StringRes title: Int) {
    Surface(Modifier.fillMaxSize()) {
        Box(Modifier.safeDrawingPadding(), contentAlignment = Alignment.Center) {
            Text(stringResource(title), style = MaterialTheme.typography.headlineMedium)
        }
    }
}
