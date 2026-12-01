package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class PlanTier {
    FREE,
    PREMIUM;

    companion object {
        fun fromRaw(raw: String?): PlanTier =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: FREE
    }
}

enum class ProjectFramework(
    val displayName: String,
    val shortBadge: String,
    val supportedTargets: Set<BuildTarget>,
    val limitationSummary: String
) {
    HTML_CSS_JS(
        displayName = "HTML / CSS / JS",
        shortBadge = "Web",
        supportedTargets = setOf(BuildTarget.WEB),
        limitationSummary = "Builds & previews natively on-device as a verified Web bundle. APK/AAB requires wrapping via Capacitor/Cordova on a remote worker."
    ),
    ANDROID_GRADLE(
        displayName = "Android Gradle",
        shortBadge = "Android",
        supportedTargets = setOf(BuildTarget.APK, BuildTarget.AAB),
        limitationSummary = "Targets Android APK & AAB via Gradle assembleRelease/bundleRelease on an isolated Android build worker."
    ),
    FLUTTER(
        displayName = "Flutter",
        shortBadge = "Flutter",
        supportedTargets = setOf(BuildTarget.APK, BuildTarget.AAB, BuildTarget.WEB),
        limitationSummary = "Cross-platform Flutter adapter. APK, AAB, and Web builds run on isolated Flutter workers; iOS IPA requires macOS/Xcode worker (Premium)."
    ),
    REACT(
        displayName = "React",
        shortBadge = "React",
        supportedTargets = setOf(BuildTarget.WEB),
        limitationSummary = "Builds production Web bundles via Node/Vite on isolated Web workers. Native APK/AAB is not supported without a mobile wrapper."
    ),
    UNSUPPORTED(
        displayName = "Unsupported",
        shortBadge = "Unsupported",
        supportedTargets = emptySet(),
        limitationSummary = "Project structure did not match Flutter, HTML/CSS/JS, React, or Android Gradle adapters."
    );

    companion object {
        fun fromRaw(raw: String?): ProjectFramework =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: UNSUPPORTED
    }
}

enum class BuildTarget(val label: String, val extension: String) {
    APK("Android APK", "apk"),
    AAB("Android AAB", "aab"),
    WEB("Web Build", "zip");

    companion object {
        fun fromRaw(raw: String?): BuildTarget =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: WEB
    }
}

enum class BuildStatus(val label: String, val isTerminal: Boolean) {
    NONE("No builds", false),
    QUEUED("Queued", false),
    PREPARING("Preparing", false),
    INSTALLING_DEPENDENCIES("Installing dependencies", false),
    COMPILING("Compiling", false),
    TESTING("Testing", false),
    VALIDATING("Validating", false),
    UPLOADING_ARTIFACT("Uploading artifact", false),
    COMPLETED("Completed", true),
    FAILED("Failed", true),
    CANCELLED("Cancelled", true);

    companion object {
        fun fromRaw(raw: String?): BuildStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: NONE
    }
}

enum class WorkerMode(val label: String) {
    LOCAL_WEB_BUNDLER("On-Device Web Bundler"),
    REMOTE_WORKER("Remote Build Worker");

    companion object {
        fun fromRaw(raw: String?): WorkerMode =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: LOCAL_WEB_BUNDLER
    }
}

enum class CheckpointReason(val label: String) {
    PRE_AI_REPAIR("Before AI Repair"),
    PRE_AI_EDIT("Before AI Edit"),
    MANUAL("Manual Checkpoint");

    companion object {
        fun fromRaw(raw: String?): CheckpointReason =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: MANUAL
    }
}

@Keep
@IgnoreExtraProperties
data class UserAccount(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val email: String = "",
    val plan: String = PlanTier.FREE.name,
    val billingMonth: String = "",
    val apkBuildsUsed: Long = 0L,
    val aabBuildsUsed: Long = 0L,
    val webBuildsUsed: Long = 0L,
    val aiRequestsUsed: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val planTier: PlanTier get() = PlanTier.fromRaw(plan)
}

