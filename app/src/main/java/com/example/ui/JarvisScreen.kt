package com.example.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.R
import com.example.ai.safeAuthOrNull
import com.example.ai.safeFirestoreOrNull
import com.example.data.LanguageCatalog
import com.example.data.TaskRepository
import com.example.overlay.JarvisOverlayService
import com.example.ui.components.ArcReactorOrb
import com.example.ui.components.LanguageSheet
import com.example.ui.components.ReactorMode
import com.example.ui.components.SettingsModal
import com.example.ui.components.TasksSignInGate
import com.example.ui.components.TasksWorkspace
import com.example.ui.theme.ArcCobalt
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
import com.google.firebase.auth.FirebaseAuth
import java.util.Locale

enum class HudTab {
    CORE,
    TASKS,
}

@Composable
fun JarvisScreen(
    viewModel: JarvisViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val keyboardController = LocalSoftwareKeyboardController.current

    val firebaseAuth = remember { safeAuthOrNull() }
    var currentUser by remember { mutableStateOf(firebaseAuth?.currentUser) }
    DisposableEffect(firebaseAuth) {
        if (firebaseAuth == null) {
            onDispose {}
        } else {
            val listener = FirebaseAuth.AuthStateListener { auth -> currentUser = auth.currentUser }
            firebaseAuth.addAuthStateListener(listener)
            onDispose { firebaseAuth.removeAuthStateListener(listener) }
        }
    }

    // Scoped TasksViewModel only created when signed in
    val signedInUser = currentUser
    val tasksViewModel: TasksViewModel? = if (signedInUser != null) {
        val uid = signedInUser.uid
        key(uid) {
            val vm: TasksViewModel = viewModel(
                key = uid,
                factory = viewModelFactory {
                    initializer {
                        val app = checkNotNull(this[APPLICATION_KEY])
                        val dbId = app.getString(R.string.firestore_database_id)
                        val db = safeFirestoreOrNull(dbId)
                        TasksViewModel(TaskRepository(db, firebaseAuth), uid)
                    }
                },
            )
            val tasksState by vm.tasksState.collectAsStateWithLifecycle()
            LaunchedEffect(tasksState) {
                if (tasksState is TasksUiState.Success) {
                    viewModel.updateCachedTasks((tasksState as TasksUiState.Success).tasks)
                }
            }
            vm
        }
    } else {
        LaunchedEffect(Unit) { viewModel.updateCachedTasks(emptyList()) }
        null
    }

    var selectedTab by rememberSaveable { mutableStateOf(HudTab.CORE) }
    var textInput by rememberSaveable { mutableStateOf("") }
    var showFullTranscript by rememberSaveable { mutableStateOf(false) }

    val startOverlayService: () -> Unit = {
        val intent = Intent(context, JarvisOverlayService::class.java)
        ContextCompat.startForegroundService(context, intent)
    }

    val overlayPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        if (Settings.canDrawOverlays(context)) {
            startOverlayService()
        }
    }

    val micForOverlayLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        val micGranted = grants[Manifest.permission.RECORD_AUDIO] == true
        if (micGranted) {
            if (Settings.canDrawOverlays(context)) {
                startOverlayService()
            } else {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}"),
                )
                overlayPermissionLauncher.launch(intent)
            }
        } else {
            viewModel.onPermissionDenied()
        }
    }

    val toggleFloatingOverlay: () -> Unit = {
        if (state.isOverlayActive) {
            context.stopService(Intent(context, JarvisOverlayService::class.java))
        } else {
            val micGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
            val notifGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }

            if (!micGranted || !notifGranted) {
                val perms = buildList {
                    add(Manifest.permission.RECORD_AUDIO)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        add(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }.toTypedArray()
                micForOverlayLauncher.launch(perms)
            } else if (!Settings.canDrawOverlays(context)) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}"),
                )
                overlayPermissionLauncher.launch(intent)
            } else {
                startOverlayService()
            }
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            viewModel.startVoiceInput()
        } else {
            viewModel.onPermissionDenied()
        }
    }

    val handleOrbTap: () -> Unit = {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        val hasMicPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED

        if (hasMicPermission) {
            viewModel.onOrbTappedWithPermission()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val sendTextCommand: () -> Unit = {
        if (textInput.isNotBlank()) {
            val payload = textInput
            textInput = ""
            keyboardController?.hide()
            viewModel.submitQuery(payload)
        }
    }

    val selectedLang = remember(state.settings.selectedLanguageCode) {
        LanguageCatalog.findByCode(state.settings.selectedLanguageCode)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(HudVoid)
            .drawBehind {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            ArcCobalt.copy(alpha = 0.20f),
                            HudDeepSpace.copy(alpha = 0.72f),
                            HudVoid,
                        ),
                        center = Offset(size.width * 0.5f, size.height * 0.36f),
                        radius = size.maxDimension * 0.70f,
                    )
                )
                val hudCenter = Offset(size.width * 0.5f, size.height * 0.38f)
                val baseR = size.minDimension * 0.32f
                listOf(1.1f, 1.45f, 1.85f).forEachIndexed { idx, mult ->
                    drawCircle(
                        color = ArcCyan.copy(alpha = 0.06f - idx * 0.012f),
                        radius = baseR * mult,
                        center = hudCenter,
                        style = Stroke(width = 1.dp.toPx()),
                    )
                }
            },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
        ) {
            HudTopBar(
                reactorMode = state.reactorMode,
                isMuted = state.settings.isMuted,
                isOverlayActive = state.isOverlayActive,
                languageBadge = selectedLang.code.uppercase(Locale.ROOT),
                showFullTranscript = showFullTranscript,
                onOpenLanguagePicker = viewModel::openLanguageSheet,
                onToggleOverlay = toggleFloatingOverlay,
                onToggleTranscript = { showFullTranscript = !showFullTranscript },
                onToggleMute = viewModel::toggleMute,
                onOpenSettings = viewModel::openSettings,
            )

            HudNavigationTabs(
                selectedTab = selectedTab,
                onSelectTab = { selectedTab = it },
            )

            when (selectedTab) {
                HudTab.CORE -> {
                    BoxWithConstraints(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    ) {
                        val availableWidth = maxWidth
                        val availableHeight = maxHeight
                        val isWideLayout = availableWidth >= 700.dp

                        if (isWideLayout) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 24.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(24.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    val orbSize = minOf(availableWidth * 0.40f, availableHeight * 0.65f)
                                        .coerceIn(170.dp, 310.dp)
                                    ArcReactorOrb(
                                        mode = state.reactorMode,
                                        rmsLevel = state.rmsLevel,
                                        contentDescriptionText = stringResource(R.string.arc_reactor_cd),
                                        onClick = handleOrbTap,
                                        modifier = Modifier.size(orbSize),
                                    )
                                    Spacer(modifier = Modifier.height(14.dp))
                                    OrbStatusCaption(mode = state.reactorMode)
                                }

                                Column(
                                    modifier = Modifier
                                        .weight(1.15f)
                                        .fillMaxHeight(),
                                    verticalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    LiveSubtitleAndTranscriptArea(
                                        state = state,
                                        showFullTranscript = showFullTranscript,
                                        onSpeakReply = { viewModel.speakCurrentOrText(state.liveJarvisSubtitle) },
                                        onDismissError = viewModel::dismissError,
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxWidth(),
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    QuickTacticalActionsRow(
                                        isOverlayActive = state.isOverlayActive,
                                        onToggleOverlay = toggleFloatingOverlay,
                                        onOpenLanguages = viewModel::openLanguageSheet,
                                        onOpenTasks = { selectedTab = HudTab.TASKS },
                                        onBriefMe = { viewModel.submitQuery("Give me a quick tactical briefing on my tasks.") },
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    CommandInputBar(
                                        value = textInput,
                                        onValueChange = { textInput = it },
                                        onSend = sendTextCommand,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .navigationBarsPadding()
                                            .imePadding(),
                                    )
                                }
                            }
                        } else {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .widthIn(max = 600.dp)
                                    .align(Alignment.Center)
                                    .padding(horizontal = 16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                val compactOrbSize = (availableHeight * 0.35f).coerceIn(144.dp, 224.dp)
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 4.dp, bottom = 8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    ArcReactorOrb(
                                        mode = state.reactorMode,
                                        rmsLevel = state.rmsLevel,
                                        contentDescriptionText = stringResource(R.string.arc_reactor_cd),
                                        onClick = handleOrbTap,
                                        modifier = Modifier.size(compactOrbSize),
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    OrbStatusCaption(mode = state.reactorMode)
                                }

                                LiveSubtitleAndTranscriptArea(
                                    state = state,
                                    showFullTranscript = showFullTranscript,
                                    onSpeakReply = { viewModel.speakCurrentOrText(state.liveJarvisSubtitle) },
                                    onDismissError = viewModel::dismissError,
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth(),
                                )

                                Spacer(modifier = Modifier.height(8.dp))

                                QuickTacticalActionsRow(
                                    isOverlayActive = state.isOverlayActive,
                                    onToggleOverlay = toggleFloatingOverlay,
                                    onOpenLanguages = viewModel::openLanguageSheet,
                                    onOpenTasks = { selectedTab = HudTab.TASKS },
                                    onBriefMe = { viewModel.submitQuery("Give me a quick tactical briefing on my tasks.") },
                                )

                                Spacer(modifier = Modifier.height(8.dp))

                                CommandInputBar(
                                    value = textInput,
                                    onValueChange = { textInput = it },
                                    onSend = sendTextCommand,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .navigationBarsPadding()
                                        .imePadding()
                                        .padding(bottom = 10.dp),
                                )
                            }
                        }
                    }
                }

                HudTab.TASKS -> {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .navigationBarsPadding(),
                    ) {
                        if (signedInUser == null || tasksViewModel == null) {
                            TasksSignInGate(
                                onAuthSuccess = { currentUser = safeAuthOrNull()?.currentUser },
                            )
                        } else {
                            TasksWorkspace(
                                user = signedInUser,
                                tasksViewModel = tasksViewModel,
                                onAskJarvisToBrief = { tasks ->
                                    selectedTab = HudTab.CORE
                                    val openCount = tasks.count { !it.completed }
                                    viewModel.submitQuery(
                                        "Summarize my $openCount remaining tasks concisely and motivate me."
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    if (state.isSettingsOpen) {
        SettingsModal(
            settings = state.settings,
            availableVoices = state.availableVoices,
            ttsReady = state.ttsReady,
            ttsStatus = state.ttsStatus,
            activeModelName = state.activeModelName,
            onToggleMute = viewModel::toggleMute,
            onPitchChange = viewModel::updatePitch,
            onSpeechRateChange = viewModel::updateSpeechRate,
            onSelectVoice = viewModel::selectVoice,
            onHonorificChange = viewModel::updateHonorific,
            onOpenLanguagePicker = viewModel::openLanguageSheet,
            onTestVoice = viewModel::testVoiceSynthesis,
            onClearHistory = viewModel::clearHistory,
            onDismiss = viewModel::closeSettings,
        )
    }

    if (state.isLanguageSheetOpen) {
        LanguageSheet(
            selectedCode = state.settings.selectedLanguageCode,
            onSelectLanguage = { lang -> viewModel.selectLanguage(lang.code) },
            onDismiss = viewModel::closeLanguageSheet,
        )
    }
}

@Composable
private fun HudTopBar(
    reactorMode: ReactorMode,
    isMuted: Boolean,
    isOverlayActive: Boolean,
    languageBadge: String,
    showFullTranscript: Boolean,
    onOpenLanguagePicker: () -> Unit,
    onToggleOverlay: () -> Unit,
    onToggleTranscript: () -> Unit,
    onToggleMute: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineSmall,
                    color = ArcCyanBright,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                StatusTelemetryPill(mode = reactorMode)
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.hud_subtitle),
                    style = MaterialTheme.typography.labelSmall,
                    color = HudTextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Surface(
                    color = HudPanelElevated,
                    shape = RoundedCornerShape(4.dp),
                    border = BorderStroke(1.dp, ArcCyanDim),
                    modifier = Modifier
                        .clickable(onClick = onOpenLanguagePicker)
                        .testTag("language_pill_button"),
                ) {
                    Text(
                        text = languageBadge,
                        style = MaterialTheme.typography.labelSmall,
                        color = ArcCyanBright,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = onToggleOverlay,
                modifier = Modifier.testTag("overlay_toggle_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Layers,
                    contentDescription = if (isOverlayActive) "Stop floating HUD" else "Launch floating HUD",
                    tint = if (isOverlayActive) HudNominalGreen else HudTextSecondary,
                    modifier = Modifier.size(21.dp),
                )
            }

            IconButton(
                onClick = onToggleTranscript,
                modifier = Modifier.testTag("transcript_toggle_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.History,
                    contentDescription = "Toggle conversation log",
                    tint = if (showFullTranscript) ArcCyanBright else HudTextSecondary,
                    modifier = Modifier.size(21.dp),
                )
            }

            IconButton(
                onClick = onToggleMute,
                modifier = Modifier.testTag("mute_toggle_button"),
            ) {
                Icon(
                    imageVector = if (isMuted) {
                        Icons.AutoMirrored.Rounded.VolumeOff
                    } else {
                        Icons.AutoMirrored.Rounded.VolumeUp
                    },
                    contentDescription = if (isMuted) {
                        stringResource(R.string.unmute_voice_cd)
                    } else {
                        stringResource(R.string.mute_voice_cd)
                    },
                    tint = if (isMuted) HudAmber else ArcCyan,
                    modifier = Modifier.size(21.dp),
                )
            }

            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier.testTag("settings_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = stringResource(R.string.settings_cd),
                    tint = HudTextPrimary,
                    modifier = Modifier.size(21.dp),
                )
            }
        }
    }
}

@Composable
private fun HudNavigationTabs(
    selectedTab: HudTab,
    onSelectTab: (HudTab) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        HudTabChip(
            label = "NEURAL CORE",
            icon = Icons.Rounded.AutoAwesome,
            selected = selectedTab == HudTab.CORE,
            onClick = { onSelectTab(HudTab.CORE) },
            modifier = Modifier
                .weight(1f)
                .testTag("tab_core"),
        )
        HudTabChip(
            label = "MISSIONS / TASKS",
            icon = Icons.Rounded.TaskAlt,
            selected = selectedTab == HudTab.TASKS,
            onClick = { onSelectTab(HudTab.TASKS) },
            modifier = Modifier
                .weight(1f)
                .testTag("tab_tasks"),
        )
    }
}

@Composable
private fun HudTabChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = if (selected) ArcCyanDim.copy(alpha = 0.55f) else HudPanel,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, if (selected) ArcCyan else HudBorder),
        modifier = modifier
            .height(48.dp)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) ArcCyanBright else HudTextSecondary,
                modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) ArcCyanBright else HudTextSecondary,
            )
        }
    }
}

