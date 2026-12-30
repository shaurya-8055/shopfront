package com.shaurya.shopfront.owner.admin

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil3.compose.AsyncImage
import com.shaurya.shopfront.R
import com.shaurya.shopfront.core.photoModel
import com.shaurya.shopfront.data.net.Api
import com.shaurya.shopfront.data.net.ApiResult
import com.shaurya.shopfront.data.net.BannerDto
import com.shaurya.shopfront.data.net.call
import com.shaurya.shopfront.data.net.patchOf
import com.shaurya.shopfront.ui.kit.EmptyOrLoading
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Website posters, in the order the home page shows them. */
@HiltViewModel
class PostersViewModel @Inject constructor(private val api: Api) : ViewModel() {
    var banners by mutableStateOf<List<BannerDto>?>(null); private set
    var error by mutableStateOf<AdminErr?>(null); private set
    /** True while a change is in flight: the controls wait, so a double tap cannot send it twice. */
    var busy by mutableStateOf(false); private set
    private val keys = IntentKeys()
    private var last: (() -> Unit)? = null

    fun load() {
        last = ::load
        viewModelScope.launch { fetch() }
    }

    fun retry() { last?.invoke() }

    private suspend fun fetch() {
        val r = call { api.banners() }
        error = r.err()
        if (r is ApiResult.Ok) banners = r.value.sortedBy { it.position }
    }

    fun setActive(id: String, on: Boolean): Unit = write("$id|active=$on", { setActive(id, on) }, { api.patchBanner(id, it, patchOf("active" to on)) }) { saved ->
        banners = banners?.map { if (it.id == id) saved else it }
    }

    /** [delta] is -1 (up) or 1 (down). Every other position shifts too, so the list is read again. */
    fun move(id: String, delta: Int) {
        val list = banners ?: return
        val from = list.indexOfFirst { it.id == id }
        val to = from + delta
        if (from < 0 || to !in list.indices) return
        write("$id|position=$to", { move(id, delta) }, { api.patchBanner(id, it, patchOf("position" to to)) }) { fetch() }
    }

    fun delete(id: String): Unit = write("$id|delete", { delete(id) }, { api.deleteBanner(id, it) }) {
        banners = banners?.filterNot { it.id == id }
    }

    /** The key is kept only after a network failure; any server answer (a 409 is stored under its key) drops it. */
    private fun <T> write(
        intent: String,
        again: () -> Unit,
        send: suspend (String) -> retrofit2.Response<T>,
        done: suspend (T) -> Unit,
    ) {
        if (busy) return
        last = again
        busy = true
        viewModelScope.launch {
            try {
                keys.dropOthers(intent)
                val r = call { send(keys.keyFor(intent)) }
                error = r.err()
                if (r !is ApiResult.Network) keys.done(intent)
                if (r is ApiResult.Ok) done(r.value)
            } finally {
                busy = false
            }
        }
    }
}

@Composable
fun PostersScreen(vm: PostersViewModel, onBack: () -> Unit, onAdd: () -> Unit, onEdit: (String) -> Unit) {
    LaunchedEffect(Unit) { vm.load() }
    var confirming by remember { mutableStateOf<BannerDto?>(null) }
    confirming?.let { b ->
        AlertDialog(
            onDismissRequest = { confirming = null },
            title = { Text(stringResource(R.string.admin_poster_delete_q, posterName(b))) },
            confirmButton = { Button(onClick = { vm.delete(b.id); confirming = null }) { Text(stringResource(R.string.admin_poster_delete)) } },
            dismissButton = { TextButton(onClick = { confirming = null }) { Text(stringResource(R.string.admin_cancel)) } },
        )
    }
    AdminScaffold(stringResource(R.string.admin_posters), onBack) {
        vm.error?.let { AdminErrorBox(it, vm::retry) }
        Button(onClick = onAdd, enabled = !vm.busy, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Icon(Icons.Default.Add, null)
            Text(stringResource(R.string.admin_poster_add), Modifier.padding(start = 8.dp))
        }
        val list = vm.banners
        LazyColumn(Modifier.fillMaxSize()) {
            if (list.isNullOrEmpty() && vm.error == null) item {
                EmptyOrLoading(loading = list == null, emptyText = stringResource(R.string.admin_poster_none))
            }
            itemsIndexed(list.orEmpty(), key = { _, b -> b.id }) { i, b ->
                PosterRow(b, first = i == 0, last = i == list.orEmpty().lastIndex, vm, onEdit = { onEdit(b.id) }, onDelete = { confirming = b })
                HorizontalDivider()
            }
        }
    }
}

/** The title, or "(no title)". */
@Composable
private fun posterName(b: BannerDto) = b.title.ifBlank { stringResource(R.string.admin_poster_no_title) }

@Composable
private fun PosterRow(b: BannerDto, first: Boolean, last: Boolean, vm: PostersViewModel, onEdit: () -> Unit, onDelete: () -> Unit) {
    val name = posterName(b)
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        // Tapping the picture or title opens the poster to change its title, link or on/off.
        Row(
            Modifier.fillMaxWidth().clickable(enabled = !vm.busy, onClickLabel = stringResource(R.string.admin_poster_edit), onClick = onEdit),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            AsyncImage(photoModel(LocalContext.current, b.sha), contentDescription = null, Modifier.width(128.dp).aspectRatio(2f).clip(RoundedCornerShape(8.dp)))
            Column(Modifier.weight(1f)) {
                Text(name)
                Text(
                    when {
                        b.linkKind == "NONE" -> stringResource(R.string.admin_poster_no_link)
                        b.linkLabel == null -> stringResource(R.string.admin_poster_link_removed)
                        else -> stringResource(R.string.admin_poster_opens, b.linkLabel)
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Label and switch are one target and one TalkBack node, like the toggles on the product screen.
            Row(
                Modifier.weight(1f).heightIn(min = 56.dp)
                    .toggleable(b.active, enabled = !vm.busy, role = Role.Switch, onValueChange = { vm.setActive(b.id, it) }),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Switch(b.active, null, enabled = !vm.busy)
                Text(stringResource(R.string.admin_poster_show))
            }
            IconButton(onClick = { vm.move(b.id, -1) }, enabled = !vm.busy && !first) {
                Icon(Icons.Default.KeyboardArrowUp, stringResource(R.string.admin_poster_up, name))
            }
            IconButton(onClick = { vm.move(b.id, 1) }, enabled = !vm.busy && !last) {
                Icon(Icons.Default.KeyboardArrowDown, stringResource(R.string.admin_poster_down, name))
            }
            IconButton(onClick = onDelete, enabled = !vm.busy) {
                Icon(Icons.Default.Delete, stringResource(R.string.admin_poster_delete_desc, name))
            }
        }
    }
}
