package com.shaurya.shopfront.owner.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import com.shaurya.shopfront.R
import com.shaurya.shopfront.data.CredentialStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

/** The Admin section is for `me.role == "ADMIN"` only. */
@HiltViewModel
class AdminGateViewModel @Inject constructor(creds: CredentialStore) : ViewModel() {
    val state: StateFlow<com.shaurya.shopfront.data.Creds?> = creds.state
}

fun isAdmin(c: com.shaurya.shopfront.data.Creds?) = c?.me?.role == "ADMIN"

@Composable
fun AdminHome(onBack: () -> Unit, onBulk: () -> Unit, onUsers: () -> Unit, onDevices: () -> Unit, onStats: () -> Unit) {
    AdminScaffold(stringResource(R.string.admin_title), onBack) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(R.string.admin_bulk to onBulk, R.string.admin_users to onUsers, R.string.admin_devices to onDevices, R.string.admin_stats to onStats)
                .forEach { (label, go) -> Button(go, Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(label)) } }
        }
    }
}
