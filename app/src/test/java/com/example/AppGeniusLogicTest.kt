package com.example

import com.example.data.model.BuildJob
import com.example.data.model.BuildStatus
import com.example.data.model.BuildTarget
import com.example.data.model.PlanConfig
import com.example.data.model.PlanTier
import com.example.data.model.ProjectFile
import com.example.data.model.ProjectFramework
import com.example.data.model.QuotaSummary
import com.example.data.repository.WorkerSettings
import com.example.pipeline.BuildPipelineOrchestrator
import com.example.pipeline.ProjectAdapterEngine
import com.example.security.PathSecurityValidator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipInputStream

class AppGeniusLogicTest {

    @Test
    fun `path security validator rejects traversal and absolute paths`() {
        assertTrue(PathSecurityValidator.validateRelativePath("src/app.js").isSuccess)
        assertTrue(PathSecurityValidator.validateRelativePath("../secrets.txt").isFailure)
        assertTrue(PathSecurityValidator.validateRelativePath("/etc/passwd").isFailure)
        assertTrue(PathSecurityValidator.validateRelativePath("a\\b.txt").isFailure)
        assertTrue(PathSecurityValidator.validateRelativePath("C:\\windows\\win.ini").isFailure)
        assertTrue(PathSecurityValidator.validateRelativePath("dir/./file.txt").isFailure)
    }

    @Test
    fun `free plan quota summary includes APK, AAB, and Web builds`() {
        val defaults = PlanConfig()
        val freeQuota = QuotaSummary(
            planTier = PlanTier.FREE,
            billingMonth = "2026-11",
            apkUsed = 1L,
            apkLimit = defaults.freeApkQuota,
            aabUsed = 0L,
            aabLimit = defaults.freeAabQuota,
            webUsed = 2L,
            webLimit = defaults.freeWebQuota,
            aiUsed = 3L,
            aiLimit = defaults.freeAiQuota
        )
        assertEquals(2L, freeQuota.remainingFor(BuildTarget.APK))
        assertEquals(3L, freeQuota.remainingFor(BuildTarget.AAB))
        assertEquals(8L, freeQuota.remainingFor(BuildTarget.WEB))
        assertEquals(22L, freeQuota.aiRemaining)
    }

    @Test
    fun `project adapter detects supported frameworks and blocks unsupported targets`() {
        val webFiles = listOf(
            ProjectFile(id = "1", path = "index.html", language = "html", content = "<html><body>Hi</body></html>"),
            ProjectFile(id = "2", path = "app.js", language = "javascript", content = "console.log(1)")
        )
        assertEquals(ProjectFramework.HTML_CSS_JS, ProjectAdapterEngine.detectFramework(webFiles))
        assertTrue(
            ProjectAdapterEngine.validateForBuild(ProjectFramework.HTML_CSS_JS, BuildTarget.WEB, webFiles).isValidForTarget
        )
        assertFalse(
            ProjectAdapterEngine.validateForBuild(ProjectFramework.HTML_CSS_JS, BuildTarget.APK, webFiles).isValidForTarget
        )

        val androidFiles = listOf(
            ProjectFile(id = "1", path = "app/build.gradle.kts", language = "kotlin", content = "plugins {}"),
            ProjectFile(id = "2", path = "app/src/main/AndroidManifest.xml", language = "xml", content = "<manifest/>")
        )
        assertEquals(ProjectFramework.ANDROID_GRADLE, ProjectAdapterEngine.detectFramework(androidFiles))
        assertTrue(
            ProjectAdapterEngine.validateForBuild(ProjectFramework.ANDROID_GRADLE, BuildTarget.APK, androidFiles).isValidForTarget
        )
        assertTrue(
            ProjectAdapterEngine.validateForBuild(ProjectFramework.ANDROID_GRADLE, BuildTarget.AAB, androidFiles).isValidForTarget
        )
    }

    @Test
    fun `local web bundler builds verified zip artifact and never fakes APK without worker`() = runBlocking {
        val tempRoot = Files.createTempDirectory("appgenius_test_artifacts").toFile()
        try {
            val orchestrator = BuildPipelineOrchestrator(tempRoot)

            val webFiles = listOf(
                ProjectFile(id = "1", path = "index.html", language = "html", content = "<!DOCTYPE html><html><body><h1>Test</h1></body></html>"),
                ProjectFile(id = "2", path = "app.js", language = "javascript", content = "console.log('ok');")
            )
            val webJob = BuildJob(
                id = "test_web_build_1",
                userId = "u1",
                projectId = "p1",
                projectName = "Demo Web",
                framework = ProjectFramework.HTML_CSS_JS.name,
                target = BuildTarget.WEB.name,
                idempotencyKey = "idem_web_001"
            )
            val webOutcome = orchestrator.executeBuild(webJob, webFiles, WorkerSettings()) { _, _, _ -> }
            assertEquals(BuildStatus.COMPLETED, webOutcome.finalStatus)
            assertTrue(webOutcome.artifactSizeBytes > 0L)
            assertTrue(webOutcome.artifactSha256.length == 64)
            val zipFile = File(webOutcome.artifactLocalPath)
            assertTrue(zipFile.exists())

            val entries = mutableListOf<String>()
            ZipInputStream(zipFile.inputStream()).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    entries.add(entry.name)
                    entry = zis.nextEntry
                }
            }
            assertTrue(entries.contains("index.html"))
            assertTrue(entries.contains("build-manifest.json"))

