package com.example.ui.screens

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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.model.AuditLogEntry
import com.example.data.model.PlanConfig
import com.example.data.model.PlanTier
import com.example.data.model.QuotaSummary
import com.example.data.repository.WorkerSettings
import com.example.ui.components.FeatureBulletRow
import com.example.ui.components.PlanTierBadge
import com.example.ui.theme.CoralError
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.StudioIndigo
import com.example.ui.theme.StudioOutline

@Composable
fun PlanAndSettingsScreen(
    displayName: String,
    email: String,
    quotaSummary: QuotaSummary,
    planConfig: PlanConfig,
    workerSettings: WorkerSettings,
    workerHealthMessage: String?,
    auditLogs: List<AuditLogEntry>,
    isAdmin: Boolean,
    onSaveWorkerSettings: (String, String) -> Unit,
    onTestWorkerConnection: () -> Unit,
    onSaveAdminConfig: (PlanConfig) -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    var workerUrl by remember(workerSettings.workerBaseUrl) { mutableStateOf(workerSettings.workerBaseUrl) }
    var workerToken by remember(workerSettings.workerAuthToken) { mutableStateOf(workerSettings.workerAuthToken) }

    var freeApk by remember(planConfig.freeApkQuota) { mutableStateOf(planConfig.freeApkQuota.toString()) }
    var freeAab by remember(planConfig.freeAabQuota) { mutableStateOf(planConfig.freeAabQuota.toString()) }
    var freeWeb by remember(planConfig.freeWebQuota) { mutableStateOf(planConfig.freeWebQuota.toString()) }
    var freeAi by remember(planConfig.freeAiQuota) { mutableStateOf(planConfig.freeAiQuota.toString()) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text("Plan, Quotas & Studio Config", style = MaterialTheme.typography.headlineMedium)
        }

        // User & Plan Summary
        item {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, StudioOutline)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(displayName, style = MaterialTheme.typography.titleMedium)
                            if (email.isNotBlank()) {
                                Text(email, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        PlanTierBadge(planTier = quotaSummary.planTier)
                    }
                    Text(
                        text = "Free Plan includes Android APK (${quotaSummary.apkLimit}/mo), Android AAB (${quotaSummary.aabLimit}/mo), Web Builds (${quotaSummary.webLimit}/mo), and AI Repair (${quotaSummary.aiLimit}/mo). Failed builds never deduct quota.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Free vs Premium Transparency Card
        item {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, StudioOutline)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.WorkspacePremium, contentDescription = null, tint = StudioIndigo)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Free vs Premium Plans", style = MaterialTheme.typography.titleMedium)
                    }
                    Text("Free Plan (Active by Default)", style = MaterialTheme.typography.labelLarge, color = ElectricCyan)
                    FeatureBulletRow(Icons.Default.CheckCircle, "APK, AAB & Web builds unlocked", EmeraldSuccess)
                    FeatureBulletRow(Icons.Default.CheckCircle, "Full source editor, checkpoints & rollback", EmeraldSuccess)
                    FeatureBulletRow(Icons.Default.CheckCircle, "Standard build queue & AI error fixing", EmeraldSuccess)

                    Spacer(modifier = Modifier.height(6.dp))
                    Text("Premium Plan (Server-Verified)", style = MaterialTheme.typography.labelLarge, color = StudioIndigo)
                    FeatureBulletRow(Icons.Default.CheckCircle, "Higher monthly quotas (${planConfig.premiumApkQuota} APK / ${planConfig.premiumAabQuota} AAB / ${planConfig.premiumWebQuota} Web)", StudioIndigo)
                    FeatureBulletRow(Icons.Default.CheckCircle, "Priority worker queue & team collaboration", StudioIndigo)
                    FeatureBulletRow(Icons.Default.CheckCircle, "iOS IPA builds via macOS/Xcode workers (Apple signing required)", StudioIndigo)
                    if (quotaSummary.planTier == PlanTier.FREE) {
                        Text(
                            text = "Subscriptions are verified exclusively server-side via Google Play Billing / backend entitlement; frontend plan spoofing is blocked by Firestore security rules.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Remote Build Worker Config
        item {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, StudioOutline)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.CloudSync, contentDescription = null, tint = ElectricCyan)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Build Worker Connection", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        text = "HTML/CSS/JS Web builds run natively on-device. Connect your FastAPI + Celery build worker URL to execute real remote Android Gradle (APK/AAB), Flutter, and React builds.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val trimmedUrl = workerUrl.trim()
                    val urlError = trimmedUrl.isNotEmpty() &&
                        !trimmedUrl.startsWith("https://", ignoreCase = true) &&
                        !trimmedUrl.startsWith("http://", ignoreCase = true)
                    OutlinedTextField(
                        value = workerUrl,
                        onValueChange = { workerUrl = it },
                        label = { Text("Worker Base URL (e.g., https://builder.yourdomain.com)") },
                        isError = urlError,
                        supportingText = if (urlError) {
                            { Text("URL must start with https:// or http://") }
                        } else null,
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("worker_url_input")
                    )
                    OutlinedTextField(
                        value = workerToken,
                        onValueChange = { workerToken = it },
                        label = { Text("Worker Bearer Token (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (workerHealthMessage != null) {
                        Text(
                            text = workerHealthMessage,
                            style = MaterialTheme.typography.labelSmall,
                            color = ElectricCyan
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onSaveWorkerSettings(trimmedUrl, workerToken.trim()) },
                            enabled = !urlError,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        ) { Text("Save Worker") }
                        OutlinedButton(
                            onClick = onTestWorkerConnection,
                            enabled = trimmedUrl.isNotEmpty() && !urlError,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        ) { Text("Test Health") }
                    }
                }
            }
        }

        // Admin Configurable Quotas
        if (isAdmin) {
            item {
                val apkVal = freeApk.toLongOrNull()
                val aabVal = freeAab.toLongOrNull()
                val webVal = freeWeb.toLongOrNull()
                val aiVal = freeAi.toLongOrNull()
                val validQuotas = apkVal != null && apkVal >= 1L &&
                    aabVal != null && aabVal >= 1L &&
                    webVal != null && webVal >= 1L &&
                    aiVal != null && aiVal >= 1L

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = MaterialTheme.shapes.large,
                    border = BorderStroke(1.dp, StudioIndigo.copy(alpha = 0.5f))
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.AdminPanelSettings, contentDescription = null, tint = StudioIndigo)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Admin Quota Engine", style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            text = "Update Free monthly quotas live in Firestore without redeploying the app (minimum 1).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = freeApk,
                                onValueChange = { freeApk = it.filter(Char::isDigit) },
                                label = { Text("Free APK") },
                                isError = apkVal == null || apkVal < 1L,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = freeAab,
                                onValueChange = { freeAab = it.filter(Char::isDigit) },
                                label = { Text("Free AAB") },
                                isError = aabVal == null || aabVal < 1L,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = freeWeb,
                                onValueChange = { freeWeb = it.filter(Char::isDigit) },
                                label = { Text("Free Web") },
                                isError = webVal == null || webVal < 1L,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = freeAi,
                                onValueChange = { freeAi = it.filter(Char::isDigit) },
                                label = { Text("Free AI") },
                                isError = aiVal == null || aiVal < 1L,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Button(
                            onClick = {
                                if (apkVal != null && apkVal >= 1L &&
                                    aabVal != null && aabVal >= 1L &&
                                    webVal != null && webVal >= 1L &&
                                    aiVal != null && aiVal >= 1L
                                ) {
                                    onSaveAdminConfig(
                                        planConfig.copy(
                                            freeApkQuota = apkVal,
                                            freeAabQuota = aabVal,
                                            freeWebQuota = webVal,
                                            freeAiQuota = aiVal
                                        )
                                    )
                                }
                            },
                            enabled = validQuotas,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("save_admin_quotas_button")
                        ) {
                            Text("Publish Quota Config")
                        }
                    }
                }
            }
        }

        // Security Audit Log Header
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Security, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Security & Build Audit Log", style = MaterialTheme.typography.titleMedium)
            }
        }

        if (auditLogs.isEmpty()) {
            item {
                Text(
                    text = "No audit events recorded yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(auditLogs.take(10), key = { it.id }) { entry ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(1.dp, StudioOutline)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp)
                    ) {
                        Text(entry.action, style = MaterialTheme.typography.labelMedium, color = ElectricCyan)
                        Text(entry.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        item {
            OutlinedButton(
                onClick = onSignOut,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = CoralError),
                border = BorderStroke(1.dp, CoralError.copy(alpha = 0.5f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("sign_out_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Sign Out")
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
