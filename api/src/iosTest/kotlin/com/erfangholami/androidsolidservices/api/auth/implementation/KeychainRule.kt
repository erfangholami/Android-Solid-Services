package com.erfangholami.androidsolidservices.api.auth.implementation

import kotlin.uuid.Uuid

/**
 * Runs [test] with names in the Keychain that no other test uses, and then deletes what is there.
 *
 * The usual test run starts a simulator without a Keychain. Then the function skips the test.
 * `docs/project/contributing.md` tells how to run it: `-PiosDevice=<a simulator that runs>`.
 */
internal fun withKeychain(test: (service: String, keys: KeychainProofKeys) -> Unit) {
    val service = "test-${Uuid.random()}"
    val keys = KeychainProofKeys(group = service)
    try {
        Keychain.secrets(service)
    } catch (e: KeychainException) {
        println("Skipped: there is no Keychain (status ${e.status}).")
        return
    }
    try {
        test(service, keys)
    } finally {
        Keychain.deleteSecrets(service)
        keys.deleteAll()
    }
}
