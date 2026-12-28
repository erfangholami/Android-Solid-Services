package com.erfangholami.solidservices.core

/**
 * Marks a declaration that only the modules of this library use.
 *
 * Such a declaration is public because Kotlin has no visibility for a group of modules. It can change or
 * disappear in each release. An app that opts in, for example for a data module of its own, accepts this.
 */
@RequiresOptIn(
    message = "Only the modules of Solid Services use this declaration. It can change in each release.",
    level = RequiresOptIn.Level.ERROR,
)
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS, AnnotationTarget.CONSTRUCTOR, AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY, AnnotationTarget.TYPEALIAS)
public annotation class InternalSolidApi
