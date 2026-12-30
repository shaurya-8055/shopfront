package com.shaurya.shopfront.owner.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import com.shaurya.shopfront.ui.theme.Brand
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
fun AdminHome(onBack: () -> Unit, onBulk: () -> Unit, onUsers: () -> Unit, onDevices: () -> Unit, onStats: () -> Unit, onPosters: () -> Unit) {
    AdminScaffold(stringResource(R.string.admin_title), onBack) {
        val tiles = listOf(
            Triple(R.string.admin_bulk, Icons.Default.Edit, onBulk),
            Triple(R.string.admin_users, Icons.Default.Person, onUsers),
            Triple(R.string.admin_devices, Icons.Default.Phone, onDevices),
            Triple(R.string.admin_stats, Icons.Default.Info, onStats),
            Triple(R.string.admin_posters, Icons.Default.Star, onPosters),
        )
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            tiles.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    pair.forEach { (label, icon, go) -> AdminTile(label, icon, go, Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun AdminTile(@StringRes label: Int, icon: ImageVector, onClick: () -> Unit, modifier: Modifier) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier.fillMaxHeight().heightIn(min = 120.dp).clip(shape).background(Color.White).border(1.dp, Brand.Line, shape).clickable(role = Role.Button, onClick = onClick).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(48.dp).background(Brand.Ice, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = Brand.Blue)
        }
        Text(stringResource(label), fontWeight = FontWeight.W700, textAlign = TextAlign.Center)
    }
}
