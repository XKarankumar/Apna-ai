package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.repository.AiEngineRepository
import com.example.data.repository.AppGeniusRepository
import com.example.data.repository.PreferencesRepository
import com.example.pipeline.BuildPipelineOrchestrator
import com.example.security.authStateFlow
import com.example.security.configureAppCheck
import com.example.security.signOut
import com.example.ui.AiActionState
import com.example.ui.AppGeniusViewModel
import com.example.ui.UiState
import com.example.ui.screens.ArtifactsScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.BuildsScreen
import com.example.ui.screens.CreateProjectSheet
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.PlanAndSettingsScreen
import com.example.ui.screens.WorkspaceScreen
import com.example.ui.theme.AppGeniusTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

enum class StudioTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String
) {
    PROJECTS("Projects", Icons.Filled.Code, Icons.Outlined.Code, "nav_projects"),
    BUILDS("Builds", Icons.Filled.Build, Icons.Outlined.Build, "nav_builds"),
    ARTIFACTS("Artifacts", Icons.Filled.Inventory2, Icons.Outlined.Inventory2, "nav_artifacts"),
    PLAN("Plan", Icons.Filled.Tune, Icons.Outlined.Tune, "nav_plan")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure Firebase App Check with launch intent before rendering UI or creating ViewModels
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            AppGeniusTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    AppNavigation()
                }
            }
        }
    }
}

@Composable
fun AppNavigation() {
    val auth = Firebase.auth
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)
    val user = currentUser

    if (user == null) {
        AuthScreen(onAuthSuccess = {})
    } else {
        key(user.uid) {
            AuthenticatedStudioShell(
                currentUserId = user.uid,
                displayName = user.displayName?.takeIf { it.isNotBlank() } ?: "Builder",
                email = user.email.orEmpty()
            )
        }
    }
}

