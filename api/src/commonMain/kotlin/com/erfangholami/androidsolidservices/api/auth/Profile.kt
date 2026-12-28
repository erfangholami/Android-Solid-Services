package com.erfangholami.androidsolidservices.api.auth

import com.erfangholami.androidsolidservices.api.auth.implementation.OidcSession
import com.erfangholami.androidsolidservices.shared.model.profile.UserInfo
import com.erfangholami.androidsolidservices.shared.model.profile.WebId
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.descriptors.element
import kotlinx.serialization.encoding.CompositeDecoder
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.encoding.decodeStructure
import kotlinx.serialization.encoding.encodeStructure
import kotlinx.serialization.json.Json

/** All accounts of this device, with their WebIDs as the keys. */
@Serializable
internal data class ProfileList(val profiles: Map<String, Profile> = emptyMap())

/**
 * All that the library knows about one account.
 *
 * @property session the tokens of the account, and what the library needs to renew them.
 * @property userInfo the identity that the provider confirmed, or `null` before the end of the sign-in.
 * @property webId the profile of the user, or `null` before the end of the sign-in.
 * @property dpopKeyId the id of the key that signs the DPoP proofs of this account. `null` belongs to an
 *   account from before these ids: it uses the one key that such accounts share.
 */
@Serializable(with = ProfileSerializer::class)
internal data class Profile(
    val session: OidcSession = OidcSession(),
    val userInfo: UserInfo? = null,
    val webId: WebId? = null,
    val dpopKeyId: String? = null,
)

/**
 * Writes a [Profile] as four texts. An empty text stands for `null`.
 *
 * This form is a contract with the files that the versions before this one wrote.
 */
internal object ProfileSerializer : KSerializer<Profile> {

    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("Profile") {
        element<String>("authState")
        element<String>("userInfo")
        element<String>("webId")
        element<String>("dpopKeyId")
    }

    override fun serialize(encoder: Encoder, value: Profile) {
        encoder.encodeStructure(descriptor) {
            encodeStringElement(descriptor, SESSION, value.session.toJson())
            encodeStringElement(descriptor, USER_INFO, value.userInfo?.let { Json.encodeToString(it) }.orEmpty())
            encodeStringElement(descriptor, WEB_ID, WebId.writeToString(value.webId).orEmpty())
            encodeStringElement(descriptor, KEY_ID, value.dpopKeyId.orEmpty())
        }
    }

    override fun deserialize(decoder: Decoder): Profile {
        val texts = Array(descriptor.elementsCount) { "" }
        decoder.decodeStructure(descriptor) {
            while (true) {
                val index = decodeElementIndex(descriptor)
                if (index == CompositeDecoder.DECODE_DONE) break
                texts[index] = decodeStringElement(descriptor, index)
            }
        }
        fun <T> read(index: Int, parse: (String) -> T): T? = texts[index].ifEmpty { null }?.let(parse)
        return Profile(
            session = read(SESSION) { OidcSession.fromJson(it) } ?: OidcSession(),
            userInfo = read(USER_INFO) { Json.decodeFromString<UserInfo>(it) },
            webId = read(WEB_ID) { WebId.readFromString(it) },
            dpopKeyId = read(KEY_ID) { it },
        )
    }

    private const val SESSION = 0
    private const val USER_INFO = 1
    private const val WEB_ID = 2
    private const val KEY_ID = 3
}
