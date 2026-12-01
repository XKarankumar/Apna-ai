package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.BuildJob
import com.example.data.model.BuildStatus
import com.example.ui.UiState
import com.example.ui.components.BuildStatusPill
import com.example.ui.components.EmptyStudioCard
import com.example.ui.theme.CoralError
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StudioOutline

@Composable
fun BuildsScreen(
    buildsState: UiState<List<BuildJob>>,
    existingProjectIds: Set<String>,
    onCancelBuild: (BuildJob) -> Unit,
    onOpenProjectForFix: (String) -> Unit,
    onViewArtifacts: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                text = "Build Pipeline & Logs",
                style = MaterialTheme.typography.headlineMedium
            )
            Text(
                text = "Real worker statuses, SHA-256 verification, and transparent quota accounting.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        when (buildsState) {
            is UiState.Loading -> {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }
            }

            is UiState.Error -> {
                item {
                    EmptyStudioCard(
                        icon = Icons.Default.Build,
                        title = "Failed to load builds",
                        subtitle = buildsState.message
                    )
                }
            }

            is UiState.Success -> {
                if (buildsState.data.isEmpty()) {
                    item {
                        EmptyStudioCard(
                            icon = Icons.Default.Build,
                            title = "No build jobs yet",
                            subtitle = "Open any project workspace and tap Build Artifact to run an Android APK, Android AAB, or Web build."
                        )
                    }
                } else {
                    items(buildsState.data, key = { it.id }) { job ->
                        BuildJobCard(
                            job = job,
                            projectExists = job.projectId in existingProjectIds,
                            onCancel = { onCancelBuild(job) },
                            onOpenFix = { onOpenProjectForFix(job.projectId) },
                            onViewArtifacts = onViewArtifacts
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BuildJobCard(
    job: BuildJob,
    projectExists: Boolean,
    onCancel: () -> Unit,
    onOpenFix: () -> Unit,
    onViewArtifacts: () -> Unit
) {
    var expandedLogs by remember(job.id) { mutableStateOf(!job.statusType.isTerminal || job.statusType == BuildStatus.FAILED) }
    LaunchedEffect(job.statusType) {
        if (job.statusType == BuildStatus.FAILED) {
            expandedLogs = true
        }
    }

    val stages = listOf(
        BuildStatus.QUEUED,
        BuildStatus.PREPARING,
        BuildStatus.INSTALLING_DEPENDENCIES,
        BuildStatus.COMPILING,
        BuildStatus.TESTING,
        BuildStatus.VALIDATING,
        BuildStatus.UPLOADING_ARTIFACT,
        BuildStatus.COMPLETED
    )

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, StudioOutline),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("build_card_${job.id}")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(job.projectName, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "${job.targetType.label} • ${job.workerModeType.label}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                BuildStatusPill(status = job.statusType)
            }

            // Pipeline Stage Strip
            val currentIdx = stages.indexOf(job.statusType)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                stages.forEachIndexed { idx, stage ->
                    val reached = when {
                        job.statusType == BuildStatus.COMPLETED -> true
                        currentIdx >= 0 -> idx <= currentIdx
                        else -> false
                    }
                    Surface(
                        color = if (reached) ElectricCyan.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = MaterialTheme.shapes.small,
                        border = BorderStroke(
                            1.dp,
                            if (reached) ElectricCyan.copy(alpha = 0.5f) else StudioOutline
                        )
                    ) {
                        Text(
                            text = stage.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (reached) ElectricCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            if (job.errorSummary.isNotBlank()) {
                Text(
                    text = job.errorSummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = CoralError
                )
            }

            Text(
                text = if (job.quotaDeducted) "Quota deducted: 1 ${job.targetType.name} build" else "Quota NOT deducted",
                style = MaterialTheme.typography.labelSmall,
                color = if (job.quotaDeducted) EmeraldSuccess else MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = { expandedLogs = !expandedLogs }) {
                    Icon(
                        imageVector = if (expandedLogs) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(if (expandedLogs) "Hide Logs" else "Inspect Logs")
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!job.statusType.isTerminal) {
                        OutlinedButton(onClick = onCancel) {
                            Icon(Icons.Default.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Cancel")
                        }
                    } else if (job.statusType == BuildStatus.FAILED && projectExists) {
                        OutlinedButton(onClick = onOpenFix) {
                            Icon(Icons.Default.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("AI Repair")
                        }
                    } else if (job.statusType == BuildStatus.COMPLETED) {
                        OutlinedButton(onClick = onViewArtifacts) {
                            Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Artifacts")
                        }
                    }
                }
            }

            if (expandedLogs) {
                Surface(
                    color = MaterialTheme.colorScheme.background,
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(1.dp, StudioOutline)
                ) {
                    Text(
                        text = job.logs.ifBlank { "Waiting for worker logs..." },
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp)
                    )
                }
            }
        }
    }
}
