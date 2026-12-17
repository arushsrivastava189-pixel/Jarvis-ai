package com.example.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.JarvisTask
import com.example.data.TaskCategory
import com.example.data.TaskPriority
import com.example.data.TaskRepository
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

sealed interface TasksUiState {
    data object Loading : TasksUiState
    data class Success(val tasks: List<JarvisTask>) : TasksUiState
    data class Error(val message: String) : TasksUiState
}

class TasksViewModel(
    private val repository: TaskRepository,
    private val currentUserId: String,
) : ViewModel() {

    val tasksState: StateFlow<TasksUiState> = repository.observeTasks(currentUserId)
        .map<List<JarvisTask>, TasksUiState> { TasksUiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing tasks", rootError)
            emit(TasksUiState.Error(rootError.localizedMessage ?: "Failed to load tasks."))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = TasksUiState.Loading,
        )

    private val _mutationError = MutableStateFlow<String?>(null)
    val mutationError: StateFlow<String?> = _mutationError.asStateFlow()

    fun addTask(
        title: String,
        notes: String = "",
        priority: TaskPriority = TaskPriority.NORMAL,
        category: TaskCategory = TaskCategory.GENERAL,
    ) {
        viewModelScope.launch {
            val result = repository.addTask(title, notes, priority, category)
            result.onFailure { err ->
                _mutationError.value = err.localizedMessage ?: "Could not save task."
            }
        }
    }

    fun toggleTask(task: JarvisTask) {
        viewModelScope.launch {
            val result = repository.setTaskCompleted(task.id, !task.completed)
            result.onFailure { err ->
                _mutationError.value = err.localizedMessage ?: "Could not update task."
            }
        }
    }

    fun deleteTask(taskId: String) {
        viewModelScope.launch {
            val result = repository.deleteTask(taskId)
            result.onFailure { err ->
                _mutationError.value = err.localizedMessage ?: "Could not delete task."
            }
        }
    }

    fun clearMutationError() {
        _mutationError.value = null
    }

    private companion object {
        const val TAG = "TasksViewModel"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
