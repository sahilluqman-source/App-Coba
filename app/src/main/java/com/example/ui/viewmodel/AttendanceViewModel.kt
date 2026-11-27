package com.example.ui.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AttendanceRepository
import com.example.data.model.AttendanceRecord
import com.example.data.model.AttendanceStatus
import com.example.data.model.LeaveRequest
import com.example.data.model.LeaveType
import com.example.data.model.UiState
import com.example.data.model.UserProfile
import com.example.data.model.WorkMode
import com.example.util.DateTimeUtils
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

data class ActionFeedback(
    val message: String,
    val isError: Boolean = false
)

class AttendanceViewModel(
    private val repository: AttendanceRepository,
    val currentUserId: String
) : ViewModel() {

    val profileState: StateFlow<UiState<UserProfile?>> =
        repository.observeProfile(currentUserId)
            .toUiState("Gagal memuat profil")

    val attendancesState: StateFlow<UiState<List<AttendanceRecord>>> =
        repository.observeAttendances(currentUserId)
            .toUiState("Gagal memuat riwayat absensi")

    val leaveRequestsState: StateFlow<UiState<List<LeaveRequest>>> =
        repository.observeLeaveRequests(currentUserId)
            .toUiState("Gagal memuat daftar pengajuan izin")

    private val _isMutating = MutableStateFlow(false)
    val isMutating: StateFlow<Boolean> = _isMutating.asStateFlow()

    private val _feedback = MutableSharedFlow<ActionFeedback>(extraBufferCapacity = 4)
    val feedback: SharedFlow<ActionFeedback> = _feedback.asSharedFlow()

    init {
        val currentUser = Firebase.auth.currentUser
        if (currentUser != null && currentUser.uid == currentUserId) {
            viewModelScope.launch {
                repository.ensureUserProfile(currentUser)
                    .onFailure { err ->
                        Log.w(TAG, "Profile initialization warning: ${err.message}")
                    }
            }
        }
    }

    fun checkIn(workMode: WorkMode, note: String) {
        if (_isMutating.value) return
        viewModelScope.launch {
            _isMutating.value = true
            try {
                val nowMs = System.currentTimeMillis()
                val dateKey = DateTimeUtils.todayDateKey(nowMs)
                val profile = (profileState.value as? UiState.Success)?.data
                val shiftHour = (profile?.workStartHour ?: 9L).toInt()
                val shiftMinute = (profile?.workStartMinute ?: 0L).toInt()
                val status = if (DateTimeUtils.isLateCheckIn(nowMs, shiftHour, shiftMinute)) {
                    AttendanceStatus.LATE
                } else {
                    AttendanceStatus.ON_TIME
                }

                repository.checkIn(
                    userId = currentUserId,
                    dateKey = dateKey,
                    checkInTimeMs = nowMs,
                    workMode = workMode,
                    status = status,
                    note = note
                ).onSuccess {
                    val statusLabel = if (status == AttendanceStatus.ON_TIME) "Tepat Waktu" else "Terlambat"
                    _feedback.tryEmit(ActionFeedback("Absen masuk berhasil ($statusLabel)"))
                }.onFailure { err ->
                    _feedback.tryEmit(
                        ActionFeedback(err.localizedMessage ?: "Gagal mencatat absen masuk", isError = true)
                    )
                }
            } finally {
                _isMutating.value = false
            }
        }
    }

    fun checkOut(dateKey: String, checkOutNote: String) {
        if (_isMutating.value) return
        viewModelScope.launch {
            _isMutating.value = true
            try {
                val nowMs = System.currentTimeMillis()
                repository.checkOut(
                    userId = currentUserId,
                    dateKey = dateKey,
                    checkOutTimeMs = nowMs,
                    checkOutNote = checkOutNote
                ).onSuccess {
                    _feedback.tryEmit(ActionFeedback("Absen pulang berhasil dicatat"))
                }.onFailure { err ->
                    _feedback.tryEmit(
                        ActionFeedback(err.localizedMessage ?: "Gagal mencatat absen pulang", isError = true)
                    )
                }
            } finally {
                _isMutating.value = false
            }
        }
    }

    fun updateAttendanceNote(dateKey: String, note: String) {
        if (_isMutating.value) return
        viewModelScope.launch {
            _isMutating.value = true
            try {
                repository.updateAttendanceNote(currentUserId, dateKey, note)
                    .onSuccess {
                        _feedback.tryEmit(ActionFeedback("Catatan absensi diperbarui"))
                    }
                    .onFailure { err ->
                        _feedback.tryEmit(
                            ActionFeedback(err.localizedMessage ?: "Gagal memperbarui catatan", isError = true)
                        )
                    }
            } finally {
                _isMutating.value = false
            }
        }
    }

    fun deleteAttendance(dateKey: String) {
        if (_isMutating.value) return
        viewModelScope.launch {
            _isMutating.value = true
            try {
                repository.deleteAttendance(currentUserId, dateKey)
                    .onSuccess {
                        _feedback.tryEmit(ActionFeedback("Catatan absensi dihapus"))
                    }
                    .onFailure { err ->
                        _feedback.tryEmit(
                            ActionFeedback(err.localizedMessage ?: "Gagal menghapus catatan", isError = true)
                        )
                    }
            } finally {
                _isMutating.value = false
            }
        }
    }

    fun submitLeaveRequest(
        leaveType: LeaveType,
        startDate: String,
        endDate: String,
        reason: String,
        onSubmitted: () -> Unit
    ) {
        if (_isMutating.value) return
        viewModelScope.launch {
            _isMutating.value = true
            try {
                repository.submitLeaveRequest(
                    userId = currentUserId,
                    leaveType = leaveType,
                    startDate = startDate,
                    endDate = endDate,
                    reason = reason
                ).onSuccess {
                    _feedback.tryEmit(ActionFeedback("Pengajuan ${leaveType.label} berhasil dikirim"))
                    onSubmitted()
                }.onFailure { err ->
                    _feedback.tryEmit(
                        ActionFeedback(err.localizedMessage ?: "Gagal mengirim pengajuan", isError = true)
                    )
                }
            } finally {
                _isMutating.value = false
            }
        }
    }

    fun cancelLeaveRequest(requestId: String) {
        if (_isMutating.value) return
        viewModelScope.launch {
            _isMutating.value = true
            try {
                repository.cancelLeaveRequest(currentUserId, requestId)
                    .onSuccess {
                        _feedback.tryEmit(ActionFeedback("Pengajuan izin dibatalkan"))
                    }
                    .onFailure { err ->
                        _feedback.tryEmit(
                            ActionFeedback(err.localizedMessage ?: "Gagal membatalkan pengajuan", isError = true)
                        )
                    }
            } finally {
                _isMutating.value = false
            }
        }
    }

    fun deleteLeaveRequest(requestId: String) {
        if (_isMutating.value) return
        viewModelScope.launch {
            _isMutating.value = true
            try {
                repository.deleteLeaveRequest(currentUserId, requestId)
                    .onSuccess {
                        _feedback.tryEmit(ActionFeedback("Pengajuan izin dihapus"))
                    }
                    .onFailure { err ->
                        _feedback.tryEmit(
                            ActionFeedback(err.localizedMessage ?: "Gagal menghapus pengajuan", isError = true)
                        )
                    }
            } finally {
                _isMutating.value = false
            }
        }
    }

    fun saveProfile(
        displayName: String,
        department: String,
        jobTitle: String,
        workStartHour: Int,
        workStartMinute: Int,
        workEndHour: Int,
        workEndMinute: Int
    ) {
        if (_isMutating.value) return
        viewModelScope.launch {
            _isMutating.value = true
            try {
                repository.updateProfile(
                    userId = currentUserId,
                    displayName = displayName,
                    department = department,
                    jobTitle = jobTitle,
                    workStartHour = workStartHour,
                    workStartMinute = workStartMinute,
                    workEndHour = workEndHour,
                    workEndMinute = workEndMinute
                ).onSuccess {
                    _feedback.tryEmit(ActionFeedback("Profil dan jam kerja disimpan"))
                }.onFailure { err ->
                    _feedback.tryEmit(
                        ActionFeedback(err.localizedMessage ?: "Gagal menyimpan profil", isError = true)
                    )
                }
            } finally {
                _isMutating.value = false
            }
        }
    }

    private fun <T> Flow<T>.toUiState(defaultError: String): StateFlow<UiState<T>> =
        map<T, UiState<T>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, defaultError, rootError)
                emit(UiState.Error(rootError.localizedMessage ?: defaultError))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    private companion object {
        const val TAG = "AttendanceVM"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
