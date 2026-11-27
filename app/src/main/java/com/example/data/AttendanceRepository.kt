package com.example.data

import android.content.Context
import com.example.R
import com.example.data.model.AttendanceRecord
import com.example.data.model.AttendanceStatus
import com.example.data.model.LeaveRequest
import com.example.data.model.LeaveStatus
import com.example.data.model.LeaveType
import com.example.data.model.UserProfile
import com.example.data.model.WorkMode
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlin.coroutines.cancellation.CancellationException

class AttendanceRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(expectedUserId: String? = null): String {
        val uid = auth.currentUser?.uid
            ?: throw IllegalStateException("Pengguna harus masuk dengan Google terlebih dahulu.")
        if (expectedUserId != null) {
            check(uid == expectedUserId) { "Sesi pengguna berubah; operasi dibatalkan." }
        }
        return uid
    }

    fun observeProfile(userId: String): Flow<UserProfile?> = flow {
        require(userId.isNotBlank()) { "User ID tidak boleh kosong." }
        val docRef = db.collection("users").document(userId)
        emitAll(
            docRef.snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    } else {
                        null
                    }
                }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.GET, docRef.path, userId)
                    throw error
                }
        )
    }

    suspend fun ensureUserProfile(user: FirebaseUser): Result<Unit> {
        val path = "users/${user.uid}"
        return try {
            val uid = requireUserId(user.uid)
            val docRef = db.collection("users").document(uid)
            val snapshot = docRef.get().await()
            if (!snapshot.exists()) {
                val safeDisplayName = (user.displayName?.trim().takeIf { !it.isNullOrBlank() }
                    ?: user.email?.substringBefore("@")?.takeIf { it.isNotBlank() }
                    ?: "Karyawan").take(100)
                val safeEmail = (user.email ?: "").take(150)
                val payload = mapOf(
                    "userId" to uid,
                    "displayName" to safeDisplayName,
                    "email" to safeEmail,
                    "department" to "Operasional",
                    "jobTitle" to "Karyawan",
                    "workStartHour" to 9L,
                    "workStartMinute" to 0L,
                    "workEndHour" to 17L,
                    "workEndMinute" to 0L,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateProfile(
        userId: String,
        displayName: String,
        department: String,
        jobTitle: String,
        workStartHour: Int,
        workStartMinute: Int,
        workEndHour: Int,
        workEndMinute: Int
    ): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = requireUserId(userId)
            val trimmedName = displayName.trim()
            val trimmedDept = department.trim()
            val trimmedTitle = jobTitle.trim()
            require(trimmedName.length in 1..100) { "Nama lengkap harus 1–100 karakter." }
            require(trimmedDept.length in 1..60) { "Divisi harus 1–60 karakter." }
            require(trimmedTitle.length in 1..60) { "Jabatan harus 1–60 karakter." }
            require(workStartHour in 0..23 && workStartMinute in 0..59) { "Jam masuk tidak valid." }
            require(workEndHour in 0..23 && workEndMinute in 0..59) { "Jam pulang tidak valid." }

            val updates = mapOf(
                "displayName" to trimmedName,
                "department" to trimmedDept,
                "jobTitle" to trimmedTitle,
                "workStartHour" to workStartHour.toLong(),
                "workStartMinute" to workStartMinute.toLong(),
                "workEndHour" to workEndHour.toLong(),
                "workEndMinute" to workEndMinute.toLong(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("users").document(uid).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    fun observeAttendances(userId: String): Flow<List<AttendanceRecord>> = flow {
        require(userId.isNotBlank()) { "User ID tidak boleh kosong." }
        val colRef = db.collection("users").document(userId).collection("attendances")
        emitAll(
            colRef.orderBy("checkInTimeMs", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        AttendanceRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.LIST, colRef.path, userId)
                    throw error
                }
        )
    }

    suspend fun checkIn(
        userId: String,
        dateKey: String,
        checkInTimeMs: Long,
        workMode: WorkMode,
        status: AttendanceStatus,
        note: String?
    ): Result<Unit> {
        val path = "users/$userId/attendances/$dateKey"
        return try {
            val uid = requireUserId(userId)
            require(dateKey.matches(Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$"))) { "Format tanggal tidak valid." }
            require(checkInTimeMs > 0L) { "Waktu masuk tidak valid." }
            val cleanNote = note?.trim()?.takeIf { it.isNotEmpty() }?.take(300)

            val docRef = db.collection("users").document(uid)
                .collection("attendances").document(dateKey)

            @Suppress("UNCHECKED_CAST")
            val payload = mapOf(
                "userId" to uid,
                "dateKey" to dateKey,
                "checkInTimeMs" to checkInTimeMs,
                "workMode" to workMode.name,
                "status" to status.name,
                "note" to cleanNote,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null } as Map<String, Any>

            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun checkOut(
        userId: String,
        dateKey: String,
        checkOutTimeMs: Long,
        checkOutNote: String?
    ): Result<Unit> {
        val path = "users/$userId/attendances/$dateKey"
        return try {
            val uid = requireUserId(userId)
            require(dateKey.isNotBlank()) { "Tanggal absensi tidak valid." }
            require(checkOutTimeMs > 0L) { "Waktu pulang tidak valid." }
            val cleanNote = checkOutNote?.trim()?.takeIf { it.isNotEmpty() }?.take(300)

            val docRef = db.collection("users").document(uid)
                .collection("attendances").document(dateKey)

            @Suppress("UNCHECKED_CAST")
            val updates = mapOf(
                "checkOutTimeMs" to checkOutTimeMs,
                "checkOutNote" to cleanNote,
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null } as Map<String, Any>

            docRef.update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateAttendanceNote(
        userId: String,
        dateKey: String,
        note: String
    ): Result<Unit> {
        val path = "users/$userId/attendances/$dateKey"
        return try {
            val uid = requireUserId(userId)
            val cleanNote = note.trim().take(300)
            val docRef = db.collection("users").document(uid)
                .collection("attendances").document(dateKey)
            docRef.update(
                mapOf(
                    "note" to cleanNote,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteAttendance(userId: String, dateKey: String): Result<Unit> {
        val path = "users/$userId/attendances/$dateKey"
        return try {
            val uid = requireUserId(userId)
            db.collection("users").document(uid)
                .collection("attendances").document(dateKey)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    fun observeLeaveRequests(userId: String): Flow<List<LeaveRequest>> = flow {
        require(userId.isNotBlank()) { "User ID tidak boleh kosong." }
        val colRef = db.collection("users").document(userId).collection("leaveRequests")
        emitAll(
            colRef.orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        LeaveRequest::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.LIST, colRef.path, userId)
                    throw error
                }
        )
    }

    suspend fun submitLeaveRequest(
        userId: String,
        leaveType: LeaveType,
        startDate: String,
        endDate: String,
        reason: String
    ): Result<Unit> {
        var path = "users/$userId/leaveRequests"
        return try {
            val uid = requireUserId(userId)
            val trimmedReason = reason.trim()
            require(trimmedReason.length in 3..300) { "Alasan izin harus antara 3–300 karakter." }
            require(startDate.matches(Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$"))) { "Tanggal mulai tidak valid." }
            require(endDate.matches(Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$"))) { "Tanggal selesai tidak valid." }
            require(endDate >= startDate) { "Tanggal selesai harus sama atau setelah tanggal mulai." }

            val docRef = db.collection("users").document(uid)
                .collection("leaveRequests").document()
            path = docRef.path

            val payload = mapOf(
                "userId" to uid,
                "leaveType" to leaveType.name,
                "startDate" to startDate,
                "endDate" to endDate,
                "reason" to trimmedReason,
                "status" to LeaveStatus.DIAJUKAN.name,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun cancelLeaveRequest(userId: String, requestId: String): Result<Unit> {
        val path = "users/$userId/leaveRequests/$requestId"
        return try {
            val uid = requireUserId(userId)
            require(requestId.isNotBlank()) { "ID pengajuan tidak valid." }
            db.collection("users").document(uid)
                .collection("leaveRequests").document(requestId)
                .update(
                    mapOf(
                        "status" to LeaveStatus.DIBATALKAN.name,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteLeaveRequest(userId: String, requestId: String): Result<Unit> {
        val path = "users/$userId/leaveRequests/$requestId"
        return try {
            val uid = requireUserId(userId)
            require(requestId.isNotBlank()) { "ID pengajuan tidak valid." }
            db.collection("users").document(uid)
                .collection("leaveRequests").document(requestId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    private fun logStreamErrorIfActive(
        error: Throwable,
        operationType: OperationType,
        path: String,
        expectedUid: String
    ) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) return
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == expectedUid) {
            handleFirestoreError(exceptionToLog, operationType, path)
        }
    }
}
