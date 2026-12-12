package com.shaurya.shopfront.owner.admin

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import com.shaurya.shopfront.R
import com.shaurya.shopfront.ui.kit.GradientTopBar

@Composable
fun AdminScaffold(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    Scaffold(topBar = {
        GradientTopBar(title, navigationIcon = {
            TextButton(onClick = onBack, colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) { Text(stringResource(R.string.admin_back)) }
        })
    }) { pad -> Column(Modifier.padding(pad)) { content() } }
}
