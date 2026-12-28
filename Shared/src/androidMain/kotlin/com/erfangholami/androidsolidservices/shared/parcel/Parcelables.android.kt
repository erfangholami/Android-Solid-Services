package com.erfangholami.androidsolidservices.shared.parcel

import android.os.Parcel
import android.os.Parcelable

public actual typealias CommonParcelable = Parcelable

public actual interface CodecParcelable : Parcelable {

    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: Parcel, flags: Int): Unit = ParcelCodecs.write(this, dest, flags)
}

public actual typealias ParcelCreator<T> = Parcelable.Creator<T>

internal actual inline fun <reified T : CodecParcelable> parcelCreator(): ParcelCreator<T> =
    object : Parcelable.Creator<T> {
        override fun createFromParcel(source: Parcel): T = ParcelCodecs.read(T::class.java, source)
        override fun newArray(size: Int): Array<T?> = arrayOfNulls(size)
    }
