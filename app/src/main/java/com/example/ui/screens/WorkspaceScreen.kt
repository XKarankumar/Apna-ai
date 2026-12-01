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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.example.ui.theme.CoralErrorContainer
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StudioOutline

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkspaceScreen(
    project: AppProject,
    filesState: UiState<List<ProjectFile>>,
    checkpoints: List<ProjectCheckpoint>,
    quotaSummary: QuotaSummary,
    aiRepairState: AiActionState,
    latestBuildLogs: String,
    onBack: () -> Unit,
    onSaveFile: (fileId: String?, path: String, language: String, content: String) -> Unit,
    onDeleteFile: (fileId: String, path: String) -> Unit,
    onCreateCheckpoint: (label: String, files: List<ProjectFile>) -> Unit,
    onRollbackCheckpoint: (ProjectCheckpoint, List<ProjectFile>) -> Unit,
    onDiagnoseWithAi: (List<ProjectFile>, String, String) -> Unit,
    onApplyAiPatches: (List<ProjectFile>, com.example.data.model.AiDiagnosisResult) -> Unit,
    onResetAiRepair: () -> Unit,
    onTriggerBuild: (BuildTarget, List<ProjectFile>) -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler { onBack() }

    val files = (filesState as? UiState.Success)?.data.orEmpty()
    var activeFileId by remember { mutableStateOf<String?>(null) }
    var editorContent by remember { mutableStateOf("") }
    var hasUnsavedChanges by remember { mutableStateOf(false) }

    var showAddFileDialog by remember { mutableStateOf(false) }
    var showBuildSheet by remember { mutableStateOf(false) }
    var showCheckpointsSheet by remember { mutableStateOf(false) }
    var showAiRepairSheet by remember { mutableStateOf(false) }

    val activeFile = files.firstOrNull { it.id == activeFileId } ?: files.firstOrNull()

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
                onClick = onBack,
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
                            activeFileId = file.id
                            editorContent = file.content
                            hasUnsavedChanges = false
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
                    color = if (hasUnsavedChanges) ElectricCyan else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(
                        onClick = {
                            onDeleteFile(activeFile.id, activeFile.path)
                            hasUnsavedChanges = false
                        },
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
                            onSaveFile(activeFile.id, activeFile.path, activeFile.language, editorContent)
                            hasUnsavedChanges = false
                        },
                        enabled = hasUnsavedChanges,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("save_file_button")
                    ) {
                        Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Save")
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
        var newPath by remember { mutableStateOf("") }
        var newLang by remember { mutableStateOf("html") }
        AlertDialog(
            onDismissRequest = { showAddFileDialog = false },
            title = { Text("Add Source File") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = newPath,
                        onValueChange = { newPath = it },
                        label = { Text("Relative Path (e.g., utils.js)") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = newLang,
                        onValueChange = { newLang = it },
                        label = { Text("Language (html, css, javascript, kotlin, dart)") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newPath.isNotBlank()) {
                            onSaveFile(null, newPath.trim(), newLang.trim().ifEmpty { "text" }, "// Created in AppGenius AI\n")
                            showAddFileDialog = false
                        }
                    }
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showAddFileDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showBuildSheet) {
        ModalBottomSheet(onDismissRequest = { showBuildSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Select Build Target",
                    style = MaterialTheme.typography.headlineSmall
                )
                Text(
                    text = "Free Plan includes Android APK, Android AAB, and Web builds. Failed or cancelled builds never deduct quota.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                BuildTargetOptionCard(
                    title = "Web Build (.zip)",
                    subtitle = "Remaining quota: ${quotaSummary.remainingFor(BuildTarget.WEB)} / ${quotaSummary.limitFor(BuildTarget.WEB)}",
                    icon = Icons.Default.Language,
                    accent = ElectricCyan,
                    enabled = quotaSummary.remainingFor(BuildTarget.WEB) > 0L,
                    testTag = "trigger_web_build_button",
                    onClick = {
                        showBuildSheet = false
                        onTriggerBuild(BuildTarget.WEB, files)
                    }
                )
                BuildTargetOptionCard(
                    title = "Android APK (.apk)",
                    subtitle = "Remaining quota: ${quotaSummary.remainingFor(BuildTarget.APK)} / ${quotaSummary.limitFor(BuildTarget.APK)}",
                    icon = Icons.Default.Android,
                    accent = EmeraldSuccess,
                    enabled = quotaSummary.remainingFor(BuildTarget.APK) > 0L,
                    testTag = "trigger_apk_build_button",
                    onClick = {
                        showBuildSheet = false
                        onTriggerBuild(BuildTarget.APK, files)
                    }
                )
                BuildTargetOptionCard(
                    title = "Android App Bundle (.aab)",
                    subtitle = "Remaining quota: ${quotaSummary.remainingFor(BuildTarget.AAB)} / ${quotaSummary.limitFor(BuildTarget.AAB)}",
                    icon = Icons.Default.Android,
                    accent = EmeraldSuccess,
                    enabled = quotaSummary.remainingFor(BuildTarget.AAB) > 0L,
                    testTag = "trigger_aab_build_button",
                    onClick = {
                        showBuildSheet = false
                        onTriggerBuild(BuildTarget.AAB, files)
                    }
                )
            }
        }
    }

    if (showCheckpointsSheet) {
        var cpLabel by remember { mutableStateOf("") }
        ModalBottomSheet(onDismissRequest = { showCheckpointsSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Checkpoints & Rollback", style = MaterialTheme.typography.headlineSmall)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = cpLabel,
                        onValueChange = { cpLabel = it },
                        label = { Text("Checkpoint label") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            onCreateCheckpoint(cpLabel, files)
                            cpLabel = ""
                        },
                        modifier = Modifier.height(52.dp)
                    ) { Text("Save") }
                }
                HorizontalDivider(color = StudioOutline)
                if (checkpoints.isEmpty()) {
                    Text(
                        text = "No checkpoints yet. Automatic checkpoints are also created before AI patches.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    checkpoints.forEach { cp ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = MaterialTheme.shapes.medium,
                            border = BorderStroke(1.dp, StudioOutline)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(cp.label, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "${cp.reasonType.label} • ${cp.files.size} files",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                OutlinedButton(
                                    onClick = {
                                        onRollbackCheckpoint(cp, files)
                                        hasUnsavedChanges = false
                                        showCheckpointsSheet = false
                                    }
                                ) {
                                    Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Restore")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAiRepairSheet) {
        var question by remember { mutableStateOf("Fix build/validation issues and improve code quality.") }
        ModalBottomSheet(onDismissRequest = { showAiRepairSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("AI Error Diagnosis & Repair", style = MaterialTheme.typography.headlineSmall)
                Text(
                    text = "Applying AI patches automatically creates a rollback checkpoint first.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = question,
                    onValueChange = { question = it },
                    label = { Text("What should AI diagnose or fix?") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = { onDiagnoseWithAi(files, latestBuildLogs, question) },
                    enabled = aiRepairState !is AiActionState.Loading,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("run_ai_diagnosis_button")
                ) {
                    if (aiRepairState is AiActionState.Loading) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Analyzing code & logs...")
                    } else {
                        Icon(Icons.Default.AutoFixHigh, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Analyze & Generate Patches")
                    }
                }

                when (aiRepairState) {
                    is AiActionState.Error -> {
                        Surface(color = CoralErrorContainer, shape = MaterialTheme.shapes.medium) {
                            Text(
                                aiRepairState.message,
                                color = CoralError,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }

                    is AiActionState.SuccessMessage -> {
                        Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = MaterialTheme.shapes.medium) {
                            Text(
                                aiRepairState.message,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }

                    is AiActionState.DiagnosisReady -> {
                        val res = aiRepairState.result
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = MaterialTheme.shapes.medium,
                            border = BorderStroke(1.dp, StudioOutline)
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Root Cause: ${res.rootCause}", style = MaterialTheme.typography.titleSmall, color = ElectricCyan)
                                Text(res.diagnosis, style = MaterialTheme.typography.bodySmall)
                                res.patches.forEach { patch ->
                                    Text("• ${patch.path}: ${patch.explanation}", style = MaterialTheme.typography.labelSmall)
                                }
                                if (res.patches.isNotEmpty()) {
                                    Button(
                                        onClick = {
                                            hasUnsavedChanges = false
                                            onApplyAiPatches(files, res)
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("apply_ai_patches_button")
                                    ) {
                                        Text("Checkpoint & Apply ${res.patches.size} Patch(es)")
                                    }
                                }
                            }
                        }
                    }

                    else -> Unit
                }
            }
        }
    }
}

@Composable
private fun BuildTargetOptionCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: androidx.compose.ui.graphics.Color,
    enabled: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = { if (enabled) onClick() },
        enabled = enabled,
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, if (enabled) accent.copy(alpha = 0.45f) else StudioOutline),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = if (enabled) accent else MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