@Composable
private fun AuthenticatedStudioShell(
    currentUserId: String,
    displayName: String,
    email: String
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: AppGeniusViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                AppGeniusViewModel(
                    repository = AppGeniusRepository(db),
                    aiRepository = AiEngineRepository(),
                    orchestrator = BuildPipelineOrchestrator(app),
                    preferencesRepository = PreferencesRepository(app),
                    currentUserId = currentUserId,
                    userEmail = email
                )
            }
        }
    )

    val projectsState by viewModel.projectsState.collectAsStateWithLifecycle()
    val buildsState by viewModel.buildsState.collectAsStateWithLifecycle()
    val quotaSummary by viewModel.quotaSummary.collectAsStateWithLifecycle()
    val planConfig by viewModel.planConfig.collectAsStateWithLifecycle()
    val workerSettings by viewModel.workerSettings.collectAsStateWithLifecycle()
    val workerHealth by viewModel.workerHealthState.collectAsStateWithLifecycle()
    val auditLogs by viewModel.auditLogs.collectAsStateWithLifecycle()
    val selectedProjectId by viewModel.selectedProjectId.collectAsStateWithLifecycle()
    val selectedFilesState by viewModel.selectedProjectFilesState.collectAsStateWithLifecycle()
    val selectedCheckpoints by viewModel.selectedProjectCheckpoints.collectAsStateWithLifecycle()
    val aiGenState by viewModel.aiGenerationState.collectAsStateWithLifecycle()
    val aiRepairState by viewModel.aiRepairState.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()

    var currentTab by rememberSaveable { mutableStateOf(StudioTab.PROJECTS) }
    var showCreateSheet by rememberSaveable { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(statusBanner) {
        val msg = statusBanner
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearBanner()
        }
    }

    val activeProject = remember(projectsState, selectedProjectId) {
        val list = (projectsState as? UiState.Success)?.data.orEmpty()
        list.firstOrNull { it.id == selectedProjectId }
    }

    val latestBuildLogsForSelected = remember(buildsState, selectedProjectId) {
        val builds = (buildsState as? UiState.Success)?.data.orEmpty()
        builds.firstOrNull { it.projectId == selectedProjectId }?.logs.orEmpty()
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 700.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useRail && activeProject == null) {
                    NavigationBar {
                        StudioTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag(tab.tag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail && activeProject == null) {
                    NavigationRail(modifier = Modifier.fillMaxHeight()) {
                        StudioTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag(tab.tag)
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    val contentModifier = Modifier
                        .widthIn(max = 900.dp)
                        .fillMaxSize()

                    if (activeProject != null && currentTab == StudioTab.PROJECTS) {
                        key(activeProject.id) {
                            WorkspaceScreen(
                                project = activeProject,
                                filesState = selectedFilesState,
                                checkpoints = selectedCheckpoints,
                                quotaSummary = quotaSummary,
                                aiRepairState = aiRepairState,
                                latestBuildLogs = latestBuildLogsForSelected,
                                onBack = { viewModel.selectProject(null) },
                                onSaveFile = { fileId, path, lang, content, onResult ->
                                    viewModel.saveFile(activeProject.id, fileId, path, lang, content, onResult)
                                },
                                onDeleteFile = { fileId, path ->
                                    viewModel.deleteFile(activeProject.id, fileId, path)
                                },
                                onCreateCheckpoint = { label, files ->
                                    viewModel.createManualCheckpoint(activeProject.id, label, files)
                                },
                                onRollbackCheckpoint = { cp, files ->
                                    viewModel.rollbackCheckpoint(activeProject.id, cp, files)
                                },
                                onDiagnoseWithAi = { files, logs, question ->
                                    viewModel.runAiErrorDiagnosis(activeProject, files, logs, question)
                                },
                                onApplyAiPatches = { files, diagnosis ->
                                    viewModel.applyAiPatches(activeProject.id, files, diagnosis)
                                },
                                onResetAiRepair = { viewModel.resetAiRepairState() },
                                onTriggerBuild = { target, files ->
                                    viewModel.triggerBuild(activeProject, target, files)
                                    viewModel.selectProject(null)
                                    currentTab = StudioTab.BUILDS
                                },
                                modifier = contentModifier
                            )
                        }
                    } else {
                        when (currentTab) {
                            StudioTab.PROJECTS -> DashboardScreen(
                                displayName = displayName,
                                quotaSummary = quotaSummary,
                                projectsState = projectsState,
                                onOpenProject = { project ->
                                    viewModel.selectProject(project.id)
                                },
                                onDeleteProject = { project ->
                                    viewModel.deleteProject(project.id) {}
                                },
                                onCreateNewClicked = {
                                    viewModel.resetAiGenerationState()
                                    showCreateSheet = true
                                },
                                modifier = contentModifier
                            )

                            StudioTab.BUILDS -> {
                                val existingProjectIds = remember(projectsState) {
                                    (projectsState as? UiState.Success)?.data?.map { it.id }?.toSet().orEmpty()
                                }
                                BuildsScreen(
                                    buildsState = buildsState,
                                    existingProjectIds = existingProjectIds,
                                    onCancelBuild = { job -> viewModel.cancelBuild(job) },
                                    onOpenProjectForFix = { projectId ->
                                        viewModel.selectProject(projectId)
                                        currentTab = StudioTab.PROJECTS
                                    },
                                    onViewArtifacts = { currentTab = StudioTab.ARTIFACTS },
                                    modifier = contentModifier
                                )
                            }

                            StudioTab.ARTIFACTS -> ArtifactsScreen(
                                buildsState = buildsState,
                                onExportArtifact = { job -> viewModel.shareArtifact(context, job) },
                                modifier = contentModifier
                            )

                            StudioTab.PLAN -> PlanAndSettingsScreen(
                                displayName = displayName,
                                email = email,
                                quotaSummary = quotaSummary,
                                planConfig = planConfig,
                                workerSettings = workerSettings,
                                workerHealthMessage = workerHealth,
                                auditLogs = auditLogs,
                                isAdmin = viewModel.isAdminUser,
                                onSaveWorkerSettings = { url, token -> viewModel.saveWorkerSettings(url, token) },
                                onTestWorkerConnection = { viewModel.testWorkerConnection() },
                                onSaveAdminConfig = { cfg -> viewModel.updateAdminQuotas(cfg) },
                                onSignOut = {
                                    signOut(credentialManager = credentialManager, scope = scope)
                                },
                                modifier = contentModifier
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCreateSheet) {
        CreateProjectSheet(
            quotaSummary = quotaSummary,
            aiState = aiGenState,
            onDismiss = {
                if (aiGenState !is AiActionState.Loading) {
                    showCreateSheet = false
                }
            },
            onGenerateWithAi = { prompt, fw ->
                viewModel.generateProjectWithAi(prompt, fw) {
                    showCreateSheet = false
                    currentTab = StudioTab.PROJECTS
                }
            },
            onCreateStarter = { name, fw ->
                viewModel.createStarterTemplate(name, fw) {
                    showCreateSheet = false
                    currentTab = StudioTab.PROJECTS
                }
            }
        )
    }
}
