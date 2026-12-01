package com.example.pipeline

import android.content.Context
import com.example.data.model.BuildJob
import com.example.data.model.BuildStatus
import com.example.data.model.BuildTarget
import com.example.data.model.ProjectFile
import com.example.data.model.ProjectFramework
import com.example.data.model.WorkerMode
import com.example.data.repository.WorkerSettings
import com.example.security.PathSecurityValidator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class BuildOutcome(
    val finalStatus: BuildStatus,
    val workerMode: WorkerMode,
    val logs: String,
    val errorSummary: String = "",
    val artifactName: String = "",
    val artifactLocalPath: String = "",
    val artifactDownloadUrl: String = "",
    val artifactSha256: String = "",
    val artifactSizeBytes: Long = 0L
)

class BuildPipelineOrchestrator(
    private val artifactsRootDir: File,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()
) {
    constructor(context: Context) : this(
        artifactsRootDir = File(context.applicationContext.filesDir, "artifacts")
    )

    private fun normalizeWorkerBaseUrl(raw: String): Result<String> {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalStateException("Worker URL is empty."))
        }
        if (!trimmed.startsWith("https://", ignoreCase = true) && !trimmed.startsWith("http://", ignoreCase = true)) {
            return Result.failure(IllegalArgumentException("Worker URL must start with https:// or http://"))
        }
        return Result.success(trimmed)
    }

    suspend fun checkWorkerHealth(settings: WorkerSettings): Result<String> = withContext(Dispatchers.IO) {
        val baseUrl = normalizeWorkerBaseUrl(settings.workerBaseUrl).getOrElse {
            return@withContext Result.failure(it)
        }
        try {
            val reqBuilder = Request.Builder()
                .url("$baseUrl/health")
                .get()
            if (settings.workerAuthToken.isNotBlank()) {
                reqBuilder.addHeader("Authorization", "Bearer ${settings.workerAuthToken}")
            }
            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (resp.isSuccessful) {
                    Result.success("Worker online (HTTP ${resp.code}): ${resp.body?.string().orEmpty().take(120)}")
                } else {
                    Result.failure(Exception("Worker returned HTTP ${resp.code}"))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun executeBuild(
        buildJob: BuildJob,
        files: List<ProjectFile>,
        workerSettings: WorkerSettings,
        onStatusUpdate: suspend (BuildStatus, WorkerMode, String) -> Unit
    ): BuildOutcome = withContext(Dispatchers.IO) {
        val logBuffer = StringBuilder()
        fun appendLog(line: String) {
            logBuffer.appendLine(line)
        }

        val hasRemoteWorker = workerSettings.workerBaseUrl.isNotBlank()
        val mode = if (hasRemoteWorker) WorkerMode.REMOTE_WORKER else WorkerMode.LOCAL_WEB_BUNDLER

        try {
            appendLog("[QUEUED] Build ${buildJob.id} (${buildJob.targetType.label}) | idempotency=${buildJob.idempotencyKey}")
            onStatusUpdate(BuildStatus.QUEUED, mode, logBuffer.toString())

            currentCoroutineContext().ensureActive()
            appendLog("[PREPARING] Scanning ${files.size} source files for path traversal & adapter compatibility...")
            onStatusUpdate(BuildStatus.PREPARING, mode, logBuffer.toString())

            val validation = ProjectAdapterEngine.validateForBuild(
                declaredFramework = buildJob.frameworkType,
                target = buildJob.targetType,
                files = files
            )
            validation.diagnostics.forEach { appendLog("  • $it") }

            if (!validation.isValidForTarget) {
                validation.blockingErrors.forEach { appendLog("[ERROR] $it") }
                appendLog("[FAILED] Pre-build validation failed. Quota was NOT deducted.")
                return@withContext BuildOutcome(
                    finalStatus = BuildStatus.FAILED,
                    workerMode = mode,
                    logs = logBuffer.toString(),
                    errorSummary = validation.blockingErrors.firstOrNull() ?: "Validation failed"
                )
            }

            if (hasRemoteWorker) {
                return@withContext executeRemoteWorkerBuild(
                    buildJob = buildJob,
                    files = files,
                    workerSettings = workerSettings,
                    logBuffer = logBuffer,
                    onStatusUpdate = onStatusUpdate
                )
            }

            // On-device real Web bundler ONLY for pure HTML_CSS_JS Web builds
            if (buildJob.targetType == BuildTarget.WEB &&
                validation.detectedFramework == ProjectFramework.HTML_CSS_JS
            ) {
                return@withContext executeLocalWebBundle(
                    buildJob = buildJob,
                    files = files,
                    logBuffer = logBuffer,
                    onStatusUpdate = onStatusUpdate
                )
            }

            // Truthful failure when APK/AAB/Flutter/React requires isolated remote worker
            val taskHint = when (buildJob.targetType) {
                BuildTarget.APK -> "gradle assembleRelease / flutter build apk --release"
                BuildTarget.AAB -> "gradle bundleRelease / flutter build appbundle --release"
                BuildTarget.WEB -> "npm ci && npm run build / flutter build web --release"
            }
            appendLog("[INSTALLING_DEPENDENCIES] Checking local execution capabilities for ${validation.detectedFramework.displayName}...")
            onStatusUpdate(BuildStatus.INSTALLING_DEPENDENCIES, WorkerMode.REMOTE_WORKER, logBuffer.toString())
            appendLog("[ERROR] Isolated Build Worker is not configured in Settings.")
            appendLog("[ERROR] Target '${buildJob.targetType.label}' for '${validation.detectedFramework.displayName}' requires executing '$taskHint' inside an isolated Linux/Android SDK/Flutter/Node worker.")
            appendLog("[ERROR] AppGenius AI never fakes APK/AAB/Web artifacts or simulates build progress. Configure your FastAPI Build Worker URL in Settings -> Build Worker to run real cloud builds.")
            appendLog("[FAILED] Quota was NOT deducted.")

            BuildOutcome(
                finalStatus = BuildStatus.FAILED,
                workerMode = WorkerMode.REMOTE_WORKER,
                logs = logBuffer.toString(),
                errorSummary = "Remote Build Worker URL not configured for ${buildJob.targetType.label}. Configure worker endpoint in Settings; quota not deducted."
            )
        } catch (e: CancellationException) {
            appendLog("[CANCELLED] Build cancelled by user. Quota was NOT deducted.")
            throw e
        } catch (e: Exception) {
            appendLog("[FAILED] Unexpected pipeline error: ${e.message ?: "Unknown error"}")
            appendLog("[FAILED] Quota was NOT deducted.")
            BuildOutcome(
                finalStatus = BuildStatus.FAILED,
                workerMode = mode,
                logs = logBuffer.toString(),
                errorSummary = e.localizedMessage ?: "Build pipeline error"
            )
        }
    }

    private suspend fun executeLocalWebBundle(
        buildJob: BuildJob,
        files: List<ProjectFile>,
        logBuffer: StringBuilder,
        onStatusUpdate: suspend (BuildStatus, WorkerMode, String) -> Unit
    ): BuildOutcome {
        currentCoroutineContext().ensureActive()
        logBuffer.appendLine("[INSTALLING_DEPENDENCIES] Verifying zero-dependency static HTML/CSS/JS asset graph...")
        onStatusUpdate(BuildStatus.INSTALLING_DEPENDENCIES, WorkerMode.LOCAL_WEB_BUNDLER, logBuffer.toString())

        currentCoroutineContext().ensureActive()
        logBuffer.appendLine("[COMPILING] Bundling ${files.size} static web files + build-manifest.json...")
        onStatusUpdate(BuildStatus.COMPILING, WorkerMode.LOCAL_WEB_BUNDLER, logBuffer.toString())

        val artifactsDir = File(artifactsRootDir, buildJob.id).apply { mkdirs() }
        val webPreviewDir = File(artifactsDir, "web_root").apply {
            deleteRecursively()
            mkdirs()
        }
        val safeName = buildJob.projectName.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifEmpty { "web_app" }
        val zipFile = File(artifactsDir, "${safeName}_web_build.zip").apply { delete() }

        val uniqueFiles = files.mapNotNull { file ->
            PathSecurityValidator.validateRelativePath(file.path).getOrNull()?.let { safePath ->
                safePath to file
            }
        }.toMap()

        // Write files cleanly into web_root and zip archive
        val escapedProjectName = escapeJsonString(buildJob.projectName)
        val manifestJson = """
            |{
            |  "buildId": "${escapeJsonString(buildJob.id)}",
            |  "projectId": "${escapeJsonString(buildJob.projectId)}",
            |  "projectName": "$escapedProjectName",
            |  "framework": "${buildJob.framework}",
            |  "target": "${buildJob.target}",
            |  "fileCount": ${uniqueFiles.size}
            |}
        """.trimMargin()

        ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            for ((safeRelPath, file) in uniqueFiles) {
                val outPreviewFile = File(webPreviewDir, safeRelPath)
                outPreviewFile.parentFile?.mkdirs()
                outPreviewFile.writeText(file.content)

                zos.putNextEntry(ZipEntry(safeRelPath))
                zos.write(file.content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            zos.putNextEntry(ZipEntry("build-manifest.json"))
            zos.write(manifestJson.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }

        currentCoroutineContext().ensureActive()
        logBuffer.appendLine("[TESTING] Running HTML entrypoint & ZIP integrity checks...")
        onStatusUpdate(BuildStatus.TESTING, WorkerMode.LOCAL_WEB_BUNDLER, logBuffer.toString())

        val indexExists = File(webPreviewDir, "index.html").exists()
        if (!indexExists) {
            zipFile.delete()
            logBuffer.appendLine("[FAILED] Built bundle missing index.html.")
            return BuildOutcome(
                finalStatus = BuildStatus.FAILED,
                workerMode = WorkerMode.LOCAL_WEB_BUNDLER,
                logs = logBuffer.toString(),
                errorSummary = "Built Web bundle missing index.html"
            )
        }

        currentCoroutineContext().ensureActive()
        logBuffer.appendLine("[VALIDATING] Verifying ZIP entries & computing SHA-256 checksum...")
        onStatusUpdate(BuildStatus.VALIDATING, WorkerMode.LOCAL_WEB_BUNDLER, logBuffer.toString())

        var verifiedEntries = 0
        ZipInputStream(zipFile.inputStream()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                PathSecurityValidator.validateRelativePath(entry.name).getOrThrow()
                verifiedEntries++
                entry = zis.nextEntry
            }
        }
        val zipBytes = zipFile.readBytes()
        val sha256 = PathSecurityValidator.sha256Hex(zipBytes)
        val sizeBytes = zipBytes.size.toLong()

        logBuffer.appendLine("  • Verified $verifiedEntries archive entries")
        logBuffer.appendLine("  • Artifact: ${zipFile.name} ($sizeBytes bytes)")
        logBuffer.appendLine("  • SHA-256: $sha256")
        logBuffer.appendLine("[UPLOADING_ARTIFACT] Registering verified artifact for preview & export...")
        onStatusUpdate(BuildStatus.UPLOADING_ARTIFACT, WorkerMode.LOCAL_WEB_BUNDLER, logBuffer.toString())

        logBuffer.appendLine("[COMPLETED] Web build succeeded and verified.")
        return BuildOutcome(
            finalStatus = BuildStatus.COMPLETED,
            workerMode = WorkerMode.LOCAL_WEB_BUNDLER,
            logs = logBuffer.toString(),
            artifactName = zipFile.name,
            artifactLocalPath = zipFile.absolutePath,
            artifactSha256 = sha256,
            artifactSizeBytes = sizeBytes
        )
    }

    private suspend fun executeRemoteWorkerBuild(
        buildJob: BuildJob,
        files: List<ProjectFile>,
        workerSettings: WorkerSettings,
        logBuffer: StringBuilder,
        onStatusUpdate: suspend (BuildStatus, WorkerMode, String) -> Unit
    ): BuildOutcome {
        val baseUrl = normalizeWorkerBaseUrl(workerSettings.workerBaseUrl).getOrElse { err ->
            logBuffer.appendLine("[FAILED] Invalid worker URL: ${err.message}")
            return BuildOutcome(
                finalStatus = BuildStatus.FAILED,
                workerMode = WorkerMode.REMOTE_WORKER,
                logs = logBuffer.toString(),
                errorSummary = err.message ?: "Invalid worker URL"
            )
        }

        val filesArray = JSONArray()
        for (file in files) {
            filesArray.put(
                JSONObject().apply {
                    put("path", file.path)
                    put("language", file.language)
                    put("content", file.content)
                }
            )
        }

        val payload = JSONObject().apply {
            put("build_id", buildJob.id)
            put("project_id", buildJob.projectId)
            put("project_name", buildJob.projectName)
            put("framework", buildJob.framework)
            put("target", buildJob.target)
            put("idempotency_key", buildJob.idempotencyKey)
            put("files", filesArray)
        }.toString()

        val createReq = Request.Builder()
            .url("$baseUrl/api/v1/builds")
            .post(payload.toRequestBody("application/json".toMediaType()))
            .apply {
                if (workerSettings.workerAuthToken.isNotBlank()) {
                    addHeader("Authorization", "Bearer ${workerSettings.workerAuthToken}")
                }
            }
            .build()

        logBuffer.appendLine("[PREPARING] Dispatching build to remote worker $baseUrl...")
        onStatusUpdate(BuildStatus.PREPARING, WorkerMode.REMOTE_WORKER, logBuffer.toString())

        val remoteJobId: String
        httpClient.newCall(createReq).execute().use { resp ->
            val bodyStr = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                logBuffer.appendLine("[FAILED] Worker rejected build submission (HTTP ${resp.code}): ${bodyStr.take(500)}")
                return BuildOutcome(
                    finalStatus = BuildStatus.FAILED,
                    workerMode = WorkerMode.REMOTE_WORKER,
                    logs = logBuffer.toString(),
                    errorSummary = "Worker returned HTTP ${resp.code}"
                )
            }
            val json = try {
                JSONObject(bodyStr)
            } catch (e: Exception) {
                logBuffer.appendLine("[FAILED] Worker returned non-JSON response on build submission.")
                return BuildOutcome(
                    finalStatus = BuildStatus.FAILED,
                    workerMode = WorkerMode.REMOTE_WORKER,
                    logs = logBuffer.toString(),
                    errorSummary = "Invalid JSON response from worker"
                )
            }
            remoteJobId = json.optString("job_id", buildJob.id).ifBlank { buildJob.id }
        }

        // Poll real worker status until terminal state
        val deadlineMs = System.currentTimeMillis() + 600_000L
        while (System.currentTimeMillis() < deadlineMs) {
            currentCoroutineContext().ensureActive()
            delay(2000L)

            val pollReq = Request.Builder()
                .url("$baseUrl/api/v1/builds/$remoteJobId")
                .get()
                .apply {
                    if (workerSettings.workerAuthToken.isNotBlank()) {
                        addHeader("Authorization", "Bearer ${workerSettings.workerAuthToken}")
                    }
                }
                .build()

            httpClient.newCall(pollReq).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    logBuffer.appendLine("[FAILED] Worker status poll failed (HTTP ${resp.code})")
                    return BuildOutcome(
                        finalStatus = BuildStatus.FAILED,
                        workerMode = WorkerMode.REMOTE_WORKER,
                        logs = logBuffer.toString(),
                        errorSummary = "Worker polling failed with HTTP ${resp.code}"
                    )
                }
                val statusJson = try {
                    JSONObject(bodyStr)
                } catch (e: Exception) {
                    logBuffer.appendLine("[FAILED] Worker returned non-JSON response during polling.")
                    return BuildOutcome(
                        finalStatus = BuildStatus.FAILED,
                        workerMode = WorkerMode.REMOTE_WORKER,
                        logs = logBuffer.toString(),
                        errorSummary = "Invalid JSON response during build poll"
                    )
                }
                val status = BuildStatus.fromRaw(statusJson.optString("status"))
                val workerLogs = statusJson.optString("logs", "")
                val mergedLogs = if (workerLogs.isNotBlank()) workerLogs else logBuffer.toString()

                if (!status.isTerminal) {
                    onStatusUpdate(status, WorkerMode.REMOTE_WORKER, mergedLogs)
                } else {
                    if (status == BuildStatus.COMPLETED) {
                        val rawDownloadUrl = statusJson.optString("artifact_download_url", "").trim()
                        val rawArtifactName = statusJson.optString("artifact_name", "${buildJob.projectName}.${buildJob.targetType.extension}")
                        val safeArtifactName = PathSecurityValidator.validateRelativePath(rawArtifactName)
                            .getOrNull()
                            ?.substringAfterLast('/')
                            ?.ifBlank { "${buildJob.id}.${buildJob.targetType.extension}" }
                            ?: "${buildJob.id}.${buildJob.targetType.extension}"
                        val expectedSha = statusJson.optString("artifact_sha256", "")
                        val sizeBytes = statusJson.optLong("artifact_size_bytes", 0L)

                        if (rawDownloadUrl.isBlank()) {
                            return BuildOutcome(
                                finalStatus = BuildStatus.FAILED,
                                workerMode = WorkerMode.REMOTE_WORKER,
                                logs = "$mergedLogs\n[FAILED] Worker reported COMPLETED without a valid artifact download URL.",
                                errorSummary = "Missing artifact URL from worker"
                            )
                        }

                        val downloadUrl = when {
                            rawDownloadUrl.startsWith("https://", ignoreCase = true) ||
                                rawDownloadUrl.startsWith("http://", ignoreCase = true) -> rawDownloadUrl
                            rawDownloadUrl.startsWith("/") -> "$baseUrl$rawDownloadUrl"
                            else -> "$baseUrl/$rawDownloadUrl"
                        }

                        // Download & validate artifact locally
                        val artifactsDir = File(artifactsRootDir, buildJob.id).apply { mkdirs() }
                        val localArtifact = File(artifactsDir, safeArtifactName)
                        val dlReq = Request.Builder()
                            .url(downloadUrl)
                            .get()
                            .apply {
                                if (workerSettings.workerAuthToken.isNotBlank()) {
                                    addHeader("Authorization", "Bearer ${workerSettings.workerAuthToken}")
                                }
                            }
                            .build()
                        val downloadedBytes = httpClient.newCall(dlReq).execute().use { dlResp ->
                            if (!dlResp.isSuccessful) {
                                throw IllegalStateException("Failed to download artifact (HTTP ${dlResp.code})")
                            }
                            dlResp.body?.bytes() ?: throw IllegalStateException("Empty artifact payload")
                        }
                        if (downloadedBytes.isEmpty()) {
                            return BuildOutcome(
                                finalStatus = BuildStatus.FAILED,
                                workerMode = WorkerMode.REMOTE_WORKER,
                                logs = "$mergedLogs\n[FAILED] Downloaded artifact is empty (0 bytes).",
                                errorSummary = "Empty artifact payload from worker"
                            )
                        }
                        localArtifact.writeBytes(downloadedBytes)
                        val actualSha = PathSecurityValidator.sha256Hex(downloadedBytes)
                        if (expectedSha.isNotBlank() && !expectedSha.equals(actualSha, ignoreCase = true)) {
                            localArtifact.delete()
                            return BuildOutcome(
                                finalStatus = BuildStatus.FAILED,
                                workerMode = WorkerMode.REMOTE_WORKER,
                                logs = "$mergedLogs\n[FAILED] Artifact SHA-256 mismatch! Expected $expectedSha, got $actualSha",
                                errorSummary = "Artifact checksum verification failed"
                            )
                        }

                        return BuildOutcome(
                            finalStatus = BuildStatus.COMPLETED,
                            workerMode = WorkerMode.REMOTE_WORKER,
                            logs = mergedLogs,
                            artifactName = safeArtifactName,
                            artifactLocalPath = localArtifact.absolutePath,
                            artifactDownloadUrl = downloadUrl,
                            artifactSha256 = actualSha,
                            artifactSizeBytes = if (sizeBytes > 0L) sizeBytes else downloadedBytes.size.toLong()
                        )
                    } else {
                        return BuildOutcome(
                            finalStatus = status,
                            workerMode = WorkerMode.REMOTE_WORKER,
                            logs = mergedLogs,
                            errorSummary = statusJson.optString("error_summary", "Worker build ${status.label}")
                        )
                    }
                }
            }
        }

        logBuffer.appendLine("[FAILED] Remote build timed out after 10 minutes.")
        return BuildOutcome(
            finalStatus = BuildStatus.FAILED,
            workerMode = WorkerMode.REMOTE_WORKER,
            logs = logBuffer.toString(),
            errorSummary = "Remote build timed out"
        )
    }

    private fun escapeJsonString(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch.code < 0x20) sb.append("\\u%04x".format(ch.code)) else sb.append(ch)
            }
        }
        return sb.toString()
    }
}
