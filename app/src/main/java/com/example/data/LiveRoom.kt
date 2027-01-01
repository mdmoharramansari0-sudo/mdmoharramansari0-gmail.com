package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import java.security.SecureRandom
import java.util.Locale

enum class RoomStatus {
    WAITING,
    CONNECTING,
    LIVE,
    CLOSED;

    companion object {
        fun fromRaw(raw: String?): RoomStatus =
            entries.firstOrNull { it.name == raw } ?: WAITING
    }
}

enum class CameraFacing {
    BACK,
    FRONT;

    companion object {
        fun fromRaw(raw: String?): CameraFacing =
            entries.firstOrNull { it.name == raw } ?: BACK
    }

    fun toggled(): CameraFacing = if (this == BACK) FRONT else BACK
}

@Keep
@IgnoreExtraProperties
data class LiveRoom(
    @DocumentId val id: String = "",
    val monitorUid: String = "",
    val cameraConnected: Boolean = false,
    val label: String = "Room Cam",
    val status: String = RoomStatus.WAITING.name,
    val cameraFacing: String = CameraFacing.BACK.name,
    val audioEnabled: Boolean = true,
    val videoEnabled: Boolean = true,
    val offerSdp: String? = null,
    val offerType: String? = null,
    val answerSdp: String? = null,
    val answerType: String? = null,
    val offerCandidates: List<String> = emptyList(),
    val answerCandidates: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val parsedStatus: RoomStatus get() = RoomStatus.fromRaw(status)
    val parsedFacing: CameraFacing get() = CameraFacing.fromRaw(cameraFacing)
}

object LinkCodeUtils {
    private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    const val CODE_LENGTH = 12
    const val PUBLIC_BASE_URL = "https://livecam.app/cam/"
    const val DEEP_LINK_PREFIX = "livecam://cam/"
    private val CODE_REGEX = Regex("^[A-Z0-9]{12}$")
    private val EMBEDDED_REGEX =
        Regex("(?:livecam://cam/|https?://[^\\s/]+/cam/)([A-Za-z0-9]{12})")
    private val random = SecureRandom()

    fun generateRoomCode(): String {
        val sb = StringBuilder(CODE_LENGTH)
        repeat(CODE_LENGTH) {
            sb.append(ALPHABET[random.nextInt(ALPHABET.length)])
        }
        return sb.toString()
    }

    fun buildShareLink(roomCode: String): String =
        "$PUBLIC_BASE_URL${roomCode.uppercase(Locale.US)}"

    fun buildDeepLink(roomCode: String): String =
        "$DEEP_LINK_PREFIX${roomCode.uppercase(Locale.US)}"

    /**
     * Accepts raw 12-char code, deep link ("livecam://cam/<code>"),
     * or web link ("https://livecam.app/cam/<code>").
     */
    fun extractRoomCode(rawInput: String?): String? {
        if (rawInput.isNullOrBlank()) return null
        val trimmed = rawInput.trim()
        val match = EMBEDDED_REGEX.find(trimmed)
        if (match != null) {
            return match.groupValues[1].uppercase(Locale.US)
        }
        val normalized = trimmed.uppercase(Locale.US).replace("-", "").replace(" ", "")
        return if (CODE_REGEX.matches(normalized)) normalized else null
    }
}
