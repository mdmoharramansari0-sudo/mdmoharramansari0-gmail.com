package com.example.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.LiveRoom
import com.example.data.LiveRoomRepository
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface RoomsUiState {
    data object Loading : RoomsUiState
    data class Success(val rooms: List<LiveRoom>) : RoomsUiState
    data class Error(val message: String) : RoomsUiState
}

class LiveCamViewModel(
    private val repository: LiveRoomRepository,
    private val currentMonitorUid: String
) : ViewModel() {

    val roomsState: StateFlow<RoomsUiState> = repository.observeMonitorRooms(currentMonitorUid)
        .map<List<LiveRoom>, RoomsUiState> { RoomsUiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing monitor links", rootError)
            emit(RoomsUiState.Error(rootError.message ?: "Failed to load links."))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = RoomsUiState.Loading
        )

    private val _isCreatingRoom = MutableStateFlow(false)
    val isCreatingRoom: StateFlow<Boolean> = _isCreatingRoom.asStateFlow()

    private val _actionError = MutableStateFlow<String?>(null)
    val actionError: StateFlow<String?> = _actionError.asStateFlow()

    fun generateCameraLink(label: String, onCreated: (String) -> Unit) {
        if (_isCreatingRoom.value) return
        _isCreatingRoom.value = true
        _actionError.value = null
        viewModelScope.launch {
            val result = repository.createMonitorLink(label)
            _isCreatingRoom.value = false
            result.onSuccess { room ->
                onCreated(room.id)
            }.onFailure { err ->
                _actionError.value = err.message ?: "Could not generate link."
            }
        }
    }

    fun deleteLink(roomId: String) {
        _actionError.value = null
        viewModelScope.launch {
            repository.deleteRoom(roomId).onFailure { err ->
                _actionError.value = err.message ?: "Could not delete link."
            }
        }
    }

    private companion object {
        const val TAG = "LiveCamVM"
    }
}
