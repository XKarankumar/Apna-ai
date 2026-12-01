package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.AiDiagnosisResult
import com.example.data.model.BuildTarget
import com.example.data.model.ProjectCheckpoint
import com.example.data.model.ProjectFile
import com.example.data.model.QuotaSummary
import com.example.security.PathSecurityValidator
import com.example.ui.AiActionState
import com.example.ui.theme.CoralError
import com.example.ui.theme.CoralErrorContainer
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.StudioOutline

@Composable
fun AddSourceFileDialog(
    existingPaths: Set<String>,
    onDismiss: () -> Unit,
    onCreateFile: (path: String, language: String) -> Unit
) {
    var newPath by remember { mutableStateOf("") }
    var newLang by remember { mutableStateOf("html") }
    var langManuallyEdited by remember { mutableStateOf(false) }

    val trimmed = newPath.trim()
    val pathValidation = remember(trimmed) {
        if (trimmed.isEmpty()) null else PathSecurityValidator.validateRelativePath(trimmed)
    }
    val duplicateError = remember(trimmed, existingPaths) {
        trimmed.isNotEmpty() && existingPaths.any { it.equals(trimmed, ignoreCase = true) }
    }
    val validationError = when {
        trimmed.isEmpty() -> null
        pathValidation?.isFailure == true -> pathValidation.exceptionOrNull()?.message ?: "Invalid relative path."
        duplicateError -> "A file named '$trimmed' already exists."
        else -> null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Source File") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = newPath,
                    onValueChange = { updated ->
                        newPath = updated
                        if (!langManuallyEdited) {
                            newLang = inferLanguageFromFilename(updated.trim())
                        }
                    },
                    label = { Text("Relative Path (e.g., utils.js)") },
                    isError = validationError != null,
                    supportingText = validationError?.let { msg -> { Text(msg) } },
                    singleLine = true
                )
                OutlinedTextField(
                    value = newLang,
                    onValueChange = {
                        newLang = it
                        langManuallyEdited = true
                    },
                    label = { Text("Language (html, css, javascript, kotlin, dart)") },
                    singleLine = true
                )
            }
        },
        confirmButton = {
            Button(
                enabled = trimmed.isNotEmpty() && validationError == null,
                onClick = {
                    val safePath = pathValidation?.getOrNull() ?: return@Button
                    onCreateFile(safePath, newLang.trim().ifEmpty { "text" })
                }
            ) { Text("Create") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BuildTargetSheet(
    quotaSummary: QuotaSummary,
    onDismiss: () -> Unit,
    onSelectTarget: (BuildTarget) -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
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
                onClick = { onSelectTarget(BuildTarget.WEB) }
            )
            BuildTargetOptionCard(
                title = "Android APK (.apk)",
                subtitle = "Remaining quota: ${quotaSummary.remainingFor(BuildTarget.APK)} / ${quotaSummary.limitFor(BuildTarget.APK)}",
                icon = Icons.Default.Android,
                accent = EmeraldSuccess,
                enabled = quotaSummary.remainingFor(BuildTarget.APK) > 0L,
                testTag = "trigger_apk_build_button",
                onClick = { onSelectTarget(BuildTarget.APK) }
            )
            BuildTargetOptionCard(
                title = "Android App Bundle (.aab)",
                subtitle = "Remaining quota: ${quotaSummary.remainingFor(BuildTarget.AAB)} / ${quotaSummary.limitFor(BuildTarget.AAB)}",
                icon = Icons.Default.Android,
                accent = EmeraldSuccess,
                enabled = quotaSummary.remainingFor(BuildTarget.AAB) > 0L,
                testTag = "trigger_aab_build_button",
                onClick = { onSelectTarget(BuildTarget.AAB) }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CheckpointsSheet(
    checkpoints: List<ProjectCheckpoint>,
    onDismiss: () -> Unit,
    onCreateCheckpoint: (String) -> Unit,
    onRollbackCheckpoint: (ProjectCheckpoint) -> Unit
) {
    var cpLabel by remember { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss) {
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
                        onCreateCheckpoint(cpLabel)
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
                            OutlinedButton(onClick = { onRollbackCheckpoint(cp) }) {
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiRepairSheet(
    files: List<ProjectFile>,
    aiRepairState: AiActionState,
    onDismiss: () -> Unit,
    onDiagnose: (question: String) -> Unit,
    onApplyPatches: (AiDiagnosisResult) -> Unit
) {
    var question by remember { mutableStateOf("Fix build/validation issues and improve code quality.") }
    ModalBottomSheet(onDismissRequest = onDismiss) {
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
                onClick = { onDiagnose(question) },
                enabled = aiRepairState !is AiActionState.Loading && files.isNotEmpty(),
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
                                    onClick = { onApplyPatches(res) },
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

@Composable
private fun BuildTargetOptionCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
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
                Text(
                    text = if (enabled) subtitle else "$subtitle (Monthly limit reached)",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (enabled) MaterialTheme.colorScheme.onSurfaceVariant else CoralError
                )
            }
        }
    }
}

private fun inferLanguageFromFilename(path: String): String {
    return when (path.substringAfterLast('.', "").lowercase()) {
        "html", "htm" -> "html"
        "css" -> "css"
        "js", "mjs", "jsx" -> "javascript"
        "ts", "tsx" -> "typescript"
        "kt", "kts" -> "kotlin"
        "java" -> "java"
        "dart" -> "dart"
        "xml" -> "xml"
        "json" -> "json"
        "yaml", "yml" -> "yaml"
        "md" -> "markdown"
        else -> "text"
    }
}
