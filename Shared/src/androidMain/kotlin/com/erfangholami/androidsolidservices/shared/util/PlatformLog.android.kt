package com.erfangholami.androidsolidservices.shared.util

import android.util.Log
import com.erfangholami.androidsolidservices.shared.InternalSolidApi

@InternalSolidApi
public actual object PlatformLog {

    public actual fun debug(tag: String, message: String) {
        Log.d(tag, message)
    }

    public actual fun info(tag: String, message: String) {
        Log.i(tag, message)
    }

    public actual fun warning(tag: String, message: String, cause: Throwable?) {
        if (cause == null) Log.w(tag, message) else Log.w(tag, message, cause)
    }

    public actual fun error(tag: String, message: String, cause: Throwable?) {
        if (cause == null) Log.e(tag, message) else Log.e(tag, message, cause)
    }
}
