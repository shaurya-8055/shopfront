package com.shaurya.shopfront.owner.category

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shaurya.shopfront.R
import com.shaurya.shopfront.core.model.DisplayStyle
import com.shaurya.shopfront.data.CatalogRepository
import com.shaurya.shopfront.data.db.CatalogDao
import com.shaurya.shopfront.data.net.patchOf
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class CategoryEditViewModel @Inject constructor(private val dao: CatalogDao, private val repo: CatalogRepository) : ViewModel() {
    var name by mutableStateOf(""); var nameHi by mutableStateOf("")
    var style by mutableStateOf(DisplayStyle.TILES); var hidden by mutableStateOf(false)
    var saved by mutableStateOf(false); private set
    private var id: String? = null
    private var loaded = false
    private var orig: com.shaurya.shopfront.data.db.CategoryEntity? = null
    val canSave get() = name.isNotBlank()

    fun load(categoryId: String?) {
        if (loaded) return
        loaded = true
        id = categoryId ?: return
        viewModelScope.launch {
            val c = dao.categoryById(categoryId) ?: return@launch
            orig = c; name = c.nameEn; nameHi = c.nameHi.orEmpty(); hidden = c.isHidden
            style = DisplayStyle.entries.firstOrNull { it.name == c.displayStyle } ?: DisplayStyle.TILES
        }
    }

    fun save() {
        if (!canSave) return
        viewModelScope.launch {
            val hi = nameHi.trim().ifEmpty { null }
            val o = orig
            if (id == null) repo.createCategory(name.trim(), style.name, hi, hidden)
            else if (o != null) {
                val f = ArrayList<Pair<String, Any?>>()
                if (o.nameEn != name.trim()) f += "name_en" to name.trim()
                if (o.nameHi != hi) f += "name_hi" to hi // null clears it
                if (o.displayStyle != style.name) f += "display_style" to style.name
                if (o.isHidden != hidden) f += "is_hidden" to hidden
                if (f.isNotEmpty()) repo.patchCategory(o.id, patchOf(*f.toTypedArray()))
            }
            saved = true
        }
    }
}

@Composable
fun CategoryEditScreen(vm: CategoryEditViewModel, categoryId: String?, onClose: () -> Unit) {
    LaunchedEffect(categoryId) { vm.load(categoryId) }
    LaunchedEffect(vm.saved) { if (vm.saved) onClose() }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(if (categoryId == null) R.string.owner_cat_title_new else R.string.owner_cat_title_edit), style = MaterialTheme.typography.headlineMedium)
            OutlinedTextField(vm.name, { vm.name = it }, singleLine = true, label = { Text(stringResource(R.string.owner_name)) }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(vm.nameHi, { vm.nameHi = it }, singleLine = true, label = { Text(stringResource(R.string.owner_name_hi)) }, modifier = Modifier.fillMaxWidth())
            Text(stringResource(R.string.owner_cat_style), style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(vm.style == DisplayStyle.TILES, { vm.style = DisplayStyle.TILES }, label = { Text(stringResource(R.string.owner_style_tiles)) })
                FilterChip(vm.style == DisplayStyle.PRICE_LIST, { vm.style = DisplayStyle.PRICE_LIST }, label = { Text(stringResource(R.string.owner_style_list)) })
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.owner_hide), Modifier.weight(1f))
                Switch(vm.hidden, { vm.hidden = it })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onClose, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { Text(stringResource(R.string.owner_cancel)) }
                Button(onClick = vm::save, enabled = vm.canSave, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { Text(stringResource(R.string.owner_save)) }
            }
        }
    }
}
