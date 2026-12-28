package com.erfangholami.androidsolidservices.shared.io

import com.erfangholami.androidsolidservices.shared.InternalSolidApi

/** The connection or the answer took too much time. */
@InternalSolidApi
public class TimeoutException(message: String) : IOException(message)

/** The device and the server cannot make a secure connection. */
@InternalSolidApi
public class TlsException(message: String) : IOException(message)
