package com.erfangholami.androidsolidservices.api.auth.store

import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask

/**
 * An empty file that iOS deletes together with the app.
 *
 * It is a file and not a value in `NSUserDefaults`, because an app can see that a file exists also before the
 * first unlock of the device. At that time the `NSUserDefaults` can be empty.
 *
 * @param folder the folder of the file.
 */
internal class InstallationMarker(private val folder: String = usualFolder()) {

    private val path = "$folder/installed"

    fun exists(): Boolean = NSFileManager.defaultManager.fileExistsAtPath(path)

    @OptIn(ExperimentalForeignApi::class)
    fun create() {
        val files = NSFileManager.defaultManager
        files.createDirectoryAtPath(folder, withIntermediateDirectories = true, attributes = null, error = null)
        check(files.createFileAtPath(path, contents = null, attributes = null)) { "The app cannot write in its own folder." }
    }

    private companion object {
        fun usualFolder(): String {
            val support = NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, expandTilde = true)
            return "${support.first()}/com.erfangholami.androidsolidservices"
        }
    }
}
