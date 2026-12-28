package com.erfangholami.androidsolidservices.shared.parcel

/**
 * Makes the Parcelize plugin write the parcel code of a model on Android.
 *
 * Put it on a class or on a sealed interface that extends [CommonParcelable]. A new model needs nothing
 * else to cross the Binder. On iOS, this annotation has no effect.
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.BINARY)
public annotation class CommonParcelize

/**
 * A model that one process can send to another process on Android.
 *
 * On Android, this is `android.os.Parcelable`. On iOS, it is an empty interface.
 */
public expect interface CommonParcelable

/**
 * A [CommonParcelable] whose parcel code is not generated.
 *
 * Only the models that need a fixed parcel layout use it. On Android, this interface writes them with
 * the codecs of the library, thus a subclass of [com.erfangholami.androidsolidservices.shared.model.resource.Resource]
 * needs no parcel code of its own. On iOS, it is an empty interface.
 */
public expect interface CodecParcelable

/**
 * The object that makes a [CodecParcelable] from a parcel.
 *
 * On Android, this is `android.os.Parcelable.Creator`. On iOS, it is an empty interface.
 */
public expect interface ParcelCreator<T>

internal expect inline fun <reified T : CodecParcelable> parcelCreator(): ParcelCreator<T>
