package com.example.data.repository

import android.util.Log
import com.example.data.model.AiDiagnosisResult
import com.example.data.model.AiFilePatch
import com.example.data.model.AiGeneratedFile
import com.example.data.model.AiGeneratedProject
import com.example.data.model.ProjectFile
import com.example.data.model.ProjectFramework
import com.example.security.PathSecurityValidator
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

class AiEngineRepository {

    private val projectSchema = Schema.obj(
        properties = mapOf(
            "name" to Schema.string(description = "Concise project title (2-4 words, <= 40 chars)"),
            "description" to Schema.string(description = "Short 1-2 sentence summary of the app"),
            "framework" to Schema.enumeration(
                values = listOf("HTML_CSS_JS", "ANDROID_GRADLE", "FLUTTER", "REACT"),
                description = "Target project adapter framework"
            ),
            "files" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "path" to Schema.string(description = "Relative POSIX file path without leading slash or '..'"),
                        "language" to Schema.string(description = "File language e.g. html, css, javascript, kotlin, dart, xml, json, yaml"),
                        "content" to Schema.string(description = "Complete, production-ready source file contents")
                    )
                ),
                description = "Complete list of runnable source files for the project"
            )
        )
    )

    private val diagnosisSchema = Schema.obj(
        properties = mapOf(
            "diagnosis" to Schema.string(description = "Clear explanation of what went wrong"),
            "rootCause" to Schema.string(description = "Concise technical root cause"),
            "patches" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "path" to Schema.string(description = "Exact relative path of file to create or update"),
                        "explanation" to Schema.string(description = "Why this patch fixes the issue"),
                        "updatedContent" to Schema.string(description = "Complete updated file contents")
                    )
                ),
                description = "Concrete file patches to resolve the build or code error"
            )
        )
    )

    private val projectModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.8-flash",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = projectSchema
            }
        )
    }

    private val diagnosisModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.8-flash",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = diagnosisSchema
            }
        )
    }

    private val analysisStreamModel by lazy {
        Firebase.ai.generativeModel(modelName = "gemini-3.8-flash")
    }

    suspend fun generateProject(
        userPrompt: String,
        preferredFramework: ProjectFramework? = null
    ): Result<AiGeneratedProject> {
        return try {
            val frameworkHint = preferredFramework?.let {
                "Target framework MUST be ${it.name}."
            } ?: "Pick HTML_CSS_JS for web/interactive browser apps, ANDROID_GRADLE for native Kotlin/Compose Android apps, FLUTTER for cross-platform Dart apps, or REACT for React web apps."

            val prompt = """
                You are AppGenius AI, a senior software architect generating complete, runnable application source code.
                User Request: $userPrompt
                $frameworkHint
                
                Requirements:
                1. Generate complete, working, non-placeholder source files (minimum 3 files).
                2. For HTML_CSS_JS: include index.html (referencing styles.css and app.js cleanly with relative paths), styles.css, and app.js. Make the UI responsive, polished, and interactive.
                3. For ANDROID_GRADLE: include settings.gradle.kts, build.gradle.kts, app/build.gradle.kts, app/src/main/AndroidManifest.xml, and app/src/main/java/com/app/MainActivity.kt.
                4. For FLUTTER: include pubspec.yaml and lib/main.dart.
                5. For REACT: include package.json, index.html, src/App.jsx, and src/main.jsx.
                6. Never use '..' or leading '/' in file paths. Never include mock API keys or secrets.
            """.trimIndent()

            val response = withTimeout(60_000L) {
                projectModel.generateContent(prompt)
            }
            val rawText = response.text?.trim() ?: throw IllegalStateException("AI returned an empty response.")
            val jsonText = stripJsonFences(rawText)
            val root = JSONObject(jsonText)
            val name = root.optString("name", "Generated App").trim().take(80).ifEmpty { "Generated App" }
            val description = root.optString("description", "AI-generated application").trim().take(500)
            val fw = ProjectFramework.fromRaw(root.optString("framework"))
            val filesJson = root.optJSONArray("files") ?: throw IllegalStateException("AI response missing files list.")
            val dedupedFiles = linkedMapOf<String, AiGeneratedFile>()
            for (i in 0 until filesJson.length()) {
                val obj = filesJson.optJSONObject(i) ?: continue
                val rawPath = obj.optString("path", "")
                val safePath = PathSecurityValidator.validateRelativePath(rawPath).getOrNull() ?: continue
                val lang = obj.optString("language", "text").trim().take(40).ifEmpty { "text" }
                val content = obj.optString("content", "")
                dedupedFiles[safePath] = AiGeneratedFile(path = safePath, language = lang, content = content)
            }
            val parsedFiles = dedupedFiles.values.toList()
            if (parsedFiles.isEmpty()) {
                throw IllegalStateException("AI did not return any valid project files.")
            }
            Result.success(
                AiGeneratedProject(
                    name = name,
                    description = description,
                    framework = if (fw == ProjectFramework.UNSUPPORTED) ProjectFramework.HTML_CSS_JS else fw,
                    files = parsedFiles
                )
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Project generation timed out", e)
            Result.failure(Exception("AI project generation timed out after 60 seconds. Please retry with a concise prompt."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Project generation failed", e)
            Result.failure(e)
        }
    }

    suspend fun diagnoseAndGeneratePatches(
        projectName: String,
        framework: ProjectFramework,
        files: List<ProjectFile>,
        buildLogs: String,
        userQuestion: String
    ): Result<AiDiagnosisResult> {
        return try {
            val prioritized = files.sortedBy { filePriority(it.path) }.take(12)
            val fileContext = prioritized.joinToString("\n\n") { file ->
                "--- FILE: ${file.path} (${file.language}) ---\n${file.content.take(4000)}"
            }
            val prompt = """
                You are AppGenius AI's automated build diagnostics & patch repair engine.
                Project: $projectName
                Framework Adapter: ${framework.name}
                User Request / Focus: $userQuestion
                
                Build / Validation Logs:
                ${buildLogs.take(4000)}
                
                Project Source Files:
                $fileContext
                
                Provide a clear diagnosis, root cause, and concrete full-file patches for any files that need fixing or enhancement.
                Never use '..' or leading '/' in file paths.
            """.trimIndent()

            val response = withTimeout(60_000L) {
                diagnosisModel.generateContent(prompt)
            }
            val rawText = response.text?.trim() ?: throw IllegalStateException("AI returned an empty repair response.")
            val jsonText = stripJsonFences(rawText)
            val root = JSONObject(jsonText)
            val diagnosis = root.optString("diagnosis", "Analysis complete.").trim().ifEmpty { "Analysis complete." }
            val rootCause = root.optString("rootCause", "See diagnosis details.").trim().ifEmpty { "See diagnosis details." }
            val patchesArray = root.optJSONArray("patches")
            val dedupedPatches = linkedMapOf<String, AiFilePatch>()
            if (patchesArray != null) {
                for (i in 0 until patchesArray.length()) {
                    val obj = patchesArray.optJSONObject(i) ?: continue
                    val safePath = PathSecurityValidator.validateRelativePath(obj.optString("path", "")).getOrNull() ?: continue
                    val updatedContent = obj.optString("updatedContent", "")
                    dedupedPatches[safePath] = AiFilePatch(
                        path = safePath,
                        explanation = obj.optString("explanation", "Updated file"),
                        updatedContent = updatedContent
                    )
                }
            }
            Result.success(
                AiDiagnosisResult(
                    diagnosis = diagnosis,
                    rootCause = rootCause,
                    patches = dedupedPatches.values.toList()
                )
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "AI repair timed out", e)
            Result.failure(Exception("AI diagnosis timed out after 60 seconds. Please try again."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "AI repair failed", e)
            Result.failure(e)
        }
    }

    private fun stripJsonFences(raw: String): String {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("```")) return trimmed
        return trimmed
            .removePrefix("```json")
            .removePrefix("```JSON")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
    }

    private fun filePriority(path: String): Int {
        val lower = path.lowercase()
        return when {
            lower == "index.html" || lower == "package.json" || lower == "pubspec.yaml" ||
                lower == "app/build.gradle.kts" || lower == "build.gradle.kts" -> 0
            lower.endsWith("androidmanifest.xml") || lower == "lib/main.dart" || lower == "styles.css" || lower == "app.js" -> 1
            else -> 2
        }
    }

    fun streamCodeAnalysis(
        projectName: String,
        framework: ProjectFramework,
        files: List<ProjectFile>
    ): Flow<String> = flow {
        val summary = files.take(10).joinToString("\n\n") {
            "File: ${it.path}\n${it.content.take(2500)}"
        }
        val prompt = """
            Analyze this ${framework.displayName} project named "$projectName" for bugs, security risks, accessibility, and build readiness. Keep recommendations concise and actionable.
            
            $summary
        """.trimIndent()

        val accumulated = StringBuilder()
        withTimeout(60_000L) {
            analysisStreamModel.generateContentStream(prompt).collect { chunk ->
                val text = chunk.text.orEmpty()
                if (text.isNotEmpty()) {
                    accumulated.append(text)
                    emit(accumulated.toString())
                }
            }
        }
    }

    private companion object {
        const val TAG = "AiEngineRepo"
    }
}
