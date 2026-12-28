package com.erfangholami.androidsolidservices.shared

/**
 * Marks a declaration that only the modules of this library use.
 *
 * Such a declaration is public because Kotlin has no visibility for a group of modules. It can change or
 * disappear in each release. An app does not opt in to it.
 */
@RequiresOptIn(
    message = "Only the modules of Android Solid Services use this declaration. It can change in each release.",
    level = RequiresOptIn.Level.ERROR,
)
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY)
public annotation class InternalSolidApi
