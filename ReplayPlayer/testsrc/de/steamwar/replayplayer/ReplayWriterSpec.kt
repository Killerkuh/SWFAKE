/*
 *   This file is a part of the SteamWar software.
 *
 *   Copyright (C) 2026 SteamWar.de-Serverteam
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
package de.steamwar.replayplayer

import de.chaoscaot.assayer.*
import de.steamwar.replayrecorder.ReplaySink
import de.steamwar.replayrecorder.ReplayWriter
import org.bukkit.Bukkit
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class ReplayWriterSpec : PaperSpec({
    test("a sink that does not keep up holds back neither the server nor the other sinks") {
        val unblocked = CountDownLatch(1)
        val stuckClosed = AtomicBoolean()
        // Like a spectate server that stopped reading: the write hangs until the connection is aborted
        val stuck = object : ReplaySink {
            override val stream = object : OutputStream() {
                override fun write(b: Int) {
                    unblocked.await(1, TimeUnit.MINUTES)
                }
            }
            override val maxQueuedBytes = 1024L
            override fun abort() = unblocked.countDown()
            override fun close() = stuckClosed.set(true)
        }
        val written = ByteArrayOutputStream()
        val file = object : ReplaySink {
            override val stream = written
            override val maxQueuedBytes = Long.MAX_VALUE
            override val closeWritesAll = true
            override fun abort() {}
            override fun close() {}
        }

        val writer = ReplayWriter(Bukkit.getLogger())
        writer.add(stuck)
        writer.add(file)
        val start = System.nanoTime()
        // 5 bytes each, far more than the stuck sink may queue
        repeat(1000) { writer.write(0x20, it) }
        (TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) < 1000) shouldBe true

        // The stuck sink was given up without anyone releasing it, the file got every packet once it is closed
        eventually { stuckClosed.get() shouldBe true }
        writer.remove(file)
        written.size() shouldBe 5000
        writer.recording shouldBe false
    }

    test("a buffered sink gets the last packets before it is closed") {
        val received = ByteArrayOutputStream()
        val closed = CountDownLatch(1)
        val removed = CountDownLatch(1)
        var receivedOnClose = -1
        // Like the live sink: closing the connection discards what is still buffered. The first write waits until the
        // sink is removed, so the end is queued behind the last packets.
        val live = object : ReplaySink {
            override val stream = object : BufferedOutputStream(received, 1024) {
                private var first = true

                override fun write(b: ByteArray, off: Int, len: Int) {
                    if (first) {
                        first = false
                        removed.await(10, TimeUnit.SECONDS)
                    }
                    super.write(b, off, len)
                }
            }
            override val maxQueuedBytes = Long.MAX_VALUE
            override fun abort() {}
            override fun close() {
                receivedOnClose = received.size()
                closed.countDown()
            }
        }

        val writer = ReplayWriter(Bukkit.getLogger())
        writer.add(live)
        repeat(100) {
            writer.write(0x20, it)
        }
        writer.remove(live)
        removed.countDown()
        closed.await(10, TimeUnit.SECONDS) shouldBe true
        receivedOnClose shouldBe 500
    }
})
