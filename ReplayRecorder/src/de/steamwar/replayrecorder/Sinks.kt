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
import java.net.Socket
import java.util.logging.Level
import java.util.logging.Logger
import java.util.zip.GZIPOutputStream

/**
 * The recording of the fight in a gzipped file. Written to disk only when the buffer is full and on close, flushing
 * every packet would be too slow.
 */
class FileSink(file: File, private val logger: Logger) : ReplaySink {

    override val stream: OutputStream = object : BufferedOutputStream(GZIPOutputStream(FileOutputStream(file), 4096)) {
        override fun flush() {
            // Written on close
        }

        override fun close() {
            super.flush()
            super.close()
        }
    }

    override fun close() {
        try {
            stream.close()
        } catch (e: IOException) {
            logger.log(Level.SEVERE, "Could not close the recording", e)
        }
    }
}

/**
 * Sends the recording live to the spectate server. Waits at most a millisecond on the connection, the fight must not
 * lag because of the spectators.
 */
class LiveSink(port: Int, private val logger: Logger) : ReplaySink {

    private val socket = Socket("127.0.0.1", port).apply {
        soTimeout = 1
        setSoLinger(true, 1)
        tcpNoDelay = true
    }

    override val stream: OutputStream = BufferedOutputStream(socket.getOutputStream(), 1024)

    override fun close() {
        try {
            socket.close()
        } catch (e: IOException) {
            logger.log(Level.WARNING, "Could not close the connection to the spectate server", e)
        }
    }
}
