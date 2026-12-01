package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.data.model.AiGeneratedFile
import com.example.data.model.AppProject
import com.example.data.model.AuditLogEntry
import com.example.data.model.BuildJob
import com.example.data.model.BuildStatus
import com.example.data.model.BuildTarget
import com.example.data.model.CheckpointFileSnapshot
import com.example.data.model.CheckpointReason
import com.example.data.model.PlanConfig
import com.example.data.model.PlanTier
import com.example.data.model.ProjectCheckpoint
import com.example.data.model.ProjectFile
import com.example.data.model.ProjectFramework
import com.example.data.model.UserAccount
import com.example.data.model.WorkerMode
import com.example.pipeline.BuildOutcome
import com.example.security.PathSecurityValidator
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class AppGeniusRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")

    fun currentBillingMonth(): String =
        SimpleDateFormat("yyyy-MM", Locale.US).format(Date())

    suspend fun ensureUserAccount(userId: String): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch." }
            val userDocRef = db.collection("users").document(uid)
            val snap = userDocRef.get().await()
            val currentMonth = currentBillingMonth()
            if (!snap.exists()) {
                val user = auth.currentUser
                val payload = mapOf(
                    "userId" to uid,
                    "displayName" to (user?.displayName?.take(100)?.ifBlank { "Builder" } ?: "Builder"),
                    "email" to (user?.email?.take(200) ?: ""),
                    "plan" to PlanTier.FREE.name,
                    "billingMonth" to currentMonth,
                    "apkBuildsUsed" to 0L,
                    "aabBuildsUsed" to 0L,
                    "webBuildsUsed" to 0L,
                    "aiRequestsUsed" to 0L,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                userDocRef.set(payload).await()
                logAudit(uid, "ACCOUNT_REGISTERED", "Initialized FREE tier account for $currentMonth")
            } else {
                val existingMonth = snap.getString("billingMonth").orEmpty()
                if (existingMonth != currentMonth) {
                    userDocRef.update(
                        mapOf(
                            "billingMonth" to currentMonth,
                            "apkBuildsUsed" to 0L,
                            "aabBuildsUsed" to 0L,
                            "webBuildsUsed" to 0L,
                            "aiRequestsUsed" to 0L,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    fun observeUserAccount(userId: String): Flow<UserAccount?> = flow {
        val uid = requireUserId()
        check(uid == userId)
        val path = "users/$uid"
        emitAll(
            db.collection("users").document(uid)
                .snapshots()
                .map { it.toObject(UserAccount::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    val fsErr = unwrapFirestoreError(error)
                    if (fsErr == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(fsErr ?: error, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    fun observePlanConfig(): Flow<PlanConfig> = flow {
        requireUserId()
        val path = "plan_configs/default"
        emitAll(
            db.collection("plan_configs").document("default")
                .snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        snap.toObject(PlanConfig::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: PlanConfig()
                    } else {
                        PlanConfig()
                    }
                }
                .catch { error ->
                    val fsErr = unwrapFirestoreError(error)
                    if (fsErr == null && error is CancellationException) throw error
                    // Fallback gracefully to default configurable quotas if admin config doc hasn't been seeded yet
                    if (fsErr?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                        handleFirestoreError(fsErr, OperationType.GET, path)
                        emit(PlanConfig())
                    } else {
                        throw error
                    }
                }
        )
    }

    suspend fun updatePlanConfig(config: PlanConfig): Result<Unit> {
        val path = "plan_configs/default"
        return try {
            val uid = requireUserId()
            val payload = mapOf(
                "freeApkQuota" to config.freeApkQuota.coerceIn(1L, 1000L),
                "freeAabQuota" to config.freeAabQuota.coerceIn(1L, 1000L),
                "freeWebQuota" to config.freeWebQuota.coerceIn(1L, 1000L),
                "freeAiQuota" to config.freeAiQuota.coerceIn(1L, 10000L),
                "premiumApkQuota" to config.premiumApkQuota.coerceIn(1L, 10000L),
                "premiumAabQuota" to config.premiumAabQuota.coerceIn(1L, 10000L),
                "premiumWebQuota" to config.premiumWebQuota.coerceIn(1L, 10000L),
                "premiumAiQuota" to config.premiumAiQuota.coerceIn(1L, 100000L),
                "updatedBy" to uid,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("plan_configs").document("default").set(payload).await()
            logAudit(uid, "ADMIN_QUOTA_UPDATE", "Updated default Free/Premium quota configuration")
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    fun observeProjects(userId: String): Flow<List<AppProject>> = flow {
        val uid = requireUserId()
        check(uid == userId)
        val path = "users/$uid/projects"
        emitAll(
            db.collection("users").document(uid).collection("projects")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snap -> snap.toObjects(AppProject::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    val fsErr = unwrapFirestoreError(error)
                    if (fsErr == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(fsErr ?: error, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeProjectFiles(userId: String, projectId: String): Flow<List<ProjectFile>> = flow {
        val uid = requireUserId()
        check(uid == userId)
        val path = "users/$uid/projects/$projectId/files"
        emitAll(
            db.collection("users").document(uid)
                .collection("projects").document(projectId)
                .collection("files")
                .orderBy("path", Query.Direction.ASCENDING)
                .snapshots()
                .map { snap -> snap.toObjects(ProjectFile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    val fsErr = unwrapFirestoreError(error)
                    if (fsErr == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(fsErr ?: error, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeCheckpoints(userId: String, projectId: String): Flow<List<ProjectCheckpoint>> = flow {
        val uid = requireUserId()
        check(uid == userId)
        val path = "users/$uid/projects/$projectId/checkpoints"
        emitAll(
            db.collection("users").document(uid)
                .collection("projects").document(projectId)
                .collection("checkpoints")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snap -> snap.toObjects(ProjectCheckpoint::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    val fsErr = unwrapFirestoreError(error)
                    if (fsErr == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(fsErr ?: error, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeBuilds(userId: String): Flow<List<BuildJob>> = flow {
        val uid = requireUserId()
        check(uid == userId)
        val path = "users/$uid/builds"
        emitAll(
            db.collection("users").document(uid).collection("builds")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snap -> snap.toObjects(BuildJob::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    val fsErr = unwrapFirestoreError(error)
                    if (fsErr == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(fsErr ?: error, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeAuditLogs(userId: String): Flow<List<AuditLogEntry>> = flow {
        val uid = requireUserId()
        check(uid == userId)
        val path = "users/$uid/audit_logs"
        emitAll(
            db.collection("users").document(uid).collection("audit_logs")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(30)
                .snapshots()
                .map { snap -> snap.toObjects(AuditLogEntry::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    val fsErr = unwrapFirestoreError(error)
                    if (fsErr == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(fsErr ?: error, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun createProjectWithFiles(
        name: String,
        description: String,
        prompt: String,
        framework: ProjectFramework,
        files: List<AiGeneratedFile>,
        incrementAiQuota: Boolean
    ): Result<String> {
        var path = "users/unauthenticated/projects"
        return try {
            val uid = requireUserId()
            val projectRef = db.collection("users").document(uid).collection("projects").document()
            val projectId = projectRef.id
            path = projectRef.path

            val safeFiles = files.mapNotNull { file ->
                PathSecurityValidator.validateRelativePath(file.path).getOrNull()?.let { safePath ->
                    file.copy(path = safePath)
                }
            }.associateBy { it.path }.values.take(100)

            if (incrementAiQuota) {
                ensureUserAccount(uid).getOrThrow()
            }

            val projectPayload = mapOf(
                "userId" to uid,
                "name" to name.trim().take(80).ifEmpty { "Untitled App" },
                "description" to description.trim().take(500),
                "prompt" to prompt.trim().take(4000),
                "framework" to framework.name,
                "fileCount" to safeFiles.size.toLong(),
                "lastBuildStatus" to BuildStatus.NONE.name,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            projectRef.set(projectPayload).await()

            try {
                val batch = db.batch()
                for (file in safeFiles) {
                    val fileRef = projectRef.collection("files").document()
                    batch.set(
                        fileRef,
                        mapOf(
                            "userId" to uid,
                            "projectId" to projectId,
                            "path" to file.path,
                            "language" to file.language.take(40).ifEmpty { "text" },
                            "content" to file.content.take(200_000),
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
                if (incrementAiQuota) {
                    val userRef = db.collection("users").document(uid)
                    batch.update(
                        userRef,
                        mapOf(
                            "aiRequestsUsed" to FieldValue.increment(1L),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
                batch.commit().await()
            } catch (e: Exception) {
                runCatching { projectRef.delete().await() }
                throw e
            }
            logAudit(uid, "PROJECT_CREATED", "Created '${name.take(40)}' (${framework.name}, ${safeFiles.size} files)")
            Result.success(projectId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun saveProjectFile(
        projectId: String,
        fileId: String?,
        rawPath: String,
        language: String,
        content: String
    ): Result<Unit> {
        var path = "users/unauthenticated/projects/$projectId/files"
        return try {
            val uid = requireUserId()
            val safePath = PathSecurityValidator.validateRelativePath(rawPath).getOrThrow()
            val filesCol = db.collection("users").document(uid)
                .collection("projects").document(projectId)
                .collection("files")

            if (fileId.isNullOrBlank()) {
                val duplicate = filesCol.whereEqualTo("path", safePath).limit(1).get().await()
                if (!duplicate.isEmpty) {
                    throw IllegalStateException("A file named '$safePath' already exists in this project.")
                }
                val newRef = filesCol.document()
                path = newRef.path
                newRef.set(
                    mapOf(
                        "userId" to uid,
                        "projectId" to projectId,
                        "path" to safePath,
                        "language" to language.trim().take(40).ifEmpty { "text" },
                        "content" to content.take(200_000),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                val allSnap = filesCol.get().await()
                db.collection("users").document(uid)
                    .collection("projects").document(projectId)
                    .update(
                        mapOf(
                            "fileCount" to allSnap.size().toLong(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
            } else {
                val docRef = filesCol.document(fileId)
                path = docRef.path
                docRef.update(
                    mapOf(
                        "path" to safePath,
                        "language" to language.trim().take(40).ifEmpty { "text" },
                        "content" to content.take(200_000),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                db.collection("users").document(uid)
                    .collection("projects").document(projectId)
                    .update("updatedAt", FieldValue.serverTimestamp())
                    .await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteProjectFile(projectId: String, fileId: String): Result<Unit> {
        var path = "users/unauthenticated/projects/$projectId/files/$fileId"
        return try {
            val uid = requireUserId()
            val projectRef = db.collection("users").document(uid).collection("projects").document(projectId)
            val fileRef = projectRef.collection("files").document(fileId)
            path = fileRef.path
            fileRef.delete().await()
            val count = projectRef.collection("files").get().await().size().toLong()
            projectRef.update(
                mapOf(
                    "fileCount" to count,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteProject(projectId: String): Result<Unit> {
        var path = "users/unauthenticated/projects/$projectId"
        return try {
            val uid = requireUserId()
            val projectRef = db.collection("users").document(uid).collection("projects").document(projectId)
            path = projectRef.path
            val files = projectRef.collection("files").get().await()
            val checkpoints = projectRef.collection("checkpoints").get().await()
            val batch = db.batch()
            files.documents.forEach { batch.delete(it.reference) }
            checkpoints.documents.forEach { batch.delete(it.reference) }
            batch.delete(projectRef)
            batch.commit().await()
            logAudit(uid, "PROJECT_DELETED", "Deleted project $projectId")
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun createCheckpoint(
        projectId: String,
        label: String,
        reason: CheckpointReason,
        files: List<ProjectFile>
    ): Result<String> {
        var path = "users/unauthenticated/projects/$projectId/checkpoints"
        return try {
            val uid = requireUserId()
            val cpRef = db.collection("users").document(uid)
                .collection("projects").document(projectId)
                .collection("checkpoints").document()
            path = cpRef.path
            var remainingBudget = 650_000
            val snapshots = files.take(50).map { f ->
                val allowedForFile = remainingBudget.coerceIn(0, 20_000)
                val boundedContent = f.content.take(allowedForFile)
                remainingBudget = (remainingBudget - boundedContent.length).coerceAtLeast(0)
                mapOf(
                    "path" to f.path,
                    "language" to f.language.take(40).ifEmpty { "text" },
                    "content" to boundedContent
                )
            }
            cpRef.set(
                mapOf(
                    "userId" to uid,
                    "projectId" to projectId,
                    "label" to label.trim().take(120).ifEmpty { "Checkpoint" },
                    "reason" to reason.name,
                    "files" to snapshots,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(cpRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun applyAiPatchesWithCheckpoint(
        projectId: String,
        currentFiles: List<ProjectFile>,
        patches: List<Pair<String, String>>,
        diagnosisSummary: String
    ): Result<Unit> {
        var path = "users/unauthenticated/projects/$projectId"
        return try {
            val uid = requireUserId()
            path = "users/$uid/projects/$projectId"
            val dedupedPatches = patches.mapNotNull { (rawPath, content) ->
                PathSecurityValidator.validateRelativePath(rawPath).getOrNull()?.let { it to content }
            }.toMap()
            require(dedupedPatches.isNotEmpty()) { "No valid file patches to apply." }

            ensureUserAccount(uid).getOrThrow()

            createCheckpoint(
                projectId = projectId,
                label = "Pre-AI Repair: ${diagnosisSummary.ifBlank { "Patch" }.take(60)}",
                reason = CheckpointReason.PRE_AI_REPAIR,
                files = currentFiles
            ).getOrThrow()

            val projectRef = db.collection("users").document(uid).collection("projects").document(projectId)
            val filesCol = projectRef.collection("files")
            val byPath = currentFiles.associateBy { it.path }

            for ((safePath, updatedContent) in dedupedPatches) {
                val existing = byPath[safePath]
                if (existing != null) {
                    filesCol.document(existing.id).update(
                        mapOf(
                            "content" to updatedContent.take(200_000),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                } else {
                    val lang = inferLanguageFromPath(safePath)
                    filesCol.document().set(
                        mapOf(
                            "userId" to uid,
                            "projectId" to projectId,
                            "path" to safePath,
                            "language" to lang,
                            "content" to updatedContent.take(200_000),
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }

            val totalFiles = filesCol.get().await().size().toLong()
            val batch = db.batch()
            batch.update(
                projectRef,
                mapOf(
                    "fileCount" to totalFiles,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.update(
                db.collection("users").document(uid),
                mapOf(
                    "aiRequestsUsed" to FieldValue.increment(1L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().await()
            logAudit(uid, "AI_PATCH_APPLIED", "Applied ${dedupedPatches.size} AI patch(es) to project $projectId")
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun rollbackToCheckpoint(
        projectId: String,
        checkpoint: ProjectCheckpoint,
        currentFiles: List<ProjectFile>
    ): Result<Unit> {
        var path = "users/unauthenticated/projects/$projectId"
        return try {
            val uid = requireUserId()
            val projectRef = db.collection("users").document(uid).collection("projects").document(projectId)
            path = projectRef.path
            val filesCol = projectRef.collection("files")
            val validRestores = checkpoint.files.mapNotNull { snap ->
                PathSecurityValidator.validateRelativePath(snap.path).getOrNull()?.let { safePath ->
                    snap to safePath
                }
            }.distinctBy { it.second }

            val batch = db.batch()
            currentFiles.forEach { f ->
                batch.delete(filesCol.document(f.id))
            }
            validRestores.forEach { (snap, safePath) ->
                batch.set(
                    filesCol.document(),
                    mapOf(
                        "userId" to uid,
                        "projectId" to projectId,
                        "path" to safePath,
                        "language" to snap.language.take(40).ifEmpty { "text" },
                        "content" to snap.content.take(200_000),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.update(
                projectRef,
                mapOf(
                    "fileCount" to validRestores.size.toLong(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().await()
            logAudit(uid, "CHECKPOINT_ROLLBACK", "Rolled back project $projectId to '${checkpoint.label}'")
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun createBuildJobWithQuotaCheck(
        project: AppProject,
        target: BuildTarget,
        workerMode: WorkerMode
    ): Result<BuildJob> {
        var path = "users/unauthenticated/builds"
        return try {
            val uid = requireUserId()
            val idempotencyKey = UUID.randomUUID().toString()
            val buildRef = db.collection("users").document(uid).collection("builds").document()
            path = buildRef.path
            val userRef = db.collection("users").document(uid)
            val configRef = db.collection("plan_configs").document("default")
            val projectRef = db.collection("users").document(uid).collection("projects").document(project.id)

            ensureUserAccount(uid).getOrThrow()
            val currentMonth = currentBillingMonth()

            // Check quota atomically in transaction before queuing (does NOT deduct yet!)
            db.runTransaction { tx ->
                val userSnap = tx.get(userRef)
                val cfgSnap = tx.get(configRef)
                val projectSnap = tx.get(projectRef)
                if (!userSnap.exists()) {
                    throw IllegalStateException("User profile is not initialized yet. Please retry.")
                }
                if (!projectSnap.exists()) {
                    throw IllegalStateException("Project no longer exists.")
                }
                val config = if (cfgSnap.exists()) {
                    cfgSnap.toObject(PlanConfig::class.java) ?: PlanConfig()
                } else {
                    PlanConfig()
                }
                val plan = PlanTier.fromRaw(userSnap.getString("plan"))
                val usedField = when (target) {
                    BuildTarget.APK -> "apkBuildsUsed"
                    BuildTarget.AAB -> "aabBuildsUsed"
                    BuildTarget.WEB -> "webBuildsUsed"
                }
                val docMonth = userSnap.getString("billingMonth").orEmpty()
                val used = if (docMonth == currentMonth) (userSnap.getLong(usedField) ?: 0L) else 0L
                val limit = when (plan) {
                    PlanTier.FREE -> when (target) {
                        BuildTarget.APK -> config.freeApkQuota
                        BuildTarget.AAB -> config.freeAabQuota
                        BuildTarget.WEB -> config.freeWebQuota
                    }
                    PlanTier.PREMIUM -> when (target) {
                        BuildTarget.APK -> config.premiumApkQuota
                        BuildTarget.AAB -> config.premiumAabQuota
                        BuildTarget.WEB -> config.premiumWebQuota
                    }
                }
                if (used >= limit) {
                    throw IllegalStateException(
                        "Monthly ${target.label} quota reached ($used / $limit on ${plan.name} plan)."
                    )
                }

                tx.set(
                    buildRef,
                    mapOf(
                        "userId" to uid,
                        "projectId" to project.id,
                        "projectName" to project.name.take(80).ifEmpty { "Untitled App" },
                        "framework" to project.framework,
                        "target" to target.name,
                        "status" to BuildStatus.QUEUED.name,
                        "idempotencyKey" to idempotencyKey,
                        "workerMode" to workerMode.name,
                        "logs" to "[QUEUED] Build queued for ${project.name} (${target.label})\n",
                        "artifactSizeBytes" to 0L,
                        "quotaDeducted" to false,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                tx.update(
                    projectRef,
                    mapOf(
                        "lastBuildStatus" to BuildStatus.QUEUED.name,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }.await()

            val created = BuildJob(
                id = buildRef.id,
                userId = uid,
                projectId = project.id,
                projectName = project.name,
                framework = project.framework,
                target = target.name,
                status = BuildStatus.QUEUED.name,
                idempotencyKey = idempotencyKey,
                workerMode = workerMode.name,
                logs = "[QUEUED] Build queued for ${project.name} (${target.label})\n",
                quotaDeducted = false
            )
            logAudit(uid, "BUILD_QUEUED", "Queued ${target.name} build for ${project.name}")
            Result.success(created)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateBuildProgress(
        buildId: String,
        projectId: String,
        status: BuildStatus,
        workerMode: WorkerMode,
        logs: String
    ): Result<Unit> {
        var path = "users/unauthenticated/builds/$buildId"
        return try {
            val uid = requireUserId()
            val buildRef = db.collection("users").document(uid).collection("builds").document(buildId)
            val projectRef = db.collection("users").document(uid).collection("projects").document(projectId)
            path = buildRef.path
            val batch = db.batch()
            batch.update(
                buildRef,
                mapOf(
                    "status" to status.name,
                    "workerMode" to workerMode.name,
                    "logs" to logs.take(100_000),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.update(
                projectRef,
                mapOf(
                    "lastBuildStatus" to status.name,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun finalizeBuildOutcome(
        buildJob: BuildJob,
        outcome: BuildOutcome
    ): Result<Unit> {
        var path = "users/unauthenticated/builds/${buildJob.id}"
        return try {
            val uid = requireUserId()
            val buildRef = db.collection("users").document(uid).collection("builds").document(buildJob.id)
            val projectRef = db.collection("users").document(uid).collection("projects").document(buildJob.projectId)
            val userRef = db.collection("users").document(uid)
            path = buildRef.path

            val deductQuota = outcome.finalStatus == BuildStatus.COMPLETED
            val currentMonth = currentBillingMonth()

            db.runTransaction { tx ->
                val buildSnap = tx.get(buildRef)
                val projectSnap = tx.get(projectRef)
                val userSnap = tx.get(userRef)
                if (!buildSnap.exists()) {
                    return@runTransaction
                }
                val alreadyDeducted = buildSnap.getBoolean("quotaDeducted") ?: false
                val existingStatus = BuildStatus.fromRaw(buildSnap.getString("status"))
                if (existingStatus.isTerminal) {
                    return@runTransaction
                }

                val existingLogs = buildSnap.getString("logs").orEmpty()
                val resolvedLogs = if (outcome.finalStatus == BuildStatus.CANCELLED && existingLogs.length > outcome.logs.length) {
                    val cancelNote = "[CANCELLED] Build cancelled by user. Quota not deducted."
                    if (existingLogs.contains(cancelNote)) existingLogs else "${existingLogs.trimEnd()}\n$cancelNote"
                } else {
                    outcome.logs
                }

                val buildUpdates = mutableMapOf<String, Any>(
                    "status" to outcome.finalStatus.name,
                    "workerMode" to outcome.workerMode.name,
                    "logs" to resolvedLogs.take(100_000),
                    "artifactSizeBytes" to outcome.artifactSizeBytes.coerceAtLeast(0L),
                    "quotaDeducted" to (deductQuota || alreadyDeducted),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (outcome.errorSummary.isNotBlank()) {
                    buildUpdates["errorSummary"] = outcome.errorSummary.take(2000)
                }
                if (outcome.artifactName.isNotBlank()) {
                    buildUpdates["artifactName"] = outcome.artifactName.take(160)
                }
                if (outcome.artifactLocalPath.isNotBlank()) {
                    buildUpdates["artifactLocalPath"] = outcome.artifactLocalPath.take(400)
                }
                if (outcome.artifactDownloadUrl.isNotBlank()) {
                    buildUpdates["artifactDownloadUrl"] = outcome.artifactDownloadUrl.take(500)
                }
                if (outcome.artifactSha256.isNotBlank()) {
                    buildUpdates["artifactSha256"] = outcome.artifactSha256.take(128)
                }

                tx.update(buildRef, buildUpdates)
                if (projectSnap.exists()) {
                    tx.update(
                        projectRef,
                        mapOf(
                            "lastBuildStatus" to outcome.finalStatus.name,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }

                if (deductQuota && !alreadyDeducted && userSnap.exists()) {
                    val usedField = when (buildJob.targetType) {
                        BuildTarget.APK -> "apkBuildsUsed"
                        BuildTarget.AAB -> "aabBuildsUsed"
                        BuildTarget.WEB -> "webBuildsUsed"
                    }
                    val docMonth = userSnap.getString("billingMonth").orEmpty()
                    if (docMonth == currentMonth) {
                        tx.update(
                            userRef,
                            mapOf(
                                usedField to FieldValue.increment(1L),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                    } else {
                        tx.update(
                            userRef,
                            mapOf(
                                "billingMonth" to currentMonth,
                                "apkBuildsUsed" to if (buildJob.targetType == BuildTarget.APK) 1L else 0L,
                                "aabBuildsUsed" to if (buildJob.targetType == BuildTarget.AAB) 1L else 0L,
                                "webBuildsUsed" to if (buildJob.targetType == BuildTarget.WEB) 1L else 0L,
                                "aiRequestsUsed" to 0L,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                    }
                }
            }.await()

            logAudit(
                uid,
                "BUILD_${outcome.finalStatus.name}",
                "Build ${buildJob.id} (${buildJob.target}) finished with ${outcome.finalStatus.name}; quotaDeducted=$deductQuota"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    private suspend fun logAudit(uid: String, action: String, detail: String) {
        try {
            db.collection("users").document(uid).collection("audit_logs").document()
                .set(
                    mapOf(
                        "userId" to uid,
                        "action" to action.take(80),
                        "detail" to detail.take(500),
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                ).await()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Best-effort audit write; primary operation already succeeded
        }
    }

    private fun inferLanguageFromPath(path: String): String {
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

    private fun unwrapFirestoreError(error: Throwable): FirebaseFirestoreException? =
        generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
}
