package com.erfangholami.androidsolidservices.shared.io

import kotlin.io.readBytes as readBytesOnJvm

public actual typealias IOException = java.io.IOException

public actual typealias InputStream = java.io.InputStream

public actual fun ByteArray.asInputStream(): InputStream = inputStream()

public actual fun InputStream.readBytes(): ByteArray = readBytesOnJvm()
