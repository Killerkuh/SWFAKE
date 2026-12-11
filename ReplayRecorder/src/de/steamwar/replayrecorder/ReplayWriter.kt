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
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicLong
import java.util.logging.Level
import java.util.logging.Logger

/**
 * Where a recording goes, like a file or the spectate server. Its stream is written only by the thread of the sink.
 */
interface ReplaySink {
    val stream: OutputStream

    /**
     * How many bytes may wait for the sink before it fails, a sink that can not keep up must not hold back the fight.
     */
    val maxQueuedBytes: Long

    /**
     * Closing waits until everything is written, like a file that is stored right after.
     */
    val closeWritesAll: Boolean
        get() = false

    /**
     * Gives up the sink from any thread, unblocking a write that hangs. What it got so far is discarded.
     */
    fun abort()

    /**
     * Closes the sink on its thread once everything is written, or after [abort].
     */
    fun close()
}

/**
 * Writes the packets of the recording into its sinks. The packets are encoded on the calling thread and written by one
 * thread per sink in the order they were written, so a slow disk or spectate server does not stall the server. A sink
 * that fails or falls too far behind is aborted and dropped, the others go on. Sinks may be added, removed and written
 * from any thread.
 */
class ReplayWriter(private val logger: Logger) {

    private val channels = mutableMapOf<ReplaySink, Channel>()

    val recording: Boolean
        @Synchronized get() = channels.isNotEmpty()

    @Synchronized
    fun add(sink: ReplaySink) {
        channels[sink] = Channel(sink)
    }

    /**
     * Stops writing into the sink once the packets written so far are written. Waits for that if the sink
     * [writes all][ReplaySink.closeWritesAll], and aborts the sink if it does not finish in time.
     *
     * @return the sink was still written and finished in time, false if it failed or was given up before
     */
    fun remove(sink: ReplaySink): Boolean {
        val channel = synchronized(this) { channels.remove(sink) } ?: return false
        return channel.finish(if (sink.closeWritesAll) CLOSE_TIMEOUT_MILLIS else 0)
    }

    /**
     * Stops all sinks, like when the server stops. Waits a moment for the spectate server to get the end of the fight.
     */
    fun removeAll() {
        val all = synchronized(this) { channels.values.toList().also { channels.clear() } }
        all.forEach { it.finish(if (it.sink.closeWritesAll) CLOSE_TIMEOUT_MILLIS else STOP_TIMEOUT_MILLIS) }
    }

    /**
     * Writes a packet with its fields into all sinks.
     */
    @Synchronized
    fun write(packet: Int, vararg fields: Any) {
        if (channels.isEmpty()) return
        val bytes = encode(packet, fields)
        channels.values.toList().forEach { send(it, bytes) }
    }

    /**
     * Writes a packet into one sink, like the state of the fight into a sink that starts in the middle of it.
     */
    @Synchronized
    fun writeTo(sink: ReplaySink, packet: Int, vararg fields: Any) {
        val channel = channels[sink] ?: return
        send(channel, encode(packet, fields))
    }

    private fun send(channel: Channel, bytes: ByteArray) {
        if (!channel.offer(bytes)) channels.remove(channel.sink)
    }

    /**
     * The queue and thread of one sink.
     */
    private inner class Channel(val sink: ReplaySink) {
        private val queue = LinkedBlockingQueue<ByteArray>()
        private val queuedBytes = AtomicLong()

        @Volatile
        private var failed = false

        private val thread = Thread(::run, "ReplayRecorder ${sink.javaClass.simpleName}").apply {
            isDaemon = true
            start()
        }

        /**
         * Queues the packet, false if the sink failed or fell too far behind.
         */
        fun offer(bytes: ByteArray): Boolean {
            if (failed) return false
            if (queuedBytes.addAndGet(bytes.size.toLong()) > sink.maxQueuedBytes) {
                logger.warning("The recording into ${sink.javaClass.simpleName} fell behind, it is given up")
                abort()
                return false
            }
            queue.put(bytes)
            return true
        }

        /**
         * Ends the sink after the queued packets, waiting at most [timeoutMillis] for it.
         *
         * @return the sink did not fail and, if waited for, finished in time
         */
        fun finish(timeoutMillis: Long): Boolean {
            queue.put(END)
            if (timeoutMillis <= 0) return !failed
            try {
                thread.join(timeoutMillis)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
            if (thread.isAlive) {
                logger.severe("The recording into ${sink.javaClass.simpleName} was not written in time, it is given up")
                abort()
            }
            return !failed
        }

        private fun abort() {
            failed = true
            queue.clear()
            queue.put(END)
            sink.abort()
        }

        private fun run() {
            try {
                while (true) {
                    val bytes = queue.take()
                    if (failed) break
                    if (bytes === END) {
                        // The end of the fight is still buffered
                        sink.stream.flush()
                        break
                    }
                    queuedBytes.addAndGet(-bytes.size.toLong())
                    sink.stream.write(bytes)
                    if (queue.isEmpty()) sink.stream.flush()
                }
            } catch (e: Throwable) {
                if (!failed) logger.log(Level.SEVERE, "Could not write the recording into ${sink.javaClass.simpleName}", e)
                failed = true
            } finally {
                if (failed) sink.abort()
                sink.close()
            }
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

    private companion object {
        /** Marks the end of the packets of a sink */
        val END = ByteArray(0)

        const val CLOSE_TIMEOUT_MILLIS = 30_000L
        const val STOP_TIMEOUT_MILLIS = 1_000L
    }
}