@Keep
@IgnoreExtraProperties
data class PlanConfig(
    @DocumentId val id: String = "",
    val freeApkQuota: Long = 3L,
    val freeAabQuota: Long = 3L,
    val freeWebQuota: Long = 10L,
    val freeAiQuota: Long = 25L,
    val premiumApkQuota: Long = 50L,
    val premiumAabQuota: Long = 50L,
    val premiumWebQuota: Long = 200L,
    val premiumAiQuota: Long = 500L,
    val updatedBy: String = "",
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class QuotaSummary(
    val planTier: PlanTier,
    val billingMonth: String,
    val apkUsed: Long,
    val apkLimit: Long,
    val aabUsed: Long,
    val aabLimit: Long,
    val webUsed: Long,
    val webLimit: Long,
    val aiUsed: Long,
    val aiLimit: Long
) {
    fun remainingFor(target: BuildTarget): Long = when (target) {
        BuildTarget.APK -> (apkLimit - apkUsed).coerceAtLeast(0L)
        BuildTarget.AAB -> (aabLimit - aabUsed).coerceAtLeast(0L)
        BuildTarget.WEB -> (webLimit - webUsed).coerceAtLeast(0L)
    }

    fun limitFor(target: BuildTarget): Long = when (target) {
        BuildTarget.APK -> apkLimit
        BuildTarget.AAB -> aabLimit
        BuildTarget.WEB -> webLimit
    }

    fun usedFor(target: BuildTarget): Long = when (target) {
        BuildTarget.APK -> apkUsed
        BuildTarget.AAB -> aabUsed
        BuildTarget.WEB -> webUsed
    }

    val aiRemaining: Long get() = (aiLimit - aiUsed).coerceAtLeast(0L)
}

@Keep
@IgnoreExtraProperties
data class AppProject(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val description: String = "",
    val prompt: String = "",
    val framework: String = ProjectFramework.HTML_CSS_JS.name,
    val fileCount: Long = 0L,
    val lastBuildStatus: String = BuildStatus.NONE.name,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val frameworkType: ProjectFramework get() = ProjectFramework.fromRaw(framework)
    val buildStatusType: BuildStatus get() = BuildStatus.fromRaw(lastBuildStatus)
}

@Keep
@IgnoreExtraProperties
data class ProjectFile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val projectId: String = "",
    val path: String = "",
    val language: String = "text",
    val content: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CheckpointFileSnapshot(
    val path: String = "",
    val language: String = "text",
    val content: String = ""
)

@Keep
@IgnoreExtraProperties
data class ProjectCheckpoint(
    @DocumentId val id: String = "",
    val userId: String = "",
    val projectId: String = "",
    val label: String = "",
    val reason: String = CheckpointReason.MANUAL.name,
    val files: List<CheckpointFileSnapshot> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null
) {
    val reasonType: CheckpointReason get() = CheckpointReason.fromRaw(reason)
}

@Keep
@IgnoreExtraProperties
data class BuildJob(
    @DocumentId val id: String = "",
    val userId: String = "",
    val projectId: String = "",
    val projectName: String = "",
    val framework: String = ProjectFramework.HTML_CSS_JS.name,
    val target: String = BuildTarget.WEB.name,
    val status: String = BuildStatus.QUEUED.name,
    val idempotencyKey: String = "",
    val workerMode: String = WorkerMode.LOCAL_WEB_BUNDLER.name,
    val logs: String = "",
    val errorSummary: String = "",
    val artifactName: String = "",
    val artifactLocalPath: String = "",
    val artifactDownloadUrl: String = "",
    val artifactSha256: String = "",
    val artifactSizeBytes: Long = 0L,
    val quotaDeducted: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val frameworkType: ProjectFramework get() = ProjectFramework.fromRaw(framework)
    val targetType: BuildTarget get() = BuildTarget.fromRaw(target)
    val statusType: BuildStatus get() = BuildStatus.fromRaw(status)
    val workerModeType: WorkerMode get() = WorkerMode.fromRaw(workerMode)
}

@Keep
@IgnoreExtraProperties
data class AuditLogEntry(
    @DocumentId val id: String = "",
    val userId: String = "",
    val action: String = "",
    val detail: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

data class AiGeneratedFile(
    val path: String,
    val language: String,
    val content: String
)

data class AiGeneratedProject(
    val name: String,
    val description: String,
    val framework: ProjectFramework,
    val files: List<AiGeneratedFile>
)

data class AiFilePatch(
    val path: String,
    val explanation: String,
    val updatedContent: String
)

data class AiDiagnosisResult(
    val diagnosis: String,
    val rootCause: String,
    val patches: List<AiFilePatch>
)

data class AdapterValidationResult(
    val detectedFramework: ProjectFramework,
    val isValidForTarget: Boolean,
    val diagnostics: List<String>,
    val blockingErrors: List<String>
)
