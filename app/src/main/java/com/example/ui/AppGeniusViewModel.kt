package com.example.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.AiDiagnosisResult
import com.example.data.model.AiGeneratedFile
import com.example.data.model.AppProject
import com.example.data.model.AuditLogEntry
import com.example.data.model.BuildJob
import com.example.data.model.BuildStatus
import com.example.data.model.BuildTarget
import com.example.data.model.CheckpointReason
import com.example.data.model.PlanConfig
import com.example.data.model.PlanTier
import com.example.data.model.ProjectCheckpoint
import com.example.data.model.ProjectFile
import com.example.data.model.ProjectFramework
import com.example.data.model.QuotaSummary
import com.example.data.model.UserAccount
import com.example.data.model.WorkerMode
import com.example.data.repository.AiEngineRepository
import com.example.data.repository.AppGeniusRepository
import com.example.data.repository.PreferencesRepository
import com.example.data.repository.WorkerSettings
import com.example.pipeline.BuildOutcome
import com.example.pipeline.BuildPipelineOrchestrator
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

sealed interface AiActionState {
    data object Idle : AiActionState
    data object Loading : AiActionState
    data class DiagnosisReady(val result: AiDiagnosisResult) : AiActionState
    data class SuccessMessage(val message: String) : AiActionState
    data class Error(val message: String) : AiActionState
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class AppGeniusViewModel(
    private val repository: AppGeniusRepository,
    private val aiRepository: AiEngineRepository,
    private val orchestrator: BuildPipelineOrchestrator,
    private val preferencesRepository: PreferencesRepository,
    private val currentUserId: String,
    private val userEmail: String?
) : ViewModel() {

    private val _selectedProjectId = MutableStateFlow<String?>(null)
    val selectedProjectId: StateFlow<String?> = _selectedProjectId.asStateFlow()

    private val _aiGenerationState = MutableStateFlow<AiActionState>(AiActionState.Idle)
    val aiGenerationState: StateFlow<AiActionState> = _aiGenerationState.asStateFlow()

    private val _aiRepairState = MutableStateFlow<AiActionState>(AiActionState.Idle)
    val aiRepairState: StateFlow<AiActionState> = _aiRepairState.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _workerHealthState = MutableStateFlow<String?>(null)
    val workerHealthState: StateFlow<String?> = _workerHealthState.asStateFlow()

    private val activeBuildJobs = mutableMapOf<String, Job>()
    private val queuingBuilds = mutableSetOf<String>()
    private var isCreatingStarter = false

    val isAdminUser: Boolean = userEmail.equals("amkarankumar46@gmail.com", ignoreCase = true)

    init {
        viewModelScope.launch {
            repository.ensureUserAccount(currentUserId)
                .onFailure { err ->
                    _statusBanner.value = "Account sync error: ${err.localizedMessage ?: "Unknown"}"
                }
        }
    }

    val userAccount: StateFlow<UserAccount?> = repository.observeUserAccount(currentUserId)
        .catch { error ->
            if (unwrapFirestoreError(error) == null && error is CancellationException) throw error
            emit(null)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val planConfig: StateFlow<PlanConfig> = repository.observePlanConfig()
        .catch { error ->
            if (unwrapFirestoreError(error) == null && error is CancellationException) throw error
            emit(PlanConfig())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), PlanConfig())

    val quotaSummary: StateFlow<QuotaSummary> = combine(userAccount, planConfig) { account, config ->
        val tier = account?.planTier ?: PlanTier.FREE
        QuotaSummary(
            planTier = tier,
            billingMonth = account?.billingMonth?.ifBlank { repository.currentBillingMonth() }
                ?: repository.currentBillingMonth(),
            apkUsed = account?.apkBuildsUsed ?: 0L,
            apkLimit = if (tier == PlanTier.PREMIUM) config.premiumApkQuota else config.freeApkQuota,
            aabUsed = account?.aabBuildsUsed ?: 0L,
            aabLimit = if (tier == PlanTier.PREMIUM) config.premiumAabQuota else config.freeAabQuota,
            webUsed = account?.webBuildsUsed ?: 0L,
            webLimit = if (tier == PlanTier.PREMIUM) config.premiumWebQuota else config.freeWebQuota,
            aiUsed = account?.aiRequestsUsed ?: 0L,
            aiLimit = if (tier == PlanTier.PREMIUM) config.premiumAiQuota else config.freeAiQuota
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000L),
        QuotaSummary(
            planTier = PlanTier.FREE,
            billingMonth = repository.currentBillingMonth(),
            apkUsed = 0L, apkLimit = 3L,
            aabUsed = 0L, aabLimit = 3L,
            webUsed = 0L, webLimit = 10L,
            aiUsed = 0L, aiLimit = 25L
        )
    )

    val projectsState: StateFlow<UiState<List<AppProject>>> = repository.observeProjects(currentUserId)
        .map<List<AppProject>, UiState<List<AppProject>>> { UiState.Success(it) }
        .catch { error ->
            val fsError = unwrapFirestoreError(error)
            if (fsError == null && error is CancellationException) throw error
            emit(UiState.Error((fsError ?: error).message ?: "Failed to load projects"))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val buildsState: StateFlow<UiState<List<BuildJob>>> = repository.observeBuilds(currentUserId)
        .map<List<BuildJob>, UiState<List<BuildJob>>> { UiState.Success(it) }
        .catch { error ->
            val fsError = unwrapFirestoreError(error)
            if (fsError == null && error is CancellationException) throw error
            emit(UiState.Error((fsError ?: error).message ?: "Failed to load build history"))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val auditLogs: StateFlow<List<AuditLogEntry>> = repository.observeAuditLogs(currentUserId)
        .catch { error ->
            if (unwrapFirestoreError(error) == null && error is CancellationException) throw error
            emit(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val workerSettings: StateFlow<WorkerSettings> = preferencesRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), WorkerSettings())

    val selectedProjectFilesState: StateFlow<UiState<List<ProjectFile>>> = _selectedProjectId
        .flatMapLatest { projectId ->
            if (projectId.isNullOrBlank()) {
                flowOf(UiState.Success(emptyList()))
            } else {
                repository.observeProjectFiles(currentUserId, projectId)
                    .map<List<ProjectFile>, UiState<List<ProjectFile>>> { UiState.Success(it) }
                    .catch { error ->
                        val fsError = unwrapFirestoreError(error)
                        if (fsError == null && error is CancellationException) throw error
                        emit(UiState.Error((fsError ?: error).message ?: "Failed to load project files"))
                    }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val selectedProjectCheckpoints: StateFlow<List<ProjectCheckpoint>> = _selectedProjectId
        .flatMapLatest { projectId ->
            if (projectId.isNullOrBlank()) {
                flowOf(emptyList())
            } else {
                repository.observeCheckpoints(currentUserId, projectId)
                    .catch { error ->
                        if (unwrapFirestoreError(error) == null && error is CancellationException) throw error
                        emit(emptyList())
                    }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    fun selectProject(projectId: String?) {
        _selectedProjectId.value = projectId
        _aiRepairState.value = AiActionState.Idle
    }

    fun clearBanner() {
        _statusBanner.value = null
    }

    fun resetAiGenerationState() {
        _aiGenerationState.value = AiActionState.Idle
    }

    fun resetAiRepairState() {
        _aiRepairState.value = AiActionState.Idle
    }

    fun generateProjectWithAi(
        prompt: String,
        preferredFramework: ProjectFramework?,
        onCreated: (String) -> Unit
    ) {
        if (_aiGenerationState.value is AiActionState.Loading) return
        if (prompt.isBlank()) {
            _aiGenerationState.value = AiActionState.Error("Describe the app you want to build.")
            return
        }
        val quota = quotaSummary.value
        if (quota.aiRemaining <= 0L) {
            _aiGenerationState.value = AiActionState.Error(
                "Monthly AI quota reached (${quota.aiUsed}/${quota.aiLimit}). You can still create starter projects and run builds."
            )
            return
        }

        viewModelScope.launch {
            _aiGenerationState.value = AiActionState.Loading
            val aiResult = aiRepository.generateProject(prompt, preferredFramework)
            aiResult.fold(
                onSuccess = { generated ->
                    val saveResult = repository.createProjectWithFiles(
                        name = generated.name,
                        description = generated.description,
                        prompt = prompt,
                        framework = generated.framework,
                        files = generated.files,
                        incrementAiQuota = true
                    )
                    saveResult.fold(
                        onSuccess = { projectId ->
                            _aiGenerationState.value = AiActionState.SuccessMessage("Generated '${generated.name}'")
                            _selectedProjectId.value = projectId
                            onCreated(projectId)
                        },
                        onFailure = { err ->
                            _aiGenerationState.value = AiActionState.Error(err.localizedMessage ?: "Failed to save project")
                        }
                    )
                },
                onFailure = { err ->
                    _aiGenerationState.value = AiActionState.Error(err.localizedMessage ?: "AI generation failed")
                }
            )
        }
    }

    fun createStarterTemplate(
        name: String,
        framework: ProjectFramework,
        onCreated: (String) -> Unit
    ) {
        if (isCreatingStarter) return
        isCreatingStarter = true
        viewModelScope.launch {
            try {
                val starterFiles = buildStarterFiles(name.ifBlank { "Starter App" }, framework)
                val result = repository.createProjectWithFiles(
                    name = name.trim().ifBlank { "Starter ${framework.shortBadge} App" },
                    description = "Starter ${framework.displayName} workspace ready for editing and building.",
                    prompt = "Starter template (${framework.displayName})",
                    framework = framework,
                    files = starterFiles,
                    incrementAiQuota = false
                )
                result.fold(
                    onSuccess = { projectId ->
                        _selectedProjectId.value = projectId
                        _statusBanner.value = "Created starter project"
                        onCreated(projectId)
                    },
                    onFailure = { err ->
                        _statusBanner.value = err.localizedMessage ?: "Failed to create starter project"
                    }
                )
            } finally {
                isCreatingStarter = false
            }
        }
    }

    fun saveFile(
        projectId: String,
        fileId: String?,
        path: String,
        language: String,
        content: String,
        onResult: (Boolean) -> Unit = {}
    ) {
        viewModelScope.launch {
            repository.saveProjectFile(projectId, fileId, path, language, content)
                .onSuccess {
                    _statusBanner.value = "Saved $path"
                    onResult(true)
                }
                .onFailure { err ->
                    _statusBanner.value = err.localizedMessage ?: "Save failed"
                    onResult(false)
                }
        }
    }

    fun deleteFile(projectId: String, fileId: String, path: String) {
        viewModelScope.launch {
            repository.deleteProjectFile(projectId, fileId)
                .onSuccess { _statusBanner.value = "Deleted $path" }
                .onFailure { err -> _statusBanner.value = err.localizedMessage ?: "Delete failed" }
        }
    }

    fun deleteProject(projectId: String, onDeleted: () -> Unit) {
        viewModelScope.launch {
            repository.deleteProject(projectId)
                .onSuccess {
                    if (_selectedProjectId.value == projectId) _selectedProjectId.value = null
                    _statusBanner.value = "Project deleted"
                    onDeleted()
                }
                .onFailure { err -> _statusBanner.value = err.localizedMessage ?: "Failed to delete project" }
        }
    }

    fun createManualCheckpoint(projectId: String, label: String, files: List<ProjectFile>) {
        viewModelScope.launch {
            repository.createCheckpoint(
                projectId = projectId,
                label = label.ifBlank { "Manual Checkpoint" },
                reason = CheckpointReason.MANUAL,
                files = files
            ).onSuccess {
                _statusBanner.value = "Checkpoint saved"
            }.onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "Checkpoint failed"
            }
        }
    }

    fun rollbackCheckpoint(projectId: String, checkpoint: ProjectCheckpoint, currentFiles: List<ProjectFile>) {
        viewModelScope.launch {
            repository.rollbackToCheckpoint(projectId, checkpoint, currentFiles)
                .onSuccess { _statusBanner.value = "Rolled back to '${checkpoint.label}'" }
                .onFailure { err -> _statusBanner.value = err.localizedMessage ?: "Rollback failed" }
        }
    }

    fun runAiErrorDiagnosis(
        project: AppProject,
        files: List<ProjectFile>,
        buildLogs: String,
        question: String
    ) {
        if (_aiRepairState.value is AiActionState.Loading) return
        val quota = quotaSummary.value
        if (quota.aiRemaining <= 0L) {
            _aiRepairState.value = AiActionState.Error(
                "Monthly AI repair quota reached (${quota.aiUsed}/${quota.aiLimit})."
            )
            return
        }
        viewModelScope.launch {
            _aiRepairState.value = AiActionState.Loading
            val res = aiRepository.diagnoseAndGeneratePatches(
                projectName = project.name,
                framework = project.frameworkType,
                files = files,
                buildLogs = buildLogs,
                userQuestion = question.ifBlank { "Diagnose errors and improve build readiness." }
            )
            res.fold(
                onSuccess = { diagnosis ->
                    _aiRepairState.value = AiActionState.DiagnosisReady(diagnosis)
                },
                onFailure = { err ->
                    _aiRepairState.value = AiActionState.Error(err.localizedMessage ?: "AI diagnosis failed")
                }
            )
        }
    }

    fun applyAiPatches(
        projectId: String,
        currentFiles: List<ProjectFile>,
        diagnosisResult: AiDiagnosisResult
    ) {
        if (_aiRepairState.value is AiActionState.Loading) return
        viewModelScope.launch {
            _aiRepairState.value = AiActionState.Loading
            val patchPairs = diagnosisResult.patches.map { it.path to it.updatedContent }
            repository.applyAiPatchesWithCheckpoint(
                projectId = projectId,
                currentFiles = currentFiles,
                patches = patchPairs,
                diagnosisSummary = diagnosisResult.rootCause
            ).fold(
                onSuccess = {
                    _aiRepairState.value = AiActionState.SuccessMessage(
                        "Checkpoint created & ${patchPairs.size} patch(es) applied."
                    )
                },
                onFailure = { err ->
                    _aiRepairState.value = AiActionState.Error(err.localizedMessage ?: "Failed to apply AI patches")
                }
            )
        }
    }

    fun triggerBuild(project: AppProject, target: BuildTarget, files: List<ProjectFile>) {
        val queueKey = "${project.id}:${target.name}"
        if (!queuingBuilds.add(queueKey)) return

        val currentWorkerSettings = workerSettings.value
        val mode = if (currentWorkerSettings.workerBaseUrl.isNotBlank()) {
            WorkerMode.REMOTE_WORKER
        } else {
            WorkerMode.LOCAL_WEB_BUNDLER
        }

        viewModelScope.launch {
            val createResult = try {
                repository.createBuildJobWithQuotaCheck(project, target, mode)
            } finally {
                queuingBuilds.remove(queueKey)
            }
            createResult.fold(
                onSuccess = { job ->
                    _statusBanner.value = "Started ${target.label} build"
                    val buildJobCoroutine = viewModelScope.launch {
                        try {
                            val outcome = orchestrator.executeBuild(
                                buildJob = job,
                                files = files,
                                workerSettings = currentWorkerSettings,
                                onStatusUpdate = { status, activeMode, logs ->
                                    repository.updateBuildProgress(
                                        buildId = job.id,
                                        projectId = job.projectId,
                                        status = status,
                                        workerMode = activeMode,
                                        logs = logs
                                    )
                                }
                            )
                            repository.finalizeBuildOutcome(job, outcome)
                            if (outcome.finalStatus == BuildStatus.COMPLETED) {
                                _statusBanner.value = "${target.label} completed & verified!"
                            } else {
                                _statusBanner.value = "${target.label} failed (quota not deducted)"
                            }
                        } catch (_: CancellationException) {
                            repository.finalizeBuildOutcome(
                                job,
                                BuildOutcome(
                                    finalStatus = BuildStatus.CANCELLED,
                                    workerMode = mode,
                                    logs = "${job.logs}\n[CANCELLED] Build cancelled by user. Quota not deducted.",
                                    errorSummary = "Cancelled by user"
                                )
                            )
                            _statusBanner.value = "Build cancelled (quota preserved)"
                        } finally {
                            activeBuildJobs.remove(job.id)
                        }
                    }
                    activeBuildJobs[job.id] = buildJobCoroutine
                },
                onFailure = { err ->
                    _statusBanner.value = err.localizedMessage ?: "Could not start build"
                }
            )
        }
    }

    fun cancelBuild(job: BuildJob) {
        val running = activeBuildJobs[job.id]
        if (running != null && running.isActive) {
            running.cancel()
            _statusBanner.value = "Cancelling build (quota preserved)..."
        } else {
            viewModelScope.launch {
                repository.finalizeBuildOutcome(
                    job,
                    BuildOutcome(
                        finalStatus = BuildStatus.CANCELLED,
                        workerMode = job.workerModeType,
                        logs = "${job.logs}\n[CANCELLED] Build cancelled by user. Quota not deducted.",
                        errorSummary = "Cancelled by user"
                    )
                )
                _statusBanner.value = "Build cancelled (quota preserved)"
            }
        }
    }

    fun saveWorkerSettings(baseUrl: String, authToken: String) {
        viewModelScope.launch {
            preferencesRepository.saveWorkerSettings(baseUrl, authToken)
            _statusBanner.value = "Worker settings saved"
        }
    }

    fun testWorkerConnection() {
        viewModelScope.launch {
            _workerHealthState.value = "Checking worker health..."
            orchestrator.checkWorkerHealth(workerSettings.value).fold(
                onSuccess = { msg -> _workerHealthState.value = msg },
                onFailure = { err -> _workerHealthState.value = "Connection failed: ${err.localizedMessage}" }
            )
        }
    }

    fun updateAdminQuotas(config: PlanConfig) {
        viewModelScope.launch {
            repository.updatePlanConfig(config)
                .onSuccess { _statusBanner.value = "Plan quotas updated in Firestore" }
                .onFailure { err -> _statusBanner.value = err.localizedMessage ?: "Quota update failed" }
        }
    }

    fun shareArtifact(context: Context, job: BuildJob) {
        val path = job.artifactLocalPath
        if (path.isNotBlank() && File(path).exists()) {
            try {
                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    File(path)
                )
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = if (job.targetType == BuildTarget.WEB) "application/zip" else "application/octet-stream"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, "${job.projectName} (${job.targetType.label})")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(sendIntent, "Export ${job.artifactName}"))
                return
            } catch (e: Exception) {
                _statusBanner.value = "Could not export artifact: ${e.localizedMessage}"
                return
            }
        }
        if (job.artifactDownloadUrl.isNotBlank()) {
            try {
                val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse(job.artifactDownloadUrl))
                context.startActivity(viewIntent)
                return
            } catch (e: Exception) {
                _statusBanner.value = "Could not open download URL: ${e.localizedMessage}"
                return
            }
        }
        _statusBanner.value = "Artifact file not found on device."
    }

    private fun unwrapFirestoreError(error: Throwable): FirebaseFirestoreException? =
        generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()

    private fun buildStarterFiles(name: String, framework: ProjectFramework): List<AiGeneratedFile> {
        return when (framework) {
            ProjectFramework.HTML_CSS_JS, ProjectFramework.UNSUPPORTED -> listOf(
                AiGeneratedFile(
                    path = "index.html",
                    language = "html",
                    content = """<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>$name</title>
  <link rel="stylesheet" href="styles.css" />
</head>
<body>
  <main class="shell">
    <span class="badge">AppGenius Web Build</span>
    <h1>$name</h1>
    <p>Built with AppGenius AI. Edit HTML, CSS, and JavaScript right on device.</p>
    <button id="counterBtn">Clicked 0 times</button>
  </main>
  <script src="app.js"></script>
</body>
</html>"""
                ),
                AiGeneratedFile(
                    path = "styles.css",
                    language = "css",
                    content = """body { margin: 0; font-family: system-ui, sans-serif; background: #0b0f17; color: #f1f5f9; display: grid; place-items: center; min-height: 100vh; }
.shell { max-width: 420px; padding: 28px; border-radius: 20px; background: #121824; border: 1px solid #2d3b55; text-align: center; }
.badge { display: inline-block; padding: 4px 12px; border-radius: 999px; background: #0c3b47; color: #22d3ee; font-size: 12px; font-weight: 600; }
button { margin-top: 16px; padding: 12px 20px; border: 0; border-radius: 12px; background: #22d3ee; color: #00252c; font-weight: 700; cursor: pointer; }"""
                ),
                AiGeneratedFile(
                    path = "app.js",
                    language = "javascript",
                    content = """let count = 0;
const btn = document.getElementById('counterBtn');
btn.addEventListener('click', () => {
  count += 1;
  btn.textContent = `Clicked ${'$'}{count} times`;
});"""
                )
            )

            ProjectFramework.ANDROID_GRADLE -> listOf(
                AiGeneratedFile(
                    path = "settings.gradle.kts",
                    language = "kotlin",
                    content = """rootProject.name = "$name"
include(":app")"""
                ),
                AiGeneratedFile(
                    path = "app/build.gradle.kts",
                    language = "kotlin",
                    content = """plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.appgenius.generated"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.appgenius.generated"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }
}"""
                ),
                AiGeneratedFile(
                    path = "app/src/main/AndroidManifest.xml",
                    language = "xml",
                    content = """<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <application android:label="$name">
        <activity android:name=".MainActivity" android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
    </application>
</manifest>"""
                ),
                AiGeneratedFile(
                    path = "app/src/main/java/com/appgenius/generated/MainActivity.kt",
                    language = "kotlin",
                    content = """package com.appgenius.generated

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.Text

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { Text("$name") }
    }
}"""
                )
            )

            ProjectFramework.FLUTTER -> listOf(
                AiGeneratedFile(
                    path = "pubspec.yaml",
                    language = "yaml",
                    content = """name: appgenius_starter
description: $name
version: 1.0.0+1
environment:
  sdk: ">=3.3.0 <4.0.0"
dependencies:
  flutter:
    sdk: flutter"""
                ),
                AiGeneratedFile(
                    path = "lib/main.dart",
                    language = "dart",
                    content = """import 'package:flutter/material.dart';

void main() => runApp(const MaterialApp(home: Scaffold(body: Center(child: Text('$name')))));"""
                )
            )

            ProjectFramework.REACT -> listOf(
                AiGeneratedFile(
                    path = "package.json",
                    language = "json",
                    content = """{
  "name": "appgenius-react-starter",
  "private": true,
  "version": "1.0.0",
  "scripts": { "build": "vite build" },
  "dependencies": { "react": "^18.3.1", "react-dom": "^18.3.1" }
}"""
                ),
                AiGeneratedFile(
                    path = "index.html",
                    language = "html",
                    content = """<!doctype html><html><body><div id="root"></div><script type="module" src="/src/main.jsx"></script></body></html>"""
                ),
                AiGeneratedFile(
                    path = "src/App.jsx",
                    language = "javascript",
                    content = """export default function App() { return <main><h1>$name</h1></main>; }"""
                )
            )
        }
    }
}
