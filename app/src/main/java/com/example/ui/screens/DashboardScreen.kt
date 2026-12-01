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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.AppProject
import com.example.data.model.ProjectFramework
import com.example.data.model.QuotaSummary
import com.example.ui.UiState
import com.example.ui.components.BuildStatusPill
import com.example.ui.components.EmptyStudioCard
import com.example.ui.components.FrameworkBadge
import com.example.ui.components.PlanTierBadge
import com.example.ui.components.QuotaTile
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.StudioIndigo
import com.example.ui.theme.StudioOutline

@Composable
fun DashboardScreen(
    displayName: String,
    quotaSummary: QuotaSummary,
    projectsState: UiState<List<AppProject>>,
    onOpenProject: (AppProject) -> Unit,
    onDeleteProject: (AppProject) -> Unit,
    onCreateNewClicked: () -> Unit,
    modifier: Modifier = Modifier
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf<ProjectFramework?>(null) }
    var projectPendingDelete by remember { mutableStateOf<AppProject?>(null) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Welcome, $displayName",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Billing Cycle: ${quotaSummary.billingMonth}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                PlanTierBadge(planTier = quotaSummary.planTier)
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    QuotaTile(
                        label = "APK Builds",
                        used = quotaSummary.apkUsed,
                        limit = quotaSummary.apkLimit,
                        accent = EmeraldSuccess,
                        modifier = Modifier.weight(1f)
                    )
                    QuotaTile(
                        label = "AAB Builds",
                        used = quotaSummary.aabUsed,
                        limit = quotaSummary.aabLimit,
                        accent = EmeraldSuccess,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    QuotaTile(
                        label = "Web Builds",
                        used = quotaSummary.webUsed,
                        limit = quotaSummary.webLimit,
                        accent = ElectricCyan,
                        modifier = Modifier.weight(1f)
                    )
                    QuotaTile(
                        label = "AI Studio",
                        used = quotaSummary.aiUsed,
                        limit = quotaSummary.aiLimit,
                        accent = StudioIndigo,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        item {
            Button(
                onClick = onCreateNewClicked,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("new_ai_project_button")
            ) {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = "Create New App with AI",
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }

        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                placeholder = { Text("Search projects...") },
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("search_projects_input")
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedFilter == null,
                    onClick = { selectedFilter = null },
                    label = { Text("All") }
                )
                listOf(
                    ProjectFramework.HTML_CSS_JS,
                    ProjectFramework.ANDROID_GRADLE,
                    ProjectFramework.FLUTTER,
                    ProjectFramework.REACT
                ).forEach { fw ->
                    FilterChip(
                        selected = selectedFilter == fw,
                        onClick = { selectedFilter = if (selectedFilter == fw) null else fw },
                        label = { Text(fw.shortBadge) }
                    )
                }
            }
        }

        when (projectsState) {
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
                        icon = Icons.Default.Code,
                        title = "Could not load projects",
                        subtitle = projectsState.message
                    )
                }
            }

            is UiState.Success -> {
                val filtered = projectsState.data.filter { project ->
                    val matchesSearch = searchQuery.isBlank() ||
                        project.name.contains(searchQuery, ignoreCase = true) ||
                        project.description.contains(searchQuery, ignoreCase = true)
                    val matchesFw = selectedFilter == null || project.frameworkType == selectedFilter
                    matchesSearch && matchesFw
                }

                if (filtered.isEmpty()) {
                    item {
                        EmptyStudioCard(
                            icon = Icons.Default.AutoAwesome,
                            title = if (projectsState.data.isEmpty()) "No projects yet" else "No matching projects",
                            subtitle = if (projectsState.data.isEmpty()) {
                                "Describe an app in natural language to generate real source code, edit files, and build APK, AAB, or Web outputs."
                            } else {
                                "Try clearing your search or framework filter."
                            }
                        ) {
                            Button(
                                onClick = onCreateNewClicked,
                                modifier = Modifier.testTag("empty_create_project_button")
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Create First Project")
                            }
                        }
                    }
                } else {
                    items(filtered, key = { it.id }) { project ->
                        ProjectCard(
                            project = project,
                            onOpen = { onOpenProject(project) },
                            onDelete = { projectPendingDelete = project }
                        )
                    }
                }
            }
        }
    }

    val pendingDelete = projectPendingDelete
    if (pendingDelete != null) {
        AlertDialog(
            onDismissRequest = { projectPendingDelete = null },
            title = { Text("Delete Project?") },
            text = {
                Text("Delete '${pendingDelete.name}' and all its source files and checkpoints? Your build history will remain.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteProject(pendingDelete)
                        projectPendingDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { projectPendingDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun ProjectCard(
    project: AppProject,
    onOpen: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        onClick = onOpen,
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, StudioOutline),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("project_card_${project.id}")
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FrameworkBadge(framework = project.frameworkType)
                    BuildStatusPill(status = project.buildStatusType)
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = "Delete ${project.name}",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = project.name,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (project.description.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = project.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${project.fileCount} source files",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(
                    onClick = onOpen,
                    modifier = Modifier.testTag("open_project_${project.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.FolderOpen,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Open Workspace")
                }
            }
        }
    }
}
