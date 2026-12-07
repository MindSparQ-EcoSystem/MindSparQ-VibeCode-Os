package com.example.data

import android.content.Context
import com.example.R
import com.example.core.OperationType
import com.example.core.handleFirestoreError
import com.example.model.AgentMessage
import com.example.model.AgentRole
import com.example.model.ContextMemoryItem
import com.example.model.DevProject
import com.example.model.GeminiModelOption
import com.example.model.InteractionMode
import com.example.model.MemoryCategory
import com.example.model.MessageRole
import com.example.model.PlatformType
import com.example.model.ProjectFile
import com.example.model.UserProfile
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class ProjectRepository(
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

    private fun userDoc(uid: String) = db.collection("users").document(uid)
    private fun projectsCol(uid: String) = userDoc(uid).collection("projects")
    private fun projectDoc(uid: String, projectId: String) = projectsCol(uid).document(projectId)

    // --- User Profile ---

    fun observeUserProfile(userId: String): Flow<UserProfile?> = flow {
        val path = "users/$userId"
        emitAll(
            userDoc(userId).snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        snap.toObject(
                            UserProfile::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    } else null
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val ex = firestoreError ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(ex, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    suspend fun ensureUserProfile(
        displayName: String,
        email: String?,
        photoUrl: String?
    ): Result<Unit> {
        var path = "users/unauthenticated"
        return try {
            val uid = requireUserId()
            val ref = userDoc(uid)
            path = ref.path
            val snap = ref.get().await()
            val cleanName = displayName.trim().ifBlank { "Developer" }.take(80)
            if (!snap.exists()) {
                val payload = mapOf(
                    "userId" to uid,
                    "displayName" to cleanName,
                    "email" to email?.take(160),
                    "photoUrl" to photoUrl?.take(500),
                    "preferredModel" to GeminiModelOption.AUTO_FAST.modelId,
                    "tokensSavedTotal" to 0L,
                    "tokensUsedTotal" to 0L,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                ref.set(payload).await()
            } else {
                val update = mapOf(
                    "displayName" to cleanName,
                    "email" to email?.take(160),
                    "photoUrl" to photoUrl?.take(500),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                ref.update(update).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun updatePreferredModel(modelId: String): Result<Unit> {
        var path = "users/unauthenticated"
        return try {
            val uid = requireUserId()
            val validated = modelId.trim().ifBlank { GeminiModelOption.AUTO_FAST.modelId }.take(140)
            val ref = userDoc(uid)
            path = ref.path
            ref.update(
                mapOf(
                    "preferredModel" to validated,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun recordTokenMetrics(tokensUsedDelta: Long, tokensSavedDelta: Long): Result<Unit> {
        var path = "users/unauthenticated"
        return try {
            val uid = requireUserId()
            val ref = userDoc(uid)
            path = ref.path
            ref.update(
                mapOf(
                    "tokensUsedTotal" to FieldValue.increment(tokensUsedDelta.coerceAtLeast(0L)),
                    "tokensSavedTotal" to FieldValue.increment(tokensSavedDelta.coerceAtLeast(0L)),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // --- Projects ---

    fun observeProjects(userId: String): Flow<List<DevProject>> = flow {
        val path = "users/$userId/projects"
        emitAll(
            projectsCol(userId).snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        DevProject::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val ex = firestoreError ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(ex, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun createProject(
        name: String,
        description: String,
        platformType: PlatformType,
        techStack: String,
        memorySummary: String,
        architectureRules: String,
        starterFiles: List<Triple<String, String, String>> = emptyList(),
        starterMemories: List<Triple<MemoryCategory, String, String>> = emptyList()
    ): Result<String> {
        var path = "users/unauthenticated/projects"
        return try {
            val uid = requireUserId()
            val cleanName = name.trim().ifBlank { "Untitled App" }.take(80)
            val cleanDesc = description.trim().take(500)
            val cleanStack = techStack.trim().ifBlank { platformType.defaultStack }.take(160)
            val cleanMem = memorySummary.trim().take(4000)
            val cleanRules = architectureRules.trim().take(2000)

            val fullTokens = starterFiles.sumOf { ContextMemoryEngine.estimateTokens(it.third) }
            val memTokens = ContextMemoryEngine.estimateTokens(cleanMem + "\n" + cleanRules) +
                starterMemories.sumOf { ContextMemoryEngine.estimateTokens(it.third) }

            val projRef = projectsCol(uid).document()
            path = projRef.path
            val projectId = projRef.id

            val projectPayload = mapOf(
                "userId" to uid,
                "name" to cleanName,
                "description" to cleanDesc,
                "platformType" to platformType.name,
                "techStack" to cleanStack,
                "memorySummary" to cleanMem,
                "architectureRules" to cleanRules,
                "estimatedFullTokens" to fullTokens,
                "compressedMemoryTokens" to memTokens,
                "fileCount" to starterFiles.size.toLong(),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            projRef.set(projectPayload).await()

            for ((filePath, lang, content) in starterFiles) {
                val fileRef = projRef.collection("files").document()
                val summary = ContextMemoryEngine.generateHeuristicFileSummary(filePath, content)
                fileRef.set(
                    mapOf(
                        "userId" to uid,
                        "projectId" to projectId,
                        "path" to filePath.trim().take(240),
                        "language" to lang.trim().ifBlank { "text" }.take(40),
                        "content" to content.take(200000),
                        "summary" to summary.take(600),
                        "tokenEstimate" to ContextMemoryEngine.estimateTokens(content),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            for ((category, title, fact) in starterMemories) {
                val memRef = projRef.collection("memories").document()
                memRef.set(
                    mapOf(
                        "userId" to uid,
                        "projectId" to projectId,
                        "category" to category.name,
                        "title" to title.trim().ifBlank { "Memory" }.take(120),
                        "fact" to fact.trim().take(1200),
                        "pinned" to true,
                        "tokenCost" to ContextMemoryEngine.estimateTokens(fact).coerceAtMost(10000L),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            Result.success(projectId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateProjectGithubLink(
        projectId: String,
        owner: String?,
        repo: String?,
        branch: String?
    ): Result<Unit> {
        var path = "users/unauthenticated/projects/$projectId"
        return try {
            val uid = requireUserId()
            require(projectId.isNotBlank()) { "projectId must not be blank" }
            val ref = projectDoc(uid, projectId)
            path = ref.path
            val payload = mapOf(
                "githubOwner" to owner?.trim()?.ifBlank { null }?.take(100),
                "githubRepo" to repo?.trim()?.ifBlank { null }?.take(100),
                "githubBranch" to (branch?.trim()?.ifBlank { "main" } ?: "main").take(80),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            ref.update(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateProjectMemoryDigest(
        projectId: String,
        memorySummary: String,
        architectureRules: String,
        estimatedFullTokens: Long,
        compressedMemoryTokens: Long,
        fileCount: Long
    ): Result<Unit> {
        var path = "users/unauthenticated/projects/$projectId"
        return try {
            val uid = requireUserId()
            require(projectId.isNotBlank()) { "projectId must not be blank" }
            val ref = projectDoc(uid, projectId)
            path = ref.path
            ref.update(
                mapOf(
                    "memorySummary" to memorySummary.trim().take(4000),
                    "architectureRules" to architectureRules.trim().take(2000),
                    "estimatedFullTokens" to estimatedFullTokens.coerceAtLeast(0L),
                    "compressedMemoryTokens" to compressedMemoryTokens.coerceAtLeast(0L),
                    "fileCount" to fileCount.coerceIn(0L, 500L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteProject(projectId: String): Result<Unit> {
        var path = "users/unauthenticated/projects/$projectId"
        return try {
            val uid = requireUserId()
            require(projectId.isNotBlank()) { "projectId must not be blank" }
            val ref = projectDoc(uid, projectId)
            path = ref.path
            ref.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- Project Files ---

    fun observeProjectFiles(userId: String, projectId: String): Flow<List<ProjectFile>> = flow {
        val path = "users/$userId/projects/$projectId/files"
        emitAll(
            projectDoc(userId, projectId).collection("files").snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ProjectFile::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedBy { it.path.lowercase() }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val ex = firestoreError ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(ex, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun upsertProjectFile(
        projectId: String,
        existingFileId: String?,
        filePath: String,
        language: String,
        content: String,
        summary: String? = null
    ): Result<String> {
        var docPath = "users/unauthenticated/projects/$projectId/files"
        return try {
            val uid = requireUserId()
            require(projectId.isNotBlank()) { "projectId must not be blank" }
            val cleanPath = filePath.trim().ifBlank { "untitled.txt" }.take(240)
            val cleanLang = language.trim().ifBlank {
                ContextMemoryEngine.inferLanguageFromPath(cleanPath)
            }.take(40)
            val cleanContent = content.take(200000)
            val cleanSummary = (summary?.trim()?.ifBlank { null }
                ?: ContextMemoryEngine.generateHeuristicFileSummary(cleanPath, cleanContent)).take(600)
            val tokens = ContextMemoryEngine.estimateTokens(cleanContent)

            val filesCol = projectDoc(uid, projectId).collection("files")
            if (!existingFileId.isNullOrBlank()) {
                val ref = filesCol.document(existingFileId)
                docPath = ref.path
                ref.update(
                    mapOf(
                        "path" to cleanPath,
                        "language" to cleanLang,
                        "content" to cleanContent,
                        "summary" to cleanSummary,
                        "tokenEstimate" to tokens,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                Result.success(existingFileId)
            } else {
                val ref = filesCol.document()
                docPath = ref.path
                ref.set(
                    mapOf(
                        "userId" to uid,
                        "projectId" to projectId,
                        "path" to cleanPath,
                        "language" to cleanLang,
                        "content" to cleanContent,
                        "summary" to cleanSummary,
                        "tokenEstimate" to tokens,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                Result.success(ref.id)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteProjectFile(projectId: String, fileId: String): Result<Unit> {
        var docPath = "users/unauthenticated/projects/$projectId/files/$fileId"
        return try {
            val uid = requireUserId()
            val ref = projectDoc(uid, projectId).collection("files").document(fileId)
            docPath = ref.path
            ref.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    // --- Context Memory Items ---

    fun observeProjectMemories(userId: String, projectId: String): Flow<List<ContextMemoryItem>> = flow {
        val path = "users/$userId/projects/$projectId/memories"
        emitAll(
            projectDoc(userId, projectId).collection("memories").snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ContextMemoryItem::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedWith(
                        compareByDescending<ContextMemoryItem> { it.pinned }
                            .thenByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val ex = firestoreError ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(ex, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun addMemoryItem(
        projectId: String,
        category: MemoryCategory,
        title: String,
        fact: String,
        pinned: Boolean = true
    ): Result<String> {
        var docPath = "users/unauthenticated/projects/$projectId/memories"
        return try {
            val uid = requireUserId()
            val cleanTitle = title.trim().ifBlank { "Project Fact" }.take(120)
            val cleanFact = fact.trim().ifBlank { return Result.failure(IllegalArgumentException("Memory fact cannot be empty")) }.take(1200)
            val ref = projectDoc(uid, projectId).collection("memories").document()
            docPath = ref.path
            ref.set(
                mapOf(
                    "userId" to uid,
                    "projectId" to projectId,
                    "category" to category.name,
                    "title" to cleanTitle,
                    "fact" to cleanFact,
                    "pinned" to pinned,
                    "tokenCost" to ContextMemoryEngine.estimateTokens(cleanFact).coerceAtMost(10000L),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(ref.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun toggleMemoryPin(projectId: String, memoryId: String, pinned: Boolean): Result<Unit> {
        var docPath = "users/unauthenticated/projects/$projectId/memories/$memoryId"
        return try {
            val uid = requireUserId()
            val ref = projectDoc(uid, projectId).collection("memories").document(memoryId)
            docPath = ref.path
            ref.update(
                mapOf(
                    "pinned" to pinned,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteMemoryItem(projectId: String, memoryId: String): Result<Unit> {
        var docPath = "users/unauthenticated/projects/$projectId/memories/$memoryId"
        return try {
            val uid = requireUserId()
            val ref = projectDoc(uid, projectId).collection("memories").document(memoryId)
            docPath = ref.path
            ref.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    // --- Agent Messages ---

    fun observeProjectMessages(userId: String, projectId: String): Flow<List<AgentMessage>> = flow {
        val path = "users/$userId/projects/$projectId/messages"
        emitAll(
            projectDoc(userId, projectId).collection("messages").snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        AgentMessage::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedBy { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val ex = firestoreError ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(ex, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun addAgentMessage(
        projectId: String,
        role: MessageRole,
        agentRole: AgentRole,
        mode: InteractionMode,
        content: String,
        modelUsed: String,
        tokensUsed: Long,
        tokensSaved: Long,
        appliedFilePath: String? = null
    ): Result<String> {
        var docPath = "users/unauthenticated/projects/$projectId/messages"
        return try {
            val uid = requireUserId()
            val cleanContent = content.trim().ifBlank { "(empty)" }.take(60000)
            val ref = projectDoc(uid, projectId).collection("messages").document()
            docPath = ref.path
            val payload = mapOf(
                "userId" to uid,
                "projectId" to projectId,
                "role" to role.name,
                "agentRole" to agentRole.name,
                "mode" to mode.name,
                "content" to cleanContent,
                "modelUsed" to modelUsed.take(80),
                "tokensUsed" to tokensUsed.coerceAtLeast(0L),
                "tokensSaved" to tokensSaved.coerceAtLeast(0L),
                "appliedFilePath" to appliedFilePath?.trim()?.ifBlank { null }?.take(240),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            ref.set(payload).await()
            Result.success(ref.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun markMessageApplied(
        projectId: String,
        messageId: String,
        appliedFilePath: String
    ): Result<Unit> {
        var docPath = "users/unauthenticated/projects/$projectId/messages/$messageId"
        return try {
            val uid = requireUserId()
            val ref = projectDoc(uid, projectId).collection("messages").document(messageId)
            docPath = ref.path
            ref.update(
                mapOf(
                    "appliedFilePath" to appliedFilePath.take(240),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }
}
