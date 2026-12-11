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

import de.steamwar.fight.replay.MessageCodec
import de.steamwar.gamecore.message.LocalizedMessage
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.logging.Level
import java.util.logging.Logger

/**
 * Where a recording goes, like a file or the spectate server.
 */
interface ReplaySink {
    val stream: OutputStream

    /**
     * Closes the sink, it is not written to anymore.
     */
    fun close()
}

/**
 * Writes the packets of the recording into its sinks. A sink that fails is closed and dropped, the others go on.
 * Sinks may be added, removed and written from any thread.
 */
class ReplayWriter(private val logger: Logger) {

    private val sinks = mutableListOf<ReplaySink>()

    val recording: Boolean
        @Synchronized get() = sinks.isNotEmpty()

    @Synchronized
    fun add(sink: ReplaySink) {
        sinks += sink
    }

    @Synchronized
    fun remove(sink: ReplaySink) {
        if (sinks.remove(sink)) sink.close()
    }

    @Synchronized
    fun removeAll() {
        sinks.toList().forEach(::remove)
    }

    /**
     * Writes a packet with its fields into all sinks.
     */
    @Synchronized
    fun write(packet: Int, vararg fields: Any) {
        if (!recording) return
        val bytes = encode(packet, fields)
        sinks.toList().forEach { send(it, bytes) }
    }

    /**
     * Writes a packet into one sink, like the state of the fight into a sink that starts in the middle of it.
     */
    @Synchronized
    fun writeTo(sink: ReplaySink, packet: Int, vararg fields: Any) {
        send(sink, encode(packet, fields))
    }

    @Synchronized
    private fun send(sink: ReplaySink, bytes: ByteArray) {
        try {
            sink.stream.write(bytes)
            sink.stream.flush()
        } catch (e: IOException) {
            logger.log(Level.SEVERE, "Could not write the recording", e)
            remove(sink)
        }
    }

    private fun encode(packet: Int, fields: Array<out Any>): ByteArray {
        val buffer = ByteArrayOutputStream()
        val stream = DataOutputStream(buffer)
        stream.writeByte(packet)
        fields.forEach { field ->
            when (field) {
                is Boolean -> stream.writeBoolean(field)
                is Byte -> stream.writeByte(field.toInt())
                is Short -> stream.writeShort(field.toInt())
                is Int -> stream.writeInt(field)
                is Float -> stream.writeFloat(field)
                is Double -> stream.writeDouble(field)
                is String -> stream.writeUTF(field)
                is ByteArray -> stream.write(field)
                is LocalizedMessage -> MessageCodec.write(stream, field)
                else -> error("A replay can not contain ${field.javaClass.name}")
            }
        }
        return buffer.toByteArray()
    }
}
