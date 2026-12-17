package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AddTask
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.auth.onGoogleSignInClicked
import com.example.auth.signOutFromGoogle
import com.example.data.JarvisTask
import com.example.data.TaskCategory
import com.example.data.TaskPriority
import com.example.ui.TasksUiState
import com.example.ui.TasksViewModel
import com.example.ui.theme.ArcCyan
import com.example.ui.theme.ArcCyanBright
import com.example.ui.theme.ArcCyanDim
import com.example.ui.theme.HudAlertRed
import com.example.ui.theme.HudAmber
import com.example.ui.theme.HudBorder
import com.example.ui.theme.HudDeepSpace
import com.example.ui.theme.HudNominalGreen
import com.example.ui.theme.HudPanel
import com.example.ui.theme.HudPanelElevated
import com.example.ui.theme.HudTextMuted
import com.example.ui.theme.HudTextPrimary
import com.example.ui.theme.HudTextSecondary
import com.example.ui.theme.HudVoid
import com.google.firebase.auth.FirebaseUser

@Composable
fun TasksSignInGate(
    onAuthSuccess: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    var isLoading by remember { mutableStateOf(false) }
    var authError by remember { mutableStateOf<String?>(null) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            color = HudPanel,
            shape = MaterialTheme.shapes.large,
            border = BorderStroke(1.dp, ArcCyanDim),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shield,
                    contentDescription = null,
                    tint = ArcCyanBright,
                    modifier = Modifier.size(44.dp),
                )
                Text(
                    text = "MISSION CONTROL SYNC",
                    style = MaterialTheme.typography.headlineSmall,
                    color = ArcCyanBright,
                )
                Text(
                    text = "Sign in with Google so J.A.R.V.I.S. can securely save, sync, and manage your tasks across sessions and voice commands.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = HudTextSecondary,
                )

                authError?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodyMedium,
                        color = HudAlertRed,
                    )
                }

                Button(
                    onClick = {
                        authError = null
                        isLoading = true
                        onGoogleSignInClicked(
                            context = context,
                            credentialManager = credentialManager,
                            onAuthSuccess = {
                                isLoading = false
                                onAuthSuccess()
                            },
                            onAuthError = { msg ->
                                isLoading = false
                                authError = msg
                            },
                            scope = scope,
                            onAuthCancelled = { isLoading = false },
                        )
                    },
                    enabled = !isLoading,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ArcCyan,
                        contentColor = HudVoid,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("google_sign_in_button"),
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = HudVoid,
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Text(
                            text = "Sign in with Google",
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TasksWorkspace(
    user: FirebaseUser,
    tasksViewModel: TasksViewModel,
    onAskJarvisToBrief: (List<JarvisTask>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tasksState by tasksViewModel.tasksState.collectAsStateWithLifecycle()
    val mutationError by tasksViewModel.mutationError.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    var newTitle by remember { mutableStateOf("") }
    var selectedPriority by remember { mutableStateOf(TaskPriority.NORMAL) }
    var selectedCategory by remember { mutableStateOf(TaskCategory.GENERAL) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // User Cloud Sync Header
        Surface(
            color = HudPanel,
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(1.dp, HudBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CloudDone,
                        contentDescription = null,
                        tint = HudNominalGreen,
                        modifier = Modifier.size(20.dp),
                    )
                    Column {
                        Text(
                            text = user.displayName ?: "Authorized Operative",
                            style = MaterialTheme.typography.titleMedium,
                            color = HudTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "Cloud Synced · Voice task control active",
                            style = MaterialTheme.typography.labelSmall,
                            color = HudTextSecondary,
                        )
                    }
                }
                IconButton(
                    onClick = {
                        signOutFromGoogle(credentialManager, scope)
                    },
                    modifier = Modifier.testTag("sign_out_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Logout,
                        contentDescription = "Sign out",
                        tint = HudTextSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        // Quick Add Task Form
        Surface(
            color = HudPanel,
            shape = MaterialTheme.shapes.large,
            border = BorderStroke(1.dp, ArcCyanDim),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = newTitle,
                        onValueChange = { newTitle = it },
                        placeholder = { Text("Add mission or task…") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ArcCyan,
                            unfocusedBorderColor = HudBorder,
                            focusedTextColor = HudTextPrimary,
                            unfocusedTextColor = HudTextPrimary,
                            cursorColor = ArcCyan,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("new_task_input"),
                    )
                    Button(
                        onClick = {
                            if (newTitle.isNotBlank()) {
                                tasksViewModel.addTask(
                                    title = newTitle,
                                    priority = selectedPriority,
                                    category = selectedCategory,
                                )
                                newTitle = ""
                            }
                        },
                        enabled = newTitle.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ArcCyan,
                            contentColor = HudVoid,
                        ),
                        modifier = Modifier.testTag("add_task_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AddTask,
                            contentDescription = "Add task",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    TaskPriority.entries.forEach { prio ->
                        FilterChip(
                            selected = selectedPriority == prio,
                            onClick = { selectedPriority = prio },
                            label = {
                                Text(prio.label, style = MaterialTheme.typography.labelSmall)
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ArcCyanDim,
                                selectedLabelColor = ArcCyanBright,
                                containerColor = HudDeepSpace,
                                labelColor = HudTextSecondary,
                            ),
                        )
                    }
                    TaskCategory.entries.forEach { cat ->
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = cat },
                            label = {
                                Text(cat.label, style = MaterialTheme.typography.labelSmall)
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = HudPanelElevated,
                                selectedLabelColor = ArcCyan,
                                containerColor = HudDeepSpace,
                                labelColor = HudTextMuted,
                            ),
                        )
                    }
                }
            }
        }

        mutationError?.let { err ->
            Text(
                text = err,
                style = MaterialTheme.typography.bodyMedium,
                color = HudAlertRed,
            )
        }

        // Task List
        when (val state = tasksState) {
            TasksUiState.Loading -> {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = ArcCyan)
                }
            }

            is TasksUiState.Error -> {
                Surface(
                    color = HudAlertRed.copy(alpha = 0.14f),
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, HudAlertRed.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = state.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = HudTextPrimary,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }

            is TasksUiState.Success -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val pendingCount = state.tasks.count { !it.completed }
                    Text(
                        text = "$pendingCount ACTIVE · ${state.tasks.size} TOTAL",
                        style = MaterialTheme.typography.labelMedium,
                        color = HudTextSecondary,
                    )
                    if (state.tasks.isNotEmpty()) {
                        OutlinedButton(
                            onClick = { onAskJarvisToBrief(state.tasks) },
                            border = BorderStroke(1.dp, ArcCyanDim),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = ArcCyanBright),
                            modifier = Modifier.testTag("brief_tasks_button"),
                        ) {
                            Text("Speak Briefing", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }

                if (state.tasks.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AddTask,
                                contentDescription = null,
                                tint = HudTextMuted,
                                modifier = Modifier.size(40.dp),
                            )
                            Text(
                                text = "No active missions, Sir.",
                                style = MaterialTheme.typography.titleMedium,
                                color = HudTextSecondary,
                            )
                            Text(
                                text = "Add one above or say \"Jarvis, add a task…\"",
                                style = MaterialTheme.typography.bodyMedium,
                                color = HudTextMuted,
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentPadding = PaddingValues(bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(state.tasks, key = { it.id }) { task ->
                            TaskItemCard(
                                task = task,
                                onToggle = { tasksViewModel.toggleTask(task) },
                                onDelete = { tasksViewModel.deleteTask(task.id) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TaskItemCard(
    task: JarvisTask,
    onToggle: () -> Unit,
    onDelete: () -> Unit,
) {
    val prioColor = when (TaskPriority.fromRaw(task.priority)) {
        TaskPriority.CRITICAL -> HudAlertRed
        TaskPriority.HIGH -> HudAmber
        TaskPriority.NORMAL -> ArcCyan
        TaskPriority.LOW -> HudTextSecondary
    }

    Surface(
        color = if (task.completed) HudDeepSpace else HudPanel,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(
            1.dp,
            if (task.completed) HudBorder.copy(alpha = 0.5f) else prioColor.copy(alpha = 0.45f),
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onToggle) {
                Icon(
                    imageVector = if (task.completed) {
                        Icons.Rounded.CheckCircle
                    } else {
                        Icons.Rounded.RadioButtonUnchecked
                    },
                    contentDescription = if (task.completed) "Mark incomplete" else "Mark complete",
                    tint = if (task.completed) HudNominalGreen else prioColor,
                    modifier = Modifier.size(22.dp),
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = task.title,
                    style = MaterialTheme.typography.titleMedium.copy(
                        textDecoration = if (task.completed) TextDecoration.LineThrough else TextDecoration.None
                    ),
                    color = if (task.completed) HudTextMuted else HudTextPrimary,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = task.priority,
                        style = MaterialTheme.typography.labelSmall,
                        color = prioColor,
                    )
                    Text(
                        text = "· ${task.category}",
                        style = MaterialTheme.typography.labelSmall,
                        color = HudTextMuted,
                    )
                }
            }

            Spacer(modifier = Modifier.width(4.dp))

            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Delete task",
                    tint = HudTextMuted,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}
