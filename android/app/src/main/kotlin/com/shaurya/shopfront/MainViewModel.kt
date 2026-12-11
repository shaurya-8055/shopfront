package com.shaurya.shopfront

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shaurya.shopfront.core.Mode
import com.shaurya.shopfront.core.ModeStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class MainViewModel @Inject constructor(private val modeStore: ModeStore) : ViewModel() {
    /** null until DataStore has been read, so the chooser never flashes for an already-set device. */
    val mode: StateFlow<Mode?> =
        modeStore.mode.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun choose(mode: Mode) {
        viewModelScope.launch { modeStore.set(mode) }
    }
}
