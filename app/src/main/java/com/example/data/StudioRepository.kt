package com.example.data

import android.content.Context
import com.example.R
import com.example.model.CharacterProfile
import com.example.model.DirectorMessage
import com.example.model.JobStatus
import com.example.model.MovieProject
import com.example.model.MovieScene
import com.example.model.ProductionJob
import com.example.model.ProjectStatus
import com.example.model.SceneStatus
import com.example.model.UserProfile
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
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
import org.json.JSONArray
import org.json.JSONObject

class StudioRepository(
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

    suspend fun ensureUserProfile(displayName: String, language: String): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Unauthenticated"))
        val path = "users/$uid"
        return try {
            val snap = userDoc(uid).get().await()
            if (!snap.exists()) {
                val profile = UserProfile(
                    userId = uid,
                    displayName = displayName.ifBlank { "Director" },
                    language = if (language == "en") "en" else "ar",
                    preferredEngineId = "gemini_motion",
                    dailyAiCalls = 0L
                )
                userDoc(uid).set(profile.toCreateMap()).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    fun observeUserProfile(userId: String): Flow<UserProfile?> = flow {
        if (userId.isBlank()) {
            emit(null)
            return@flow
        }
        val path = "users/$userId"
        emitAll(
            userDoc(userId).snapshots()
                .map { snap ->
                    if (!snap.exists()) null
                    else snap.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    val ex = fsErr ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(ex, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    suspend fun incrementDailyAiCalls(): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Unauthenticated"))
        val path = "users/$uid"
        return try {
            userDoc(uid).update(
                mapOf(
                    "dailyAiCalls" to FieldValue.increment(1L),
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

    suspend fun updateUserLanguage(language: String): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Unauthenticated"))
        val path = "users/$uid"
        return try {
            userDoc(uid).update(
                mapOf(
                    "language" to if (language == "en") "en" else "ar",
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

    fun observeProjects(userId: String): Flow<List<MovieProject>> = flow {
        if (userId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "users/$userId/projects"
        emitAll(
            projectsCol(userId)
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(MovieProject::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    val ex = fsErr ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(ex, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun createProject(project: MovieProject): Result<String> {
        var path = "users/${auth.currentUser?.uid ?: "unauth"}/projects"
        return try {
            val uid = requireUserId()
            val ref = projectsCol(uid).document()
            path = ref.path
            ref.set(project.copy(userId = uid).toCreateMap()).await()
            Result.success(ref.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateProjectFields(
        projectId: String,
        fields: Map<String, Any>
    ): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauth"}/projects/$projectId"
        return try {
            val uid = requireUserId()
            require(projectId.isNotBlank()) { "projectId must not be blank" }
            val ref = projectDoc(uid, projectId)
            path = ref.path
            val payload = fields.toMutableMap().apply {
                this["updatedAt"] = FieldValue.serverTimestamp()
            }
            ref.update(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteProject(projectId: String): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauth"}/projects/$projectId"
        return try {
            val uid = requireUserId()
            require(projectId.isNotBlank())
            val pDoc = projectDoc(uid, projectId)
            path = pDoc.path
            // Clean subcollections first
            listOf("characters", "scenes", "chatMessages", "productionJobs").forEach { sub ->
                val docs = pDoc.collection(sub).get().await()
                if (!docs.isEmpty) {
                    val batch = db.batch()
                    docs.documents.forEach { batch.delete(it.reference) }
                    batch.commit().await()
                }
            }
            pDoc.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    fun observeCharacters(userId: String, projectId: String): Flow<List<CharacterProfile>> = flow {
        if (userId.isBlank() || projectId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "users/$userId/projects/$projectId/characters"
        emitAll(
            projectDoc(userId, projectId).collection("characters")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(CharacterProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    val ex = fsErr ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(ex, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun addCharacter(projectId: String, character: CharacterProfile): Result<String> {
        var path = "users/${auth.currentUser?.uid ?: "unauth"}/projects/$projectId/characters"
        return try {
            val uid = requireUserId()
            val col = projectDoc(uid, projectId).collection("characters")
            val ref = if (character.id.isNotBlank()) col.document(character.id) else col.document()
            path = ref.path
            ref.set(character.copy(userId = uid, projectId = projectId).toCreateMap()).await()
            Result.success(ref.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateCharacterFields(
        projectId: String,
        characterId: String,
        fields: Map<String, Any>
    ): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauth"}/projects/$projectId/characters/$characterId"
        return try {
            val uid = requireUserId()
            val ref = projectDoc(uid, projectId).collection("characters").document(characterId)
            path = ref.path
            val payload = fields.toMutableMap().apply {
                this["updatedAt"] = FieldValue.serverTimestamp()
            }
            ref.update(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    fun observeScenes(userId: String, projectId: String): Flow<List<MovieScene>> = flow {
        if (userId.isBlank() || projectId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "users/$userId/projects/$projectId/scenes"
        emitAll(
            projectDoc(userId, projectId).collection("scenes")
                .orderBy("orderIndex", Query.Direction.ASCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(MovieScene::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    val ex = fsErr ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(ex, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun addScene(projectId: String, scene: MovieScene): Result<String> {
        var path = "users/${auth.currentUser?.uid ?: "unauth"}/projects/$projectId/scenes"
        return try {
            val uid = requireUserId()
            val col = projectDoc(uid, projectId).collection("scenes")
            val ref = if (scene.id.isNotBlank()) col.document(scene.id) else col.document()
            path = ref.path
            ref.set(scene.copy(userId = uid, projectId = projectId).toCreateMap()).await()
            Result.success(ref.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateSceneFields(
        projectId: String,
        sceneId: String,
        fields: Map<String, Any>
    ): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauth"}/projects/$projectId/scenes/$sceneId"
        return try {
            val uid = requireUserId()
            val ref = projectDoc(uid, projectId).collection("scenes").document(sceneId)
            path = ref.path
            val payload = fields.toMutableMap().apply {
                this["updatedAt"] = FieldValue.serverTimestamp()
            }
            ref.update(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteScene(projectId: String, sceneId: String): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauth"}/projects/$projectId/scenes/$sceneId"
        return try {
            val uid = requireUserId()
            val ref = projectDoc(uid, projectId).collection("scenes").document(sceneId)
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

    suspend fun saveFullMoviePlan(
        projectId: String,
        projectUpdates: Map<String, Any>,
        characters: List<CharacterProfile>,
        scenes: List<MovieScene>
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Unauthenticated"))
        val path = "users/$uid/projects/$projectId"
        return try {
            val pDoc = projectDoc(uid, projectId)
            val batch = db.batch()
            val pPayload = projectUpdates.toMutableMap().apply {
                this["updatedAt"] = FieldValue.serverTimestamp()
            }
            batch.update(pDoc, pPayload)

            val charIdMap = mutableMapOf<String, String>()
            characters.forEach { c ->
                val cRef = pDoc.collection("characters").document()
                if (c.id.isNotBlank()) charIdMap[c.id] = cRef.id
                batch.set(cRef, c.copy(userId = uid, projectId = projectId).toCreateMap())
            }

            scenes.forEachIndexed { idx, s ->
                val sRef = pDoc.collection("scenes").document()
                val mappedChars = s.characterIds.map { cid -> charIdMap[cid] ?: cid }.take(10)
                batch.set(
                    sRef,
                    s.copy(
                        userId = uid,
                        projectId = projectId,
                        orderIndex = idx.toLong(),
                        characterIds = mappedChars
                    ).toCreateMap()
                )
            }
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    fun observeChatMessages(userId: String, projectId: String): Flow<List<DirectorMessage>> = flow {
        if (userId.isBlank() || projectId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "users/$userId/projects/$projectId/chatMessages"
        emitAll(
            projectDoc(userId, projectId).collection("chatMessages")
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(DirectorMessage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    val ex = fsErr ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(ex, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun addChatMessage(projectId: String, message: DirectorMessage): Result<String> {
        var path = "users/${auth.currentUser?.uid ?: "unauth"}/projects/$projectId/chatMessages"
        return try {
            val uid = requireUserId()
            val ref = projectDoc(uid, projectId).collection("chatMessages").document()
            path = ref.path
            ref.set(message.copy(userId = uid, projectId = projectId).toCreateMap()).await()
            Result.success(ref.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    fun observeProductionJobs(userId: String, projectId: String): Flow<List<ProductionJob>> = flow {
        if (userId.isBlank() || projectId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "users/$userId/projects/$projectId/productionJobs"
        emitAll(
            projectDoc(userId, projectId).collection("productionJobs")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(ProductionJob::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    val ex = fsErr ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(ex, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun createProductionJob(projectId: String, job: ProductionJob): Result<String> {
        var path = "users/${auth.currentUser?.uid ?: "unauth"}/projects/$projectId/productionJobs"
        return try {
            val uid = requireUserId()
            val ref = projectDoc(uid, projectId).collection("productionJobs").document()
            path = ref.path
            ref.set(job.copy(userId = uid, projectId = projectId).toCreateMap()).await()
            Result.success(ref.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateProductionJob(
        projectId: String,
        jobId: String,
        status: JobStatus,
        progress: Long,
        retryCount: Long,
        errorLog: String? = null
    ): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauth"}/projects/$projectId/productionJobs/$jobId"
        return try {
            val uid = requireUserId()
            val ref = projectDoc(uid, projectId).collection("productionJobs").document(jobId)
            path = ref.path
            val map = mutableMapOf<String, Any>(
                "status" to status.name,
                "progress" to progress.coerceIn(0L, 100L),
                "retryCount" to retryCount.coerceIn(0L, 10L),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (!errorLog.isNullOrBlank()) {
                map["errorLog"] = errorLog.take(1000)
            }
            ref.update(map).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    fun exportProjectBackupJson(
        project: MovieProject,
        characters: List<CharacterProfile>,
        scenes: List<MovieScene>
    ): String {
        val root = JSONObject()
        root.put("version", "SHADOW_VIDEO_AI_V99_BACKUP_V1")
        root.put("projectId", project.id)
        root.put("title", project.title)
        root.put("prompt", project.prompt)
        root.put("targetDurationSec", project.targetDurationSec)
        root.put("actualDurationSec", project.actualDurationSec)
        root.put("aspectRatio", project.aspectRatio)
        root.put("storyline", project.storyline)
        root.put("worldBuilding", project.worldBuilding)
        root.put("musicMood", project.musicMood)

        val charArr = JSONArray()
        characters.forEach { c ->
            charArr.put(JSONObject().apply {
                put("id", c.id)
                put("name", c.name)
                put("role", c.role)
                put("ageAppearance", c.ageAppearance)
                put("facialFeatures", c.facialFeatures)
                put("hairStyleColor", c.hairStyleColor)
                put("outfit", c.outfit)
                put("voiceStyle", c.voiceStyle)
                put("voicePitch", c.voicePitch)
                put("voiceRate", c.voiceRate)
                put("visualSeedPrompt", c.visualSeedPrompt)
            })
        }
        root.put("characters", charArr)

        val sceneArr = JSONArray()
        scenes.forEach { s ->
            sceneArr.put(JSONObject().apply {
                put("id", s.id)
                put("orderIndex", s.orderIndex)
                put("title", s.title)
                put("cinematicPrompt", s.cinematicPrompt)
                put("location", s.location)
                put("cameraMovement", s.cameraMovement)
                put("dialogue", s.dialogue)
                put("narration", s.narration)
                put("soundEffects", s.soundEffects)
                put("subtitleText", s.subtitleText)
                put("durationSec", s.durationSec)
                put("transitionType", s.transitionType)
                put("status", s.status)
            })
        }
        root.put("scenes", sceneArr)
        return root.toString(2)
    }
}