            // Truthfulness test: APK without remote worker must FAIL cleanly with 0 placeholder artifact
            val androidFiles = listOf(
                ProjectFile(id = "1", path = "app/build.gradle.kts", language = "kotlin", content = "plugins {}"),
                ProjectFile(id = "2", path = "app/src/main/AndroidManifest.xml", language = "xml", content = "<manifest/>")
            )
            val apkJob = BuildJob(
                id = "test_apk_build_1",
                userId = "u1",
                projectId = "p2",
                projectName = "Demo Android",
                framework = ProjectFramework.ANDROID_GRADLE.name,
                target = BuildTarget.APK.name,
                idempotencyKey = "idem_apk_001"
            )
            val apkOutcome = orchestrator.executeBuild(apkJob, androidFiles, WorkerSettings()) { _, _, _ -> }
            assertEquals(BuildStatus.FAILED, apkOutcome.finalStatus)
            assertTrue(apkOutcome.artifactLocalPath.isEmpty())
            assertTrue(apkOutcome.errorSummary.contains("Remote Build Worker", ignoreCase = true))
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun `local web bundler deduplicates paths and escapes manifest JSON safely`() = runBlocking {
        val tempRoot = Files.createTempDirectory("appgenius_test_dedup").toFile()
        try {
            val orchestrator = BuildPipelineOrchestrator(tempRoot)
            val webFiles = listOf(
                ProjectFile(id = "1", path = "index.html", language = "html", content = "<html><body>Old</body></html>"),
                ProjectFile(id = "2", path = "index.html", language = "html", content = "<html><body>New</body></html>")
            )
            val job = BuildJob(
                id = "test_web_dedup",
                userId = "u1",
                projectId = "p1",
                projectName = "Demo \"Quoted\"\nApp",
                framework = ProjectFramework.HTML_CSS_JS.name,
                target = BuildTarget.WEB.name,
                idempotencyKey = "idem_dedup_001"
            )
            val outcome = orchestrator.executeBuild(job, webFiles, WorkerSettings()) { _, _, _ -> }
            assertEquals(BuildStatus.COMPLETED, outcome.finalStatus)

            val manifestFile = ZipInputStream(File(outcome.artifactLocalPath).inputStream()).use { zis ->
                var manifestText = ""
                var entry = zis.nextEntry
                while (entry != null) {
                    if (entry.name == "build-manifest.json") {
                        manifestText = zis.bufferedReader().readText()
                    }
                    entry = zis.nextEntry
                }
                manifestText
            }
            assertTrue(manifestFile.contains("\"fileCount\": 1"))
            assertTrue(manifestFile.contains("\\\"Quoted\\\"\\nApp"))

            val healthResult = orchestrator.checkWorkerHealth(WorkerSettings(workerBaseUrl = "ftp://invalid"))
            assertTrue(healthResult.isFailure)
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun `flutter and react adapters validate expected project entrypoints`() {
        val flutterFiles = listOf(
            ProjectFile(id = "1", path = "pubspec.yaml", language = "yaml", content = "name: demo"),
            ProjectFile(id = "2", path = "lib/main.dart", language = "dart", content = "void main() {}")
        )
        assertEquals(ProjectFramework.FLUTTER, ProjectAdapterEngine.detectFramework(flutterFiles))
        assertTrue(ProjectAdapterEngine.validateForBuild(ProjectFramework.FLUTTER, BuildTarget.APK, flutterFiles).isValidForTarget)
        assertTrue(ProjectAdapterEngine.validateForBuild(ProjectFramework.FLUTTER, BuildTarget.AAB, flutterFiles).isValidForTarget)
        assertTrue(ProjectAdapterEngine.validateForBuild(ProjectFramework.FLUTTER, BuildTarget.WEB, flutterFiles).isValidForTarget)

        val reactFiles = listOf(
            ProjectFile(id = "1", path = "package.json", language = "json", content = """{"dependencies":{"react":"18.3.1"}}"""),
            ProjectFile(id = "2", path = "index.html", language = "html", content = "<html></html>")
        )
        assertEquals(ProjectFramework.REACT, ProjectAdapterEngine.detectFramework(reactFiles))
        assertTrue(ProjectAdapterEngine.validateForBuild(ProjectFramework.REACT, BuildTarget.WEB, reactFiles).isValidForTarget)
        assertFalse(ProjectAdapterEngine.validateForBuild(ProjectFramework.REACT, BuildTarget.APK, reactFiles).isValidForTarget)
    }
}
