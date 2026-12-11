/*
 *   This file is a part of the SteamWar software.
 *
 *   Copyright (C) 2025 SteamWar.de-Serverteam
 *
 *   This program is free software: you can redistribute it and/or modify
 *   it under the terms of the GNU Affero General Public License as published by
 *   the Free Software Foundation, either version 3 of the License, or
 *   (at your option) any later version.
 *
 *   This program is distributed in the hope that it will be useful,
 *   but WITHOUT ANY WARRANTY; without even the implied warranty of
 *   MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 *   GNU Affero General Public License for more details.
 *
 *   You should have received a copy of the GNU Affero General Public License
 *   along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package de.steamwar.replayrecorder

import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import java.util.logging.Level
import java.util.logging.Logger
import java.util.zip.GZIPOutputStream

/**
 * The recording of the fight in a gzipped file. Written to disk only when the buffer is full and on close, flushing
 * every packet would be too slow. A recording that failed or was given up deletes its file.
 */
class FileSink(val file: File, private val logger: Logger) : ReplaySink {

    // The fight is saved right after, with the file
    override val closeWritesAll: Boolean
        get() = true

    override val maxQueuedBytes: Long
        get() = MAX_QUEUED_BYTES

    // Either the sink completes or it is aborted, whichever comes first decides who deletes the file
    private var aborted = false

    /** Everything was written and the file closed, it may be stored as replay */
    @Volatile
    var completed = false
        private set

    override val stream: OutputStream = object : BufferedOutputStream(GZIPOutputStream(FileOutputStream(file), 4096)) {
        override fun flush() {
            // Written on close
        }

        override fun close() {
            super.flush()
            super.close()
        }
    }

    @Synchronized
    override fun abort() {
        // The thread of the sink deletes the file, the disk may hang. A completed file is deleted by its owner.
        if (!completed) aborted = true
    }

    override fun close() {
        val written = try {
            stream.close()
            true
        } catch (e: IOException) {
            logger.log(Level.SEVERE, "Could not close the recording", e)
            false
        }
        val keep = synchronized(this) {
            if (written && !aborted) completed = true
            completed
        }
        if (!keep) file.delete()
    }

    private companion object {
        const val MAX_QUEUED_BYTES = 64L * 1024 * 1024
    }
}

/**
 * Sends the recording live to the spectate server. Connects on the thread of the sink, a spectate server that does not
 * keep up is given up, the fight must not lag because of the spectators.
 */
class LiveSink(private val port: Int, private val logger: Logger) : ReplaySink {

    override val maxQueuedBytes: Long
        get() = MAX_QUEUED_BYTES

    private val socket = Socket().apply {
        setSoLinger(true, 1)
        tcpNoDelay = true
    }

    override val stream: OutputStream by lazy {
        socket.connect(InetSocketAddress("127.0.0.1", port), CONNECT_TIMEOUT_MILLIS)
        BufferedOutputStream(socket.getOutputStream(), 1024)
    }

    private val aborted = AtomicBoolean()

    override fun abort() {
        // The server thread and the thread of the sink may both give it up
        if (!aborted.compareAndSet(false, true)) return
        try {
            // Resets the connection at once, a write that hangs fails
            socket.setSoLinger(true, 0)
            socket.close()
        } catch (e: IOException) {
            logger.log(Level.WARNING, "Could not abort the connection to the spectate server", e)
        }
    }

    override fun close() {
        try {
            socket.close()
        } catch (e: IOException) {
            logger.log(Level.WARNING, "Could not close the connection to the spectate server", e)
        }
    }

    private companion object {
        const val MAX_QUEUED_BYTES = 16L * 1024 * 1024
        const val CONNECT_TIMEOUT_MILLIS = 1_000
    }
}
