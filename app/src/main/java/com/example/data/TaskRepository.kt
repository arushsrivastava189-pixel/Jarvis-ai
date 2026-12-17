package com.example.data

import android.content.Context
import androidx.annotation.Keep
import com.example.R
import com.example.ai.safeAuthOrNull
import com.example.ai.safeFirestoreOrNull
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

enum class TaskPriority(val label: String) {
    LOW("Low"),
    NORMAL("Normal"),
    HIGH("High"),
    CRITICAL("Critical");

    companion object {
        fun fromRaw(raw: String?): TaskPriority =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: NORMAL
    }
}

enum class TaskCategory(val label: String) {
    GENERAL("General"),
    WORK("Work"),
    PERSONAL("Personal"),
    GAMING("Gaming"),
    STUDY("Study");

    companion object {
        fun fromRaw(raw: String?): TaskCategory =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: GENERAL
    }
}

@Keep
@IgnoreExtraProperties
data class JarvisTask(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val notes: String = "",
    val priority: String = TaskPriority.NORMAL.name,
    val category: String = TaskCategory.GENERAL.name,
    val completed: Boolean = false,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null,
)

class TaskRepository(
    private val db: FirebaseFirestore?,
    private val auth: FirebaseAuth? = safeAuthOrNull(),
) {
    constructor(context: Context) : this(
        db = safeFirestoreOrNull(
            context.applicationContext.getString(R.string.firestore_database_id)
        ),
        auth = safeAuthOrNull(),
    )

    private fun requireDb(): FirebaseFirestore =
        db ?: throw IllegalStateException("Cloud database is not configured in this APK build.")

    private fun requireUserId(): String =
        auth?.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing tasks.")

    fun observeTasks(userId: String): Flow<List<JarvisTask>> = flow {
        val firestore = requireDb()
        val uid = requireUserId()
        check(uid == userId) { "Authenticated user mismatch." }
        val path = "users/$uid/tasks"
        emitAll(
            firestore.collection("users")
                .document(uid)
                .collection("tasks")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        JarvisTask::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedWith(
                        compareBy<JarvisTask> { it.completed }
                            .thenByDescending { it.createdAt ?: Timestamp(0, 0) }
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth?.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun addTask(
        title: String,
        notes: String = "",
        priority: TaskPriority = TaskPriority.NORMAL,
        category: TaskCategory = TaskCategory.GENERAL,
    ): Result<Unit> {
        val uidHint = auth?.currentUser?.uid ?: "unauthenticated"
        var docPath = "users/$uidHint/tasks"
        return try {
            val firestore = requireDb()
            val uid = requireUserId()
            val cleanTitle = title.trim().take(140)
            require(cleanTitle.isNotEmpty()) { "Task title cannot be empty." }
            val cleanNotes = notes.trim().take(400)

            val docRef = firestore.collection("users").document(uid).collection("tasks").document()
            docPath = docRef.path

            val payload = mapOf(
                "userId" to uid,
                "title" to cleanTitle,
                "notes" to cleanNotes,
                "priority" to priority.name,
                "category" to category.name,
                "completed" to false,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun setTaskCompleted(taskId: String, completed: Boolean): Result<Unit> {
        val uidHint = auth?.currentUser?.uid ?: "unauthenticated"
        var docPath = "users/$uidHint/tasks/$taskId"
        return try {
            val firestore = requireDb()
            val uid = requireUserId()
            require(taskId.isNotBlank()) { "Task ID must not be blank." }
            val docRef = firestore.collection("users").document(uid).collection("tasks").document(taskId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "completed" to completed,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteTask(taskId: String): Result<Unit> {
        val uidHint = auth?.currentUser?.uid ?: "unauthenticated"
        var docPath = "users/$uidHint/tasks/$taskId"
        return try {
            val firestore = requireDb()
            val uid = requireUserId()
            require(taskId.isNotBlank()) { "Task ID must not be blank." }
            val docRef = firestore.collection("users").document(uid).collection("tasks").document(taskId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }
}
