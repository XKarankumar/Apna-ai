package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.AiDiagnosisResult
import com.example.data.model.AppProject
import com.example.data.model.BuildTarget
import com.example.data.model.ProjectCheckpoint
import com.example.data.model.ProjectFile
import com.example.data.model.QuotaSummary
import com.example.pipeline.ProjectAdapterEngine
import com.example.ui.AiActionState
import com.example.ui.UiState
import com.example.ui.components.FrameworkBadge
import com.example.ui.theme.CoralError
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StudioOutline

private sealed interface PendingNavigationAction {
    data object BackToDashboard : PendingNavigationAction
    data class SwitchFile(val file: ProjectFile) : PendingNavigationAction
}

@Composable
fun WorkspaceScreen(
    project: AppProject,
    filesState: UiState<List<ProjectFile>>,
    checkpoints: List<ProjectCheckpoint>,
    quotaSummary: QuotaSummary,
    aiRepairState: AiActionState,
    latestBuildLogs: String,
    onBack: () -> Unit,
    onSaveFile: (fileId: String?, path: String, language: String, content: String, onResult: (Boolean) -> Unit) -> Unit,
    onDeleteFile: (fileId: String, path: String) -> Unit,
    onCreateCheckpoint: (label: String, files: List<ProjectFile>) -> Unit,
    onRollbackCheckpoint: (ProjectCheckpoint, List<ProjectFile>) -> Unit,
    onDiagnoseWithAi: (List<ProjectFile>, String, String) -> Unit,
    onApplyAiPatches: (List<ProjectFile>, AiDiagnosisResult) -> Unit,
    onResetAiRepair: () -> Unit,
    onTriggerBuild: (BuildTarget, List<ProjectFile>) -> Unit,
    modifier: Modifier = Modifier
) {
    val files = (filesState as? UiState.Success)?.data.orEmpty()
    var activeFileId by remember(project.id) { mutableStateOf<String?>(null) }
    var pendingNewFilePath by remember(project.id) { mutableStateOf<String?>(null) }
    var editorContent by remember(project.id) { mutableStateOf("") }
    var hasUnsavedChanges by remember(project.id) { mutableStateOf(false) }
    var isSaving by remember(project.id) { mutableStateOf(false) }

    var pendingNavAction by remember(project.id) { mutableStateOf<PendingNavigationAction?>(null) }
    var filePendingDelete by remember(project.id) { mutableStateOf<ProjectFile?>(null) }

    var showAddFileDialog by remember(project.id) { mutableStateOf(false) }
    var showBuildSheet by remember(project.id) { mutableStateOf(false) }
    var showCheckpointsSheet by remember(project.id) { mutableStateOf(false) }
    var showAiRepairSheet by remember(project.id) { mutableStateOf(false) }

    val activeFile = files.firstOrNull { it.id == activeFileId } ?: files.firstOrNull()

    fun effectiveFiles(): List<ProjectFile> {
        val current = activeFile
        return if (current != null && hasUnsavedChanges) {
            files.map { if (it.id == current.id) it.copy(content = editorContent) else it }
        } else {
            files
        }
    }

    fun requestBack() {
        if (hasUnsavedChanges) {
            pendingNavAction = PendingNavigationAction.BackToDashboard
        } else {
            onBack()
        }
    }

    BackHandler { requestBack() }

    LaunchedEffect(files) {
        val targetPath = pendingNewFilePath
        if (targetPath != null) {
            val created = files.firstOrNull { it.path == targetPath }
            if (created != null) {
                activeFileId = created.id
                editorContent = created.content
                hasUnsavedChanges = false
                pendingNewFilePath = null
            }
        }
    }

    LaunchedEffect(activeFile?.id, activeFile?.content) {
        if (activeFile != null && !hasUnsavedChanges) {
            activeFileId = activeFile.id
            editorContent = activeFile.content
        }
    }

    val detectedFramework = remember(files) {
        if (files.isEmpty()) project.frameworkType else ProjectAdapterEngine.detectFramework(files)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Top Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = { requestBack() },
                modifier = Modifier
                    .size(48.dp)
                    .testTag("workspace_back_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to Dashboard")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = project.name,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FrameworkBadge(framework = detectedFramework)
                    Text(
                        text = "${files.size} files",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            IconButton(
                onClick = { showCheckpointsSheet = true },
                modifier = Modifier
                    .size(48.dp)
                    .testTag("open_checkpoints_button")
            ) {
                Icon(Icons.Default.History, contentDescription = "Checkpoints & Rollback")
            }
            IconButton(
                onClick = {
                    onResetAiRepair()
                    showAiRepairSheet = true
                },
                modifier = Modifier
                    .size(48.dp)
                    .testTag("open_ai_repair_button")
            ) {
                Icon(Icons.Default.AutoFixHigh, contentDescription = "AI Error Repair", tint = ElectricCyan)
            }
        }

        // Adapter Compatibility Banner
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(1.dp, StudioOutline)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = "Adapter: ${detectedFramework.displayName}",
                    style = MaterialTheme.typography.labelLarge,
                    color = ElectricCyan
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = detectedFramework.limitationSummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // File Explorer Strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                files.forEach { file ->
                    FilterChip(
                        selected = activeFile?.id == file.id,
                        onClick = {
                            if (activeFile?.id != file.id) {
                                if (hasUnsavedChanges) {
                                    pendingNavAction = PendingNavigationAction.SwitchFile(file)
                                } else {
                                    activeFileId = file.id
                                    editorContent = file.content
                                    hasUnsavedChanges = false
                                }
                            }
                        },
                        label = { Text(file.path) }
                    )
                }
            }
            IconButton(
                onClick = { showAddFileDialog = true },
                modifier = Modifier
                    .size(48.dp)
                    .testTag("add_file_button")
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add File")
            }
        }

        // Code Editor
        if (filesState is UiState.Loading) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                CircularProgressIndicator()
            }
        } else if (activeFile != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${activeFile.path}${if (hasUnsavedChanges) " • modified" else ""}",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (hasUnsavedChanges) ElectricCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(
                        onClick = { filePendingDelete = activeFile },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            Icons.Default.DeleteOutline,
                            contentDescription = "Delete File",
                            tint = CoralError
                        )
                    }
                    Button(
                        onClick = {
                            isSaving = true
                            onSaveFile(activeFile.id, activeFile.path, activeFile.language, editorContent) { ok ->
                                isSaving = false
                                if (ok) hasUnsavedChanges = false
                            }
                        },
                        enabled = hasUnsavedChanges && !isSaving,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("save_file_button")
                    ) {
                        Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (isSaving) "Saving..." else "Save")
                    }
                }
            }

            OutlinedTextField(
                value = editorContent,
                onValueChange = {
                    editorContent = it
                    hasUnsavedChanges = it != activeFile.content
                },
                textStyle = TextStyle(
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    color = MaterialTheme.colorScheme.onSurface
                ),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .testTag("code_editor_input")
            )
        } else {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.medium
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("No files in this workspace yet.")
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(onClick = { showAddFileDialog = true }) {
                        Text("Add Source File")
                    }
                }
            }
        }

        // Bottom Build CTA
        Button(
            onClick = { showBuildSheet = true },
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .testTag("open_build_target_sheet")
        ) {
            Icon(Icons.Default.Build, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text("Build Artifact (APK / AAB / Web)")
        }
    }

    if (showAddFileDialog) {
        AddSourceFileDialog(
            existingPaths = files.map { it.path }.toSet(),
            onDismiss = { showAddFileDialog = false },
            onCreateFile = { safePath, lang ->
                pendingNewFilePath = safePath
                onSaveFile(null, safePath, lang, "// Created in AppGenius AI\n") { ok ->
                    if (!ok) pendingNewFilePath = null
                }
                showAddFileDialog = false
            }
        )
    }

    if (showBuildSheet) {
        BuildTargetSheet(
            quotaSummary = quotaSummary,
            onDismiss = { showBuildSheet = false },
            onSelectTarget = { target ->
                val filesForBuild = effectiveFiles()
                val current = activeFile
                if (current != null && hasUnsavedChanges) {
                    onSaveFile(current.id, current.path, current.language, editorContent) { ok ->
                        if (ok) hasUnsavedChanges = false
                    }
                }
                showBuildSheet = false
                onTriggerBuild(target, filesForBuild)
            }
        )
    }

    if (showCheckpointsSheet) {
        CheckpointsSheet(
            checkpoints = checkpoints,
            onDismiss = { showCheckpointsSheet = false },
            onCreateCheckpoint = { label -> onCreateCheckpoint(label, effectiveFiles()) },
            onRollbackCheckpoint = { cp ->
                onRollbackCheckpoint(cp, files)
                hasUnsavedChanges = false
                showCheckpointsSheet = false
            }
        )
    }

    if (showAiRepairSheet) {
        AiRepairSheet(
            files = effectiveFiles(),
            aiRepairState = aiRepairState,
            onDismiss = { showAiRepairSheet = false },
            onDiagnose = { question -> onDiagnoseWithAi(effectiveFiles(), latestBuildLogs, question) },
            onApplyPatches = { res ->
                hasUnsavedChanges = false
                onApplyAiPatches(files, res)
            }
        )
    }

    val pendingAction = pendingNavAction
    if (pendingAction != null) {
        AlertDialog(
            onDismissRequest = { pendingNavAction = null },
            title = { Text("Unsaved Changes") },
            text = { Text("Save edits to '${activeFile?.path.orEmpty()}' before leaving?") },
            confirmButton = {
                Button(
                    onClick = {
                        val current = activeFile
                        if (current != null) {
                            onSaveFile(current.id, current.path, current.language, editorContent) { ok ->
                                if (ok) hasUnsavedChanges = false
                            }
                        }
                        hasUnsavedChanges = false
                        pendingNavAction = null
                        when (pendingAction) {
                            PendingNavigationAction.BackToDashboard -> onBack()
                            is PendingNavigationAction.SwitchFile -> {
                                activeFileId = pendingAction.file.id
                                editorContent = pendingAction.file.content
                            }
                        }
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        hasUnsavedChanges = false
                        pendingNavAction = null
                        when (pendingAction) {
                            PendingNavigationAction.BackToDashboard -> onBack()
                            is PendingNavigationAction.SwitchFile -> {
                                activeFileId = pendingAction.file.id
                                editorContent = pendingAction.file.content
                            }
                        }
                    }
                ) { Text("Discard") }
            }
        )
    }

    val deleteTarget = filePendingDelete
    if (deleteTarget != null) {
        AlertDialog(
            onDismissRequest = { filePendingDelete = null },
            title = { Text("Delete File?") },
            text = { Text("Remove '${deleteTarget.path}' from this project?") },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteFile(deleteTarget.id, deleteTarget.path)
                        if (activeFileId == deleteTarget.id) {
                            activeFileId = null
                            hasUnsavedChanges = false
                        }
                        filePendingDelete = null
                    }
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { filePendingDelete = null }) { Text("Cancel") }
            }
        )
    }
}
