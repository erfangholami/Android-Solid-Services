package com.erfangholami.solidservices.core.io

import com.erfangholami.solidservices.core.InternalSolidApi

/** The connection or the answer took too much time. */
@InternalSolidApi
public class TimeoutException(message: String) : IOException(message)

/** The device and the server cannot make a secure connection. */
@InternalSolidApi
public class TlsException(message: String) : IOException(message)