@Composable
private fun QuickTacticalActionsRow(
    isOverlayActive: Boolean,
    onToggleOverlay: () -> Unit,
    onOpenLanguages: () -> Unit,
    onOpenTasks: () -> Unit,
    onBriefMe: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AssistChip(
            onClick = onToggleOverlay,
            label = {
                Text(
                    text = if (isOverlayActive) "Floating HUD: ON" else "Floating Mode",
                    style = MaterialTheme.typography.labelSmall,
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = if (isOverlayActive) Icons.Rounded.CheckCircle else Icons.Rounded.Layers,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
            },
            colors = AssistChipDefaults.assistChipColors(
                containerColor = if (isOverlayActive) HudNominalGreen.copy(alpha = 0.16f) else HudPanel,
                labelColor = if (isOverlayActive) HudNominalGreen else ArcCyanBright,
                leadingIconContentColor = if (isOverlayActive) HudNominalGreen else ArcCyanBright,
            ),
            border = BorderStroke(1.dp, if (isOverlayActive) HudNominalGreen else ArcCyanDim),
            modifier = Modifier.testTag("chip_floating_mode"),
        )

        AssistChip(
            onClick = onOpenLanguages,
            label = {
                Text("100+ Languages", style = MaterialTheme.typography.labelSmall)
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Language,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
            },
            colors = AssistChipDefaults.assistChipColors(
                containerColor = HudPanel,
                labelColor = HudTextPrimary,
                leadingIconContentColor = ArcCyan,
            ),
            border = BorderStroke(1.dp, HudBorder),
            modifier = Modifier.testTag("chip_languages"),
        )

        AssistChip(
            onClick = onOpenTasks,
            label = {
                Text("Manage Tasks", style = MaterialTheme.typography.labelSmall)
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.TaskAlt,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
            },
            colors = AssistChipDefaults.assistChipColors(
                containerColor = HudPanel,
                labelColor = HudTextPrimary,
                leadingIconContentColor = ArcCyan,
            ),
            border = BorderStroke(1.dp, HudBorder),
            modifier = Modifier.testTag("chip_tasks"),
        )

        AssistChip(
            onClick = onBriefMe,
            label = {
                Text("Brief Me", style = MaterialTheme.typography.labelSmall)
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
            },
            colors = AssistChipDefaults.assistChipColors(
                containerColor = HudPanel,
                labelColor = HudTextPrimary,
                leadingIconContentColor = HudAmber,
            ),
            border = BorderStroke(1.dp, HudBorder),
            modifier = Modifier.testTag("chip_brief"),
        )
    }
}

