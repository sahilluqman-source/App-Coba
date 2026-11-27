package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class WorkMode(val label: String, val fullLabel: String) {
    WFO("WFO", "Kerja dari Kantor"),
    WFH("WFH", "Kerja dari Rumah"),
    DINAS("Dinas", "Dinas Luar");

    companion object {
        fun fromRaw(raw: String?): WorkMode =
            entries.firstOrNull { it.name == raw } ?: WFO
    }
}

enum class AttendanceStatus(val label: String) {
    ON_TIME("Tepat Waktu"),
    LATE("Terlambat");

    companion object {
        fun fromRaw(raw: String?): AttendanceStatus =
            entries.firstOrNull { it.name == raw } ?: ON_TIME
    }
}

enum class LeaveType(val label: String) {
    SAKIT("Sakit"),
    IZIN("Izin"),
    CUTI("Cuti"),
    DINAS("Dinas");

    companion object {
        fun fromRaw(raw: String?): LeaveType =
            entries.firstOrNull { it.name == raw } ?: IZIN
    }
}

enum class LeaveStatus(val label: String) {
    DIAJUKAN("Menunggu"),
    DISETUJUI("Disetujui"),
    DIBATALKAN("Dibatalkan");

    companion object {
        fun fromRaw(raw: String?): LeaveStatus =
            entries.firstOrNull { it.name == raw } ?: DIAJUKAN
    }
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val email: String = "",
    val department: String = "Operasional",
    val jobTitle: String = "Karyawan",
    val workStartHour: Long = 9L,
    val workStartMinute: Long = 0L,
    val workEndHour: Long = 17L,
    val workEndMinute: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AttendanceRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val dateKey: String = "",
    val checkInTimeMs: Long = 0L,
    val checkOutTimeMs: Long? = null,
    val workMode: String = WorkMode.WFO.name,
    val status: String = AttendanceStatus.ON_TIME.name,
    val note: String? = null,
    val checkOutNote: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val parsedWorkMode: WorkMode
        get() = WorkMode.fromRaw(workMode)

    val parsedStatus: AttendanceStatus
        get() = AttendanceStatus.fromRaw(status)

    val hasCheckedOut: Boolean
        get() = checkOutTimeMs != null && checkOutTimeMs > 0L
}

@Keep
@IgnoreExtraProperties
data class LeaveRequest(
    @DocumentId val id: String = "",
    val userId: String = "",
    val leaveType: String = LeaveType.IZIN.name,
    val startDate: String = "",
    val endDate: String = "",
    val reason: String = "",
    val status: String = LeaveStatus.DIAJUKAN.name,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val parsedLeaveType: LeaveType
        get() = LeaveType.fromRaw(leaveType)

    val parsedStatus: LeaveStatus
        get() = LeaveStatus.fromRaw(status)
}

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}
