package com.erfangholami.androidsolidservices.shared.parcel

public actual interface CommonParcelable

public actual interface CodecParcelable

public actual interface ParcelCreator<T>

internal class NoParcelCreator<T> : ParcelCreator<T>

internal actual inline fun <reified T : CodecParcelable> parcelCreator(): ParcelCreator<T> = NoParcelCreator()