@Composable
private fun StatusTelemetryPill(mode: ReactorMode) {
    val (labelRes, dotColor) = when (mode) {
        ReactorMode.IDLE -> R.string.status_standby to HudNominalGreen
        ReactorMode.LISTENING -> R.string.status_listening to ArcCyanBright
        ReactorMode.PROCESSING -> R.string.status_processing to HudAmber
        ReactorMode.SPEAKING -> R.string.status_speaking to ArcCyan
        ReactorMode.ERROR -> R.string.status_error to HudAlertRed
    }

    Surface(
        color = HudPanel,
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, dotColor.copy(alpha = 0.45f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .background(dotColor, CircleShape),
            )
            Text(
                text = stringResource(labelRes),
                style = MaterialTheme.typography.labelSmall,
                color = dotColor,
            )
        }
    }
}

@Composable
private fun OrbStatusCaption(mode: ReactorMode) {
    val caption = when (mode) {
        ReactorMode.IDLE -> stringResource(R.string.tap_orb_hint)
        ReactorMode.LISTENING -> stringResource(R.string.tap_orb_listening)
        ReactorMode.PROCESSING -> stringResource(R.string.tap_orb_processing)
        ReactorMode.SPEAKING -> stringResource(R.string.tap_orb_speaking)
        ReactorMode.ERROR -> stringResource(R.string.tap_orb_hint)
    }

    Text(
        text = caption.uppercase(Locale.ROOT),
        style = MaterialTheme.typography.labelMedium,
        color = if (mode == ReactorMode.LISTENING || mode == ReactorMode.SPEAKING) {
            ArcCyanBright
        } else {
            HudTextSecondary
        },
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun LiveSubtitleAndTranscriptArea(
    state: JarvisUiState,
    showFullTranscript: Boolean,
    onSpeakReply: () -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()

    LaunchedEffect(state.transcriptHistory.size, showFullTranscript) {
        if (showFullTranscript && state.transcriptHistory.isNotEmpty()) {
            listState.animateScrollToItem(state.transcriptHistory.lastIndex)
        }
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AnimatedVisibility(
            visible = state.errorMessage != null,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            state.errorMessage?.let { error ->
                Surface(
                    color = HudAlertRed.copy(alpha = 0.14f),
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, HudAlertRed.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("error_banner"),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = HudAlertRed,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodyMedium,
                            color = HudTextPrimary,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = onDismissError) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Dismiss alert",
                                tint = HudTextSecondary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }

        Surface(
            color = HudPanel.copy(alpha = 0.90f),
            shape = MaterialTheme.shapes.large,
            border = BorderStroke(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        ArcCyan.copy(alpha = 0.55f),
                        HudBorder,
                    )
                ),
            ),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .testTag("live_subtitle_card"),
        ) {
            if (showFullTranscript) {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(state.transcriptHistory, key = { it.id }) { turn ->
                        TranscriptBubble(
                            speakerLabel = if (turn.isUser) {
                                state.settings.honorific.uppercase(Locale.ROOT)
                            } else {
                                stringResource(R.string.label_jarvis)
                            },
                            text = turn.text,
                            isUser = turn.isUser,
                        )
                    }
                    if (state.isStreamingReply && state.liveJarvisSubtitle.isNotBlank()) {
                        item(key = "streaming_preview") {
                            TranscriptBubble(
                                speakerLabel = stringResource(R.string.label_jarvis),
                                text = state.liveJarvisSubtitle,
                                isUser = false,
                            )
                        }
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = state.settings.honorific.uppercase(Locale.ROOT),
                            style = MaterialTheme.typography.labelSmall,
                            color = HudTextMuted,
                        )
                        Text(
                            text = state.liveUserSubtitle.ifBlank { "Awaiting voice or text input…" },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (state.liveUserSubtitle.isBlank()) HudTextMuted else HudTextSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("user_subtitle_text"),
                        )
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    Column(
                        modifier = Modifier.weight(1f, fill = false),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .background(ArcCyan, CircleShape),
                                )
                                Text(
                                    text = stringResource(R.string.label_jarvis),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ArcCyan,
                                )
                            }

                            IconButton(
                                onClick = onSpeakReply,
                                modifier = Modifier.testTag("speak_reply_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = "Speak reply aloud",
                                    tint = ArcCyanBright,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }

                        val replyDisplay = when {
                            state.isStreamingReply && state.liveJarvisSubtitle.isBlank() -> "Formulating response…"
                            else -> state.liveJarvisSubtitle
                        }
                        LazyColumn(modifier = Modifier.fillMaxWidth()) {
                            item {
                                Text(
                                    text = replyDisplay,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (state.isStreamingReply && state.liveJarvisSubtitle.isBlank()) {
                                        HudTextSecondary
                                    } else {
                                        HudTextPrimary
                                    },
                                    modifier = Modifier
                                        .padding(end = 8.dp)
                                        .testTag("jarvis_subtitle_text"),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TranscriptBubble(
    speakerLabel: String,
    text: String,
    isUser: Boolean,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = speakerLabel,
            style = MaterialTheme.typography.labelSmall,
            color = if (isUser) HudAmber else ArcCyan,
        )
        Surface(
            color = if (isUser) HudPanelElevated else HudDeepSpace,
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(
                1.dp,
                if (isUser) HudBorder else ArcCyanDim.copy(alpha = 0.7f),
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge,
                color = HudTextPrimary,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun CommandInputBar(
    value: String,
    onValueChange: (String) -> Unit,
    onSend: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = HudPanel,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, HudBorder),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                placeholder = {
                    Text(
                        text = stringResource(R.string.command_input_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = HudTextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = HudTextPrimary),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSend() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent,
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    cursorColor = ArcCyan,
                ),
                modifier = Modifier
                    .weight(1f)
                    .testTag("command_input"),
            )

            Spacer(modifier = Modifier.width(4.dp))

            IconButton(
                onClick = onSend,
                enabled = value.isNotBlank(),
                modifier = Modifier.testTag("send_button"),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Send,
                    contentDescription = stringResource(R.string.send_command_cd),
                    tint = if (value.isNotBlank()) ArcCyanBright else HudTextMuted,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}
