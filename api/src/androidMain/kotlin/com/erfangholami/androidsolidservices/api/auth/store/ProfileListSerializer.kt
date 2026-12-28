package com.erfangholami.androidsolidservices.api.auth.store

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.Serializer
import com.erfangholami.androidsolidservices.api.auth.ProfileList
import com.erfangholami.androidsolidservices.shared.telemetry.Telemetry
import com.erfangholami.androidsolidservices.shared.telemetry.TelemetryAttribute
import com.erfangholami.androidsolidservices.shared.util.PlatformLog
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Writes the accounts as encrypted JSON.
 *
 * The Android Keystore cannot always decrypt a file that is good. Thus the class counts the failures in a row,
 * and it says that the file is corrupt only after [FAILURE_LIMIT] of them. A process reads the file one time
 * for each count.
 *
 * @param failureCount the file that keeps the number of failures.
 */
internal class ProfileListSerializer(private val failureCount: File) : Serializer<ProfileList> {

    override val defaultValue: ProfileList get() = ProfileList()

    override suspend fun readFrom(input: InputStream): ProfileList {
        val bytes = input.readBytes()
        if (bytes.isEmpty()) return ProfileList()
        val json = decrypt(bytes)
        return try {
            Json.decodeFromString<ProfileList>(json)
        } catch (expected: IllegalArgumentException) {
            throw unreadable(expected.javaClass.simpleName)
        }
    }

    override suspend fun writeTo(t: ProfileList, output: OutputStream) {
        val bytes = KeystoreCipher.encrypt(Json.encodeToString(t).encodeToByteArray())
        output.write(bytes)
    }

    /** Returns the text of the file. A file from the first versions is a text without encryption. */
    private fun decrypt(bytes: ByteArray): String {
        val failure = try {
            return KeystoreCipher.decrypt(bytes).decodeToString().also { failureCount.delete() }
        } catch (e: Exception) {
            e
        }
        val type = failure.javaClass.simpleName
        if (bytes.first() == '{'.code.toByte()) {
            PlatformLog.warning(TAG, "Profile store decrypt failed ($type); parsing as legacy plaintext store")
            return bytes.decodeToString()
        }
        val strikes = countFailure()
        Telemetry.recordException(
            failure,
            TelemetryAttribute.OPERATION to "solid.auth.profile_store",
            "auth_error" to "store_decrypt_failed",
            "strikes" to strikes.toString(),
        )
        if (strikes >= FAILURE_LIMIT) {
            failureCount.delete()
            throw CorruptionException("Profile store undecryptable after $strikes reads", failure)
        }
        PlatformLog.warning(
            TAG,
            "Profile store decrypt failed (strike $strikes/$FAILURE_LIMIT, $type); treating as transient and " +
                "keeping the file",
            failure,
        )
        throw IOException("Profile store temporarily unreadable (decrypt strike $strikes/$FAILURE_LIMIT)", failure)
    }

    /** The message of [cause] can show a part of the file, and thus a token. Therefore only its type goes on. */
    private fun unreadable(type: String): CorruptionException {
        val failure = CorruptionException("Unable to read profiles ($type)")
        PlatformLog.error(TAG, "Profile store unparseable; conceding corruption so the store is quarantined", failure)
        Telemetry.recordException(
            failure,
            TelemetryAttribute.OPERATION to "solid.auth.profile_store",
            "auth_error" to "store_corrupt",
        )
        return failure
    }

    private fun countFailure(): Int = try {
        val count = (failureCount.takeIf { it.exists() }?.readText()?.trim()?.toIntOrNull() ?: 0) + 1
        failureCount.writeText(count.toString())
        count
    } catch (_: IOException) {
        1
    }

    private companion object {
        const val TAG = "Authenticator"
        const val FAILURE_LIMIT = 3
    }
}
