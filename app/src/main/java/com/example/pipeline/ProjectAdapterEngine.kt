package com.example.pipeline

import com.example.data.model.AdapterValidationResult
import com.example.data.model.BuildTarget
import com.example.data.model.ProjectFile
import com.example.data.model.ProjectFramework
import com.example.security.PathSecurityValidator

object ProjectAdapterEngine {

    fun detectFramework(files: List<ProjectFile>): ProjectFramework {
        val paths = files.map { it.path.lowercase() }.toSet()
        return when {
            paths.any { it == "pubspec.yaml" || it.endsWith("/pubspec.yaml") } -> ProjectFramework.FLUTTER
            paths.any {
                it == "build.gradle.kts" || it == "build.gradle" ||
                    it == "app/build.gradle.kts" || it == "app/build.gradle"
            } -> ProjectFramework.ANDROID_GRADLE
            paths.any { it == "package.json" } -> ProjectFramework.REACT
            paths.any { it == "index.html" || it.endsWith(".html") } -> ProjectFramework.HTML_CSS_JS
            else -> ProjectFramework.UNSUPPORTED
        }
    }

    fun validateForBuild(
        declaredFramework: ProjectFramework,
        target: BuildTarget,
        files: List<ProjectFile>
    ): AdapterValidationResult {
        val diagnostics = mutableListOf<String>()
        val blockingErrors = mutableListOf<String>()

        if (files.isEmpty()) {
            blockingErrors.add("Project contains zero files. Generate or add source files before building.")
            return AdapterValidationResult(
                detectedFramework = declaredFramework,
                isValidForTarget = false,
                diagnostics = diagnostics,
                blockingErrors = blockingErrors
            )
        }

        // Security scan: path traversal and oversize checks
        for (file in files) {
            val pathCheck = PathSecurityValidator.validateRelativePath(file.path)
            if (pathCheck.isFailure) {
                blockingErrors.add("Security scan blocked unsafe path '${file.path}': ${pathCheck.exceptionOrNull()?.message}")
            }
            if (file.content.length > 200_000) {
                blockingErrors.add("File '${file.path}' exceeds 200KB per-file source limit.")
            }
        }

        val detected = detectFramework(files)
        val effectiveFramework = if (detected != ProjectFramework.UNSUPPORTED) detected else declaredFramework
        diagnostics.add("Detected adapter: ${effectiveFramework.displayName}")

        if (effectiveFramework == ProjectFramework.UNSUPPORTED) {
            blockingErrors.add(
                "Unsupported project structure. Supported adapters: Flutter (pubspec.yaml), Android Gradle (build.gradle.kts + AndroidManifest.xml), React (package.json), and HTML/CSS/JS (index.html)."
            )
        } else if (target !in effectiveFramework.supportedTargets) {
            blockingErrors.add(
                "${effectiveFramework.displayName} does not support ${target.label} directly. Supported targets for ${effectiveFramework.displayName}: ${
                    effectiveFramework.supportedTargets.joinToString(", ") { it.label }
                }."
            )
        }

        val pathsLower = files.map { it.path.lowercase() }
        when (effectiveFramework) {
            ProjectFramework.HTML_CSS_JS -> {
                val indexFile = files.firstOrNull { it.path.equals("index.html", ignoreCase = true) }
                if (indexFile == null) {
                    blockingErrors.add("Missing required entry file 'index.html' at project root.")
                } else {
                    if (!indexFile.content.contains("<html", ignoreCase = true) &&
                        !indexFile.content.contains("<!doctype", ignoreCase = true)
                    ) {
                        diagnostics.add("Warning: index.html has no <!DOCTYPE html> or <html> tag; wrapping may be needed.")
                    }
                    diagnostics.add("Verified entrypoint: index.html (${indexFile.content.length} chars)")
                }
            }

            ProjectFramework.ANDROID_GRADLE -> {
                if (pathsLower.none { it.endsWith("androidmanifest.xml") }) {
                    blockingErrors.add("Missing AndroidManifest.xml in Android Gradle project.")
                }
                if (pathsLower.none { it.endsWith("build.gradle.kts") || it.endsWith("build.gradle") }) {
                    blockingErrors.add("Missing build.gradle.kts or build.gradle.")
                }
                if (pathsLower.none { it.endsWith(".kt") || it.endsWith(".java") }) {
                    diagnostics.add("Warning: no Kotlin or Java source files found.")
                }
            }

            ProjectFramework.FLUTTER -> {
                if (pathsLower.none { it.endsWith("pubspec.yaml") }) {
                    blockingErrors.add("Missing pubspec.yaml in Flutter project.")
                }
                if (pathsLower.none { it.endsWith("lib/main.dart") }) {
                    blockingErrors.add("Missing lib/main.dart entrypoint in Flutter project.")
                }
            }

            ProjectFramework.REACT -> {
                val pkg = files.firstOrNull { it.path.equals("package.json", ignoreCase = true) }
                if (pkg == null) {
                    blockingErrors.add("Missing package.json in React project.")
                } else if (!pkg.content.contains("\"react\"")) {
                    diagnostics.add("Warning: package.json does not explicitly declare 'react' dependency.")
                }
                if (pathsLower.none { it.endsWith("index.html") }) {
                    diagnostics.add("Warning: no index.html found for Vite/React web entry.")
                }
            }

            ProjectFramework.UNSUPPORTED -> Unit
        }

        return AdapterValidationResult(
            detectedFramework = effectiveFramework,
            isValidForTarget = blockingErrors.isEmpty(),
            diagnostics = diagnostics,
            blockingErrors = blockingErrors
        )
    }
}
