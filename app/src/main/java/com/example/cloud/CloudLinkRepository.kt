package com.example.cloud

import android.content.Context
import android.os.Build
import android.util.Log
import com.example.R
import com.example.model.VeloConstants
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentReference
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
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.tasks.await
import org.json.JSONObject

enum class CloudOp {
    JOIN, UPDATE, LISTEN, LEAVE
}

data class CloudCommand(
    val seq: Long,
    val action: String,
    val valueMs: Long,
    val timestampMs: Long
)

/**
 * Pure Kotlin builders matching the exact Velo Firestore `/users/{uid}/linkSessions/{pin}` schema
 * (NO extra fields, NO `id`, strict size/range bounds).
 */
object CloudPayloadBuilder {
    const val MAX_PHONE_NAME = 100
    const val MAX_ART_BASE64 = 80_000
    const val MAX_POLYLINE = 60_000
    const val MAX_CHAT_MESSAGE = 1_000
    const val MAX_SETTING_VALUE = 200

    fun buildPhoneName(): String {
        val raw = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
        return raw.ifBlank { "Android" }.take(MAX_PHONE_NAME)
    }

    fun buildMediaMap(
        title: String,
        artist: String,
        album: String,
        positionMs: Long,
        durationMs: Long,
        playing: Boolean,
        speed: Float,
        sourceApp: String,
        artBase64: String?,
        timestampMs: Long
    ): Map<String, Any> {
        val raw = linkedMapOf<String, Any?>(
            "title" to title.take(200),
            "artist" to artist.take(200),
            "album" to album.take(200),
            "positionMs" to positionMs.coerceAtLeast(0L),
            "durationMs" to durationMs.coerceAtLeast(0L),
            "playing" to playing,
            "speed" to speed.toDouble().coerceAtLeast(0.0),
            "sourceApp" to sourceApp.take(200),
            "artBase64" to artBase64?.takeIf { it.isNotEmpty() && it.length <= MAX_ART_BASE64 },
            "timestampMs" to timestampMs
        )
        return raw.filterValues { it != null }.mapValues { it.value!! }
    }

    fun buildGpsMap(
        latitude: Double,
        longitude: Double,
        speedKmh: Float,
        accuracyMeters: Int,
        timestampMs: Long
    ): Map<String, Any> {
        return linkedMapOf(
            "latitude" to latitude.coerceIn(-90.0, 90.0),
            "longitude" to longitude.coerceIn(-180.0, 180.0),
            "speedKmh" to speedKmh.toDouble().coerceAtLeast(0.0),
            "accuracyMeters" to accuracyMeters.coerceAtLeast(0),
            "timestampMs" to timestampMs
        )
    }

    fun buildBatteryMap(
        percent: Int,
        charging: Boolean,
        pluggedSource: String,
        temperatureC: Float,
        timestampMs: Long
    ): Map<String, Any> {
        return linkedMapOf(
            "percent" to percent.coerceIn(0, 100),
            "charging" to charging,
            "pluggedSource" to pluggedSource.take(32),
            "temperatureC" to temperatureC.toDouble(),
            "timestampMs" to timestampMs
        )
    }

    fun buildRouteMap(
        destinationName: String,
        destLat: Double,
        destLon: Double,
        originLat: Double?,
        originLon: Double?,
        originName: String?,
        distanceMeters: Double,
        durationSeconds: Double,
        routeIndex: Int,
        label: String,
        polyline: String,
        clear: Boolean,
        timestampMs: Long
    ): Map<String, Any> {
        val raw = linkedMapOf<String, Any?>(
            "destinationName" to destinationName.take(200),
            "destLat" to destLat.coerceIn(-90.0, 90.0),
            "destLon" to destLon.coerceIn(-180.0, 180.0),
            "originLat" to originLat?.coerceIn(-90.0, 90.0),
            "originLon" to originLon?.coerceIn(-180.0, 180.0),
            "originName" to originName?.takeIf { it.isNotBlank() }?.take(200),
            "distanceMeters" to distanceMeters.coerceAtLeast(0.0),
            "durationSeconds" to durationSeconds.coerceAtLeast(0.0),
            "routeIndex" to routeIndex.coerceAtLeast(0),
            "label" to label.take(64),
            "polyline" to polyline.take(MAX_POLYLINE),
            "clear" to clear,
            "timestampMs" to timestampMs
        )
        return raw.filterValues { it != null }.mapValues { it.value!! }
    }

    fun buildChatMap(
        id: String,
        app: String,
        sender: String,
        message: String,
        timestampMs: Long
    ): Map<String, Any> {
        return linkedMapOf(
            "id" to id.take(200),
            "app" to app.take(64),
            "sender" to sender.take(120),
            "message" to message.take(MAX_CHAT_MESSAGE),
            "timestampMs" to timestampMs
        )
    }

