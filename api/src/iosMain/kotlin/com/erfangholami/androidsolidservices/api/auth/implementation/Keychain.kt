package com.erfangholami.androidsolidservices.api.auth.implementation

import com.erfangholami.androidsolidservices.api.transport.toByteArray
import kotlinx.cinterop.CPointed
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.value
import platform.CoreFoundation.CFDictionaryRef
import platform.CoreFoundation.CFRetain
import platform.CoreFoundation.CFStringRef
import platform.CoreFoundation.CFTypeRef
import platform.CoreFoundation.CFTypeRefVar
import platform.CoreFoundation.kCFBooleanTrue
import platform.Foundation.CFBridgingRelease
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.timeIntervalSinceReferenceDate
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.SecItemUpdate
import platform.Security.SecKeyRef
import platform.Security.errSecInteractionNotAllowed
import platform.Security.errSecItemNotFound
import platform.Security.errSecSuccess
import platform.Security.kSecAttrAccessible
import platform.Security.kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrApplicationTag
import platform.Security.kSecAttrCreationDate
import platform.Security.kSecAttrIsPermanent
import platform.Security.kSecAttrKeyClass
import platform.Security.kSecAttrKeyClassPrivate
import platform.Security.kSecAttrLabel
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecClassKey
import platform.Security.kSecMatchLimit
import platform.Security.kSecMatchLimitAll
import platform.Security.kSecReturnAttributes
import platform.Security.kSecReturnData
import platform.Security.kSecReturnRef
import platform.Security.kSecValueData

/** The Keychain refused a step. */
internal class KeychainException(step: String, val status: Int) : Exception("The Keychain cannot $step (status $status).") {

    /** Whether the reason is that nobody unlocked the device after its restart. */
    val isLocked: Boolean get() = status == errSecInteractionNotAllowed
}

/**
 * The secrets and the keys of this app in the Keychain.
 *
 * All of them stay on this device. The app can read them after the first unlock of the device, also when it
 * is locked again. Each function throws a [KeychainException] when the system refuses.
 */
@OptIn(ExperimentalForeignApi::class)
internal object Keychain {

    /** Returns the secrets of [service] with their accounts as the keys. The oldest secret is the first. */
    fun secrets(service: String): Map<String, String> = withCoreFoundation {
        val found = find(
            kSecClass to kSecClassGenericPassword,
            kSecAttrService to bridged(service),
            kSecMatchLimit to kSecMatchLimitAll,
            kSecReturnAttributes to kCFBooleanTrue,
            kSecReturnData to kCFBooleanTrue,
        )
        val account = kSecAttrAccount.toText()
        val content = kSecValueData.toText()
        val creationDate = kSecAttrCreationDate.toText()
        (found?.let { CFBridgingRelease(it) } as? List<*>).orEmpty()
            .filterIsInstance<Map<*, *>>()
            .sortedBy { (it[creationDate] as? NSDate)?.timeIntervalSinceReferenceDate }
            .associate { it[account] as String to (it[content] as NSData).toByteArray().decodeToString() }
    }

    /** Writes a secret, also over the one that is there. */
    fun writeSecret(service: String, account: String, secret: String): Unit = withCoreFoundation {
        val place = arrayOf(
            kSecClass to kSecClassGenericPassword,
            kSecAttrService to bridged(service),
            kSecAttrAccount to bridged(account),
        )
        val content = arrayOf(
            kSecValueData to dataOf(secret.encodeToByteArray()),
            kSecAttrAccessible to kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
        )
        val status = SecItemUpdate(dictionaryOf(*place), dictionaryOf(*content))
        requireSuccess("write a secret", if (status == errSecItemNotFound) SecItemAdd(dictionaryOf(*place, *content), null) else status)
    }

    /** Deletes the secret of [account], or each secret of [service]. */
    fun deleteSecrets(service: String, account: String? = null): Unit = withCoreFoundation {
        delete(
            kSecClass to kSecClassGenericPassword,
            kSecAttrService to bridged(service),
            kSecAttrAccount to account?.let { bridged(it) },
        )
    }

    /** Returns the private key with the name [tag], or `null` when there is none. The caller must release it. */
    fun key(tag: String): SecKeyRef? = withCoreFoundation {
        find(
            kSecClass to kSecClassKey,
            kSecAttrKeyClass to kSecAttrKeyClassPrivate,
            kSecAttrApplicationTag to dataOf(tag.encodeToByteArray()),
            kSecReturnRef to kCFBooleanTrue,
        )?.reinterpret()
    }

    /**
     * Returns what the Keychain needs to know about a new private key.
     *
     * @param group a name that more than one key can have.
     * @param protection says who can use the key and when, or `null` for the usual rule of this object.
     */
    fun CoreFoundationScope.attributesOfKey(tag: String, group: String, protection: Pair<CFStringRef?, CFTypeRef?>? = null): CFDictionaryRef? =
        dictionaryOf(
            kSecAttrIsPermanent to kCFBooleanTrue,
            kSecAttrApplicationTag to dataOf(tag.encodeToByteArray()),
            kSecAttrLabel to bridged(group),
            protection ?: (kSecAttrAccessible to kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly),
        )

    /** Deletes the key with the name [tag]. */
    fun deleteKey(tag: String): Unit = withCoreFoundation {
        delete(kSecClass to kSecClassKey, kSecAttrApplicationTag to dataOf(tag.encodeToByteArray()))
    }

    /** Deletes each key of [group]. */
    fun deleteKeys(group: String): Unit = withCoreFoundation {
        delete(kSecClass to kSecClassKey, kSecAttrLabel to bridged(group))
    }

    private fun CoreFoundationScope.find(vararg query: Pair<CFStringRef?, CFTypeRef?>): CPointer<out CPointed>? = memScoped {
        val result = alloc<CFTypeRefVar>()
        val status = SecItemCopyMatching(dictionaryOf(*query), result.ptr)
        if (status == errSecItemNotFound) return null
        requireSuccess("read", status)
        result.value
    }

    private fun CoreFoundationScope.delete(vararg query: Pair<CFStringRef?, CFTypeRef?>) {
        val status = SecItemDelete(dictionaryOf(*query))
        if (status != errSecItemNotFound) requireSuccess("delete", status)
    }

    private fun requireSuccess(step: String, status: Int) {
        if (status != errSecSuccess) throw KeychainException(step, status)
    }

    private fun CFStringRef?.toText(): String = CFBridgingRelease(CFRetain(this)) as String
}
