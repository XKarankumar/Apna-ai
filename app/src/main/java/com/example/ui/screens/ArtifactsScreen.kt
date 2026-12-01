package com.example.ui.screens

import android.annotation.SuppressLint
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Preview
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.model.BuildJob
import com.example.data.model.BuildStatus
import com.example.data.model.BuildTarget
import com.example.ui.UiState
import com.example.ui.components.EmptyStudioCard
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.StudioOutline
import java.io.File
import java.util.Locale

@Composable
fun ArtifactsScreen(
    buildsState: UiState<List<BuildJob>>,
    onExportArtifact: (BuildJob) -> Unit,
    modifier: Modifier = Modifier
) {
    var previewJob by remember { mutableStateOf<BuildJob?>(null) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                text = "Verified Artifacts",
                style = MaterialTheme.typography.headlineMedium
            )
            Text(
                text = "Downloadable APK, AAB, and Web production bundles with SHA-256 verification.",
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
                        icon = Icons.Default.Inventory2,
                        title = "Could not load artifacts",
                        subtitle = buildsState.message
                    )
                }
            }

            is UiState.Success -> {
                val artifacts = buildsState.data.filter {
                    it.statusType == BuildStatus.COMPLETED && it.artifactName.isNotBlank()
                }
                if (artifacts.isEmpty()) {
                    item {
                        EmptyStudioCard(
                            icon = Icons.Default.Inventory2,
                            title = "No verified artifacts yet",
                            subtitle = "Completed APK, AAB, and Web builds appear here ready for live preview or export."
                        )
                    }
                } else {
                    items(artifacts, key = { it.id }) { job ->
                        ArtifactCard(
                            job = job,
                            onPreviewWeb = { previewJob = job },
                            onExport = { onExportArtifact(job) }
                        )
                    }
                }
            }
        }
    }

    val activePreview = previewJob
    if (activePreview != null) {
        WebPreviewDialog(
            job = activePreview,
            onDismiss = { previewJob = null }
        )
    }
}

@Composable
private fun ArtifactCard(
    job: BuildJob,
    onPreviewWeb: () -> Unit,
    onExport: () -> Unit
) {
    val canPreviewLocalWeb = remember(job.artifactLocalPath, job.targetType) {
        if (job.targetType != BuildTarget.WEB || job.artifactLocalPath.isBlank()) {
            false
        } else {
            val zipParent = File(job.artifactLocalPath).parentFile
            val indexHtml = File(zipParent, "web_root/index.html")
            indexHtml.exists()
        }
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, StudioOutline),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("artifact_card_${job.id}")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = job.artifactName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${job.projectName} • ${job.targetType.label} • ${formatBytes(job.artifactSizeBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Icon(
                    imageVector = Icons.Default.Verified,
                    contentDescription = "Verified artifact",
                    tint = EmeraldSuccess
                )
            }

            if (job.artifactSha256.isNotBlank()) {
                Text(
                    text = "SHA-256: ${job.artifactSha256.take(24)}...",
                    style = MaterialTheme.typography.labelSmall,
                    color = ElectricCyan
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (canPreviewLocalWeb) {
                    Button(
                        onClick = onPreviewWeb,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("preview_web_button_${job.id}")
                    ) {
                        Icon(Icons.Default.Preview, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Live Preview")
                    }
                }
                OutlinedButton(
                    onClick = onExport,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("export_artifact_button_${job.id}")
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Export / Share")
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun WebPreviewDialog(
    job: BuildJob,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val indexFile = remember(job.artifactLocalPath) {
        val parent = File(job.artifactLocalPath).parentFile
        File(parent, "web_root/index.html")
    }
    val webView = remember(job.id) {
        WebView(context).apply {
            setBackgroundColor(android.graphics.Color.parseColor("#0B0F17"))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = true
            settings.allowContentAccess = true
            webViewClient = WebViewClient()
        }
    }
    DisposableEffect(webView) {
        onDispose {
            webView.stopLoading()
            webView.destroy()
        }
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(job.projectName, style = MaterialTheme.typography.titleMedium)
                        Text("Sandboxed Web Build Preview", style = MaterialTheme.typography.labelSmall, color = ElectricCyan)
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Close preview")
                    }
                }
                if (indexFile.exists()) {
                    AndroidView(
                        factory = {
                            webView.apply {
                                loadUrl("file://${indexFile.absolutePath}")
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    )
                } else {
                    Text(
                        text = "Preview directory unavailable. Export the ZIP artifact instead.",
                        modifier = Modifier.padding(20.dp)
                    )
                }
            }
        }
    }
}

private fun formatBytes(bytes: Long): String {
    return when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
        else -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
    }
}