    fun buildSettingMap(
        seq: Long,
        key: String,
        value: String,
        timestampMs: Long
    ): Map<String, Any> {
        return linkedMapOf(
            "seq" to seq,
            "key" to key.take(64),
            "value" to value.take(MAX_SETTING_VALUE),
            "timestampMs" to timestampMs
        )
    }

    fun parseCommand(rawMap: Map<*, *>?): CloudCommand? {
        if (rawMap == null) return null
        val seq = (rawMap["seq"] as? Number)?.toLong() ?: return null
        val action = (rawMap["action"] as? String)?.trim().orEmpty()
        if (action.isEmpty()) return null
        val valueMs = (rawMap["valueMs"] as? Number)?.toLong() ?: 0L
        val timestampMs = (rawMap["timestampMs"] as? Number)?.toLong() ?: 0L
        return CloudCommand(seq = seq, action = action, valueMs = valueMs, timestampMs = timestampMs)
    }
}

class CloudLinkRepository(
    private val context: Context
) {
    private val auth get() = Firebase.auth

    private fun resolveDatabaseId(explicitDbId: String?): String {
        val cleaned = explicitDbId?.trim().orEmpty()
        if (cleaned.isNotEmpty()) return cleaned
        return try {
            context.applicationContext.getString(R.string.velo_firestore_database_id)
                .ifBlank { VeloConstants.CLOUD_DATABASE_ID }
        } catch (_: Exception) {
            VeloConstants.CLOUD_DATABASE_ID
        }
    }

    // MANDATORY: Always pass the named database ID explicitly; never use parameterless Firebase.firestore
    private fun getDb(databaseId: String?): FirebaseFirestore {
        return FirebaseFirestore.getInstance(resolveDatabaseId(databaseId))
    }

    private fun requireUserId(): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Inicia sesión con Google para usar el enlace en la nube.")
    }

    private fun sessionDoc(pin: String, databaseId: String?): DocumentReference {
        val uid = requireUserId()
        require(VeloQrPayload.isValidPin(pin)) { "El PIN debe tener exactamente 6 dígitos." }
        return getDb(databaseId)
            .collection("users")
            .document(uid)
            .collection("linkSessions")
            .document(pin.trim())
    }

    suspend fun joinSession(
        pin: String,
        databaseId: String?,
        phoneName: String = CloudPayloadBuilder.buildPhoneName()
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/linkSessions/$pin"
        return try {
            val docRef = sessionDoc(pin, databaseId)
            docPath = docRef.path
            val payload = mapOf(
                "phoneActive" to true,
                "phoneName" to phoneName.take(CloudPayloadBuilder.MAX_PHONE_NAME),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.update(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, CloudOp.JOIN, docPath)
            Result.failure(e)
        }
    }

    suspend fun leaveSession(pin: String, databaseId: String?): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/linkSessions/$pin"
        return try {
            if (auth.currentUser?.uid.isNullOrBlank() || !VeloQrPayload.isValidPin(pin)) {
                return Result.success(Unit)
            }
            val docRef = sessionDoc(pin, databaseId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "phoneActive" to false,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, CloudOp.LEAVE, docPath)
            Result.failure(e)
        }
    }

    suspend fun publishMapField(
        pin: String,
        databaseId: String?,
        fieldName: String,
        fieldMap: Map<String, Any>
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/linkSessions/$pin"
        return try {
            val docRef = sessionDoc(pin, databaseId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    fieldName to fieldMap,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, CloudOp.UPDATE, docPath)
            Result.failure(e)
        }
    }

    fun observeCommands(pin: String, databaseId: String?): Flow<CloudCommand> = flow {
        val uid = requireUserId()
        val docRef = sessionDoc(pin, databaseId)
        val path = docRef.path
        emitAll(
            docRef.snapshots()
                .mapNotNull { snapshot: DocumentSnapshot ->
                    if (!snapshot.exists()) return@mapNotNull null
                    val raw = snapshot.get("command") as? Map<*, *>
                    CloudPayloadBuilder.parseCommand(raw)
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(firestoreError ?: error, CloudOp.LISTEN, path)
                    }
                    throw error
                }
        )
    }

    private fun handleFirestoreError(error: Throwable, operation: CloudOp, path: String) {
        val payload = try {
            JSONObject().apply {
                put("error", error.message ?: error.javaClass.simpleName)
                put("operationType", operation.name)
                put("path", path)
                put("uid", auth.currentUser?.uid ?: "null")
            }.toString()
        } catch (_: Exception) {
            "Cloud error [$operation] $path: ${error.message}"
        }
        Log.e(TAG, payload)
    }

    companion object {
        private const val TAG = "VeloCloud"
    }
}
