package com.erfangholami.androidsolidservices.shared.io

/**
 * The failure of an input or output operation.
 *
 * On Android, this is `java.io.IOException`.
 */
@Suppress("UnusedPrivateProperty")
public expect open class IOException : Exception {
    public constructor()
    public constructor(message: String?)
    public constructor(message: String?, cause: Throwable?)
}

/**
 * A stream of bytes that the caller reads one time and then closes.
 *
 * On Android, this is `java.io.InputStream`. To make a stream from bytes, use [asInputStream]. To read
 * a stream to its end, use [readBytes].
 */
public expect abstract class InputStream() : AutoCloseable {

    /** Reads one byte, as a number from 0 to 255. Returns `-1` at the end of the stream. */
    public abstract fun read(): Int

    /** Reads bytes into [b]. Returns the number of bytes, or `-1` at the end of the stream. */
    public open fun read(b: ByteArray): Int

    /**
     * Reads at most [len] bytes into [b], from the position [off] on. Returns the number of bytes, or `-1`
     * at the end of the stream.
     */
    public open fun read(b: ByteArray, off: Int, len: Int): Int

    override fun close()
}

/** Returns a stream that reads these bytes. */
public expect fun ByteArray.asInputStream(): InputStream

/** Reads all the bytes that are left. This function does not close the stream. */
public expect fun InputStream.readBytes(): ByteArray
