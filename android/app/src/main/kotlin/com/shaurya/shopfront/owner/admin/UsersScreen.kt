package com.shaurya.shopfront.owner.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items

import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shaurya.shopfront.R
import com.shaurya.shopfront.data.CredentialStore
import com.shaurya.shopfront.data.net.Api
import com.shaurya.shopfront.data.net.ApiResult
import com.shaurya.shopfront.data.net.UserDto
import com.shaurya.shopfront.data.net.call
import com.shaurya.shopfront.data.net.patchOf
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class UsersViewModel @Inject constructor(private val api: Api, private val creds: CredentialStore) : ViewModel() {
    var users by mutableStateOf<List<UserDto>?>(null); private set
    var error by mutableStateOf<AdminErr?>(null); private set
    private val keys = IntentKeys()
    private var last: (() -> Unit)? = null

    fun load() {
        last = ::load
        viewModelScope.launch {
            val r = call { api.users() }
            error = r.err()
            if (r is ApiResult.Ok) users = r.value.users
        }
    }

    fun retry() { last?.invoke() }

    /** [field] is "status" or "role". The key is per intent and survives only a network failure. */
    fun set(u: UserDto, field: String, value: String) {
        val intent = "${u.id}|$field=$value"
        val act = { set(u, field, value) }
        last = act
        viewModelScope.launch {
            val r = call { api.patchUser(u.id, keys.keyFor(intent), patchOf(field to value)) }
            error = r.err()
            if (r !is ApiResult.Network) keys.done(intent)
            if (r is ApiResult.Ok) users = users?.map { if (it.id == u.id) r.value.user else it }
        }
    }

    val myId get() = creds.state.value?.me?.id
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UsersScreen(vm: UsersViewModel, onBack: () -> Unit) {
    LaunchedEffect(Unit) { vm.load() }
    AdminScaffold(stringResource(R.string.admin_users), onBack) {
        vm.error?.let { AdminErrorBox(it, vm::retry) }
        LazyColumn(Modifier.fillMaxSize()) {
            // Pending users first: they are the ones waiting on the admin.
            items(vm.users.orEmpty().sortedBy { it.status != "PENDING" }, key = { it.id }) { u ->
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.admin_user_line, u.displayName, u.role, u.status))
                    Text(u.email)
                    if (u.id != vm.myId) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            when (u.status) {
                                "PENDING" -> Button(onClick = { vm.set(u, "status", "ACTIVE") }) { Text(stringResource(R.string.admin_user_approve)) }
                                "ACTIVE" -> OutlinedButton(onClick = { vm.set(u, "status", "DISABLED") }) { Text(stringResource(R.string.admin_user_disable)) }
                                else -> OutlinedButton(onClick = { vm.set(u, "status", "ACTIVE") }) { Text(stringResource(R.string.admin_user_enable)) }
                            }
                            if (u.role == "OWNER") OutlinedButton(onClick = { vm.set(u, "role", "ADMIN") }) { Text(stringResource(R.string.admin_user_make_admin)) }
                            else OutlinedButton(onClick = { vm.set(u, "role", "OWNER") }) { Text(stringResource(R.string.admin_user_make_owner)) }
                        }
                    }
                }
                HorizontalDivider()
            }
        }
    }
}
