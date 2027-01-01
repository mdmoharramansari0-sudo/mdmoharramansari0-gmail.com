package com.example.data

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.firestoreSettings
import com.google.firebase.firestore.memoryCacheSettings
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class LiveRoomRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        createMemoryOnlyFirestore(context.applicationContext.getString(R.string.firestore_database_id))
    )

    private fun requireMonitorUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("Please sign in with Google on your Monitor phone.")
    }

    private fun rooms() = db.collection(COLLECTION_LIVE_ROOMS)

    // --- MONITOR (SIGNED-IN WITH GOOGLE) OPERATIONS ---

    fun observeMonitorRooms(monitorUid: String): Flow<List<LiveRoom>> = flow {
        require(monitorUid.isNotBlank()) { "Monitor UID must not be blank" }
        val path = "$COLLECTION_LIVE_ROOMS?monitorUid=$monitorUid"
        emitAll(
            rooms()
                .whereEqualTo("monitorUid", monitorUid)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        LiveRoom::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending {
                        it.updatedAt?.toDate()?.time ?: it.createdAt?.toDate()?.time ?: 0L
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == monitorUid) {
                        handleFirestoreError(firestoreError ?: error, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun createMonitorLink(rawLabel: String): Result<LiveRoom> {
        val cleanLabel = rawLabel.trim().ifEmpty { "Room Cam" }.take(40)
        val roomId = LinkCodeUtils.generateRoomCode()
        val docPath = "$COLLECTION_LIVE_ROOMS/$roomId"
        return try {
            val uid = requireMonitorUserId()
            val payload = mapOf(
                "monitorUid" to uid,
                "cameraConnected" to false,
                "label" to cleanLabel,
                "status" to RoomStatus.WAITING.name,
                "cameraFacing" to CameraFacing.BACK.name,
                "audioEnabled" to true,
                "videoEnabled" to true,
                "offerCandidates" to emptyList<String>(),
                "answerCandidates" to emptyList<String>(),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            rooms().document(roomId).set(payload).await()
            Result.success(
                LiveRoom(
                    id = roomId,
                    monitorUid = uid,
                    cameraConnected = false,
                    label = cleanLabel,
                    status = RoomStatus.WAITING.name
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun monitorPostAnswer(roomId: String, sdp: String): Result<Unit> {
        val docPath = "$COLLECTION_LIVE_ROOMS/$roomId"
        return try {
            requireMonitorUserId()
            rooms().document(roomId).update(
                mapOf(
                    "answerSdp" to sdp.take(32000),
                    "answerType" to "answer",
                    "status" to RoomStatus.LIVE.name,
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

    suspend fun monitorAddAnswerCandidate(roomId: String, serializedCandidate: String): Result<Unit> {
        val docPath = "$COLLECTION_LIVE_ROOMS/$roomId"
        return try {
            requireMonitorUserId()
            rooms().document(roomId).update(
                mapOf(
                    "answerCandidates" to FieldValue.arrayUnion(serializedCandidate.take(2048)),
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

    suspend fun monitorUpdateControls(
        roomId: String,
        cameraFacing: CameraFacing? = null,
        audioEnabled: Boolean? = null,
        videoEnabled: Boolean? = null
    ): Result<Unit> {
        val docPath = "$COLLECTION_LIVE_ROOMS/$roomId"
        return try {
            requireMonitorUserId()
            val updates = mutableMapOf<String, Any>(
                "updatedAt" to FieldValue.serverTimestamp()
            )
            cameraFacing?.let { updates["cameraFacing"] = it.name }
            audioEnabled?.let { updates["audioEnabled"] = it }
            videoEnabled?.let { updates["videoEnabled"] = it }
            rooms().document(roomId).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun monitorResetToWaiting(roomId: String): Result<Unit> {
        val docPath = "$COLLECTION_LIVE_ROOMS/$roomId"
        return try {
            requireMonitorUserId()
            rooms().document(roomId).update(
                mapOf(
                    "cameraConnected" to false,
                    "status" to RoomStatus.WAITING.name,
                    "offerSdp" to FieldValue.delete(),
                    "offerType" to FieldValue.delete(),
                    "answerSdp" to FieldValue.delete(),
                    "answerType" to FieldValue.delete(),
                    "offerCandidates" to emptyList<String>(),
                    "answerCandidates" to emptyList<String>(),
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

    suspend fun deleteRoom(roomId: String): Result<Unit> {
        val docPath = "$COLLECTION_LIVE_ROOMS/$roomId"
        return try {
            requireMonitorUserId()
            rooms().document(roomId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    // --- SHARED SINGLE-DOC OBSERVER (USED BY MONITOR & NO-SIGN-IN CAMERA WITH SECRET 12-CHAR LINK) ---

    fun observeRoom(roomId: String): Flow<LiveRoom?> = flow {
        val path = "$COLLECTION_LIVE_ROOMS/$roomId"
        emitAll(
            rooms().document(roomId)
                .snapshots()
                .map { snapshot ->
                    if (!snapshot.exists()) null
                    else snapshot.toObject(
                        LiveRoom::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    handleFirestoreError(firestoreError ?: error, OperationType.GET, path)
                    throw error
                }
        )
    }

    // --- CAMERA PHONE (NO SIGN-IN NEEDED — USES 12-CHAR SECRET LINK CODE) ---

    suspend fun cameraFetchRoom(roomId: String): Result<LiveRoom> {
        val docPath = "$COLLECTION_LIVE_ROOMS/$roomId"
        return try {
            val snap = rooms().document(roomId).get().await()
            if (!snap.exists()) {
                return Result.failure(NoSuchElementException("Link not found or already ended."))
            }
            val room = snap.toObject(
                LiveRoom::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ) ?: return Result.failure(IllegalStateException("Invalid link data."))
            if (room.parsedStatus == RoomStatus.CLOSED) {
                return Result.failure(IllegalStateException("This live link has been closed."))
            }
            Result.success(room)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, docPath)
            Result.failure(e)
        }
    }

    suspend fun cameraPostOffer(roomId: String, sdp: String): Result<Unit> {
        val docPath = "$COLLECTION_LIVE_ROOMS/$roomId"
        return try {
            rooms().document(roomId).update(
                mapOf(
                    "cameraConnected" to true,
                    "status" to RoomStatus.CONNECTING.name,
                    "offerSdp" to sdp.take(32000),
                    "offerType" to "offer",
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

    suspend fun cameraAddOfferCandidate(roomId: String, serializedCandidate: String): Result<Unit> {
        val docPath = "$COLLECTION_LIVE_ROOMS/$roomId"
        return try {
            rooms().document(roomId).update(
                mapOf(
                    "offerCandidates" to FieldValue.arrayUnion(serializedCandidate.take(2048)),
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

    suspend fun cameraUpdateControls(
        roomId: String,
        cameraFacing: CameraFacing? = null,
        audioEnabled: Boolean? = null,
        videoEnabled: Boolean? = null,
        status: RoomStatus? = null
    ): Result<Unit> {
        val docPath = "$COLLECTION_LIVE_ROOMS/$roomId"
        return try {
            val updates = mutableMapOf<String, Any>(
                "updatedAt" to FieldValue.serverTimestamp()
            )
            cameraFacing?.let { updates["cameraFacing"] = it.name }
            audioEnabled?.let { updates["audioEnabled"] = it }
            videoEnabled?.let { updates["videoEnabled"] = it }
            status?.let { updates["status"] = it.name }
            rooms().document(roomId).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun cameraDisconnect(roomId: String): Result<Unit> {
        val docPath = "$COLLECTION_LIVE_ROOMS/$roomId"
        return try {
            rooms().document(roomId).update(
                mapOf(
                    "cameraConnected" to false,
                    "status" to RoomStatus.WAITING.name,
                    "offerSdp" to FieldValue.delete(),
                    "offerType" to FieldValue.delete(),
                    "offerCandidates" to emptyList<String>(),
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

    companion object {
        const val COLLECTION_LIVE_ROOMS = "live_rooms"

        fun createMemoryOnlyFirestore(databaseId: String): FirebaseFirestore {
            val instance = FirebaseFirestore.getInstance(databaseId)
            runCatching {
                instance.firestoreSettings = firestoreSettings {
                    setLocalCacheSettings(memoryCacheSettings {})
                }
            }
            return instance
        }
    }
}
