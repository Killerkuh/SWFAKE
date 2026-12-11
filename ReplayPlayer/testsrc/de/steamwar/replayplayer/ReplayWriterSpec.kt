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
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class ReplayWriterSpec : PaperSpec({
    test("a sink that does not keep up holds back neither the server nor the other sinks") {
        val release = CountDownLatch(1)
        val stuckClosed = AtomicBoolean()
        // Like a spectate server that stopped reading
        val stuck = object : ReplaySink {
            override val stream = object : OutputStream() {
                override fun write(b: Int) {
                    release.await(1, TimeUnit.MINUTES)
                }
            }
            override val maxQueuedBytes = 1024L
            override fun close() = stuckClosed.set(true)
        }
        val written = ByteArrayOutputStream()
        val file = object : ReplaySink {
            override val stream = written
            override val closeWritesAll = true
            override fun close() {}
        }

        val writer = ReplayWriter(Bukkit.getLogger())
        writer.add(stuck)
        writer.add(file)
        val start = System.nanoTime()
        // 5 bytes each, far more than the stuck sink may queue
        repeat(1000) { writer.write(0x20, it) }
        (TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) < 1000) shouldBe true

        // The stuck sink was dropped, the file got every packet once it is closed
        writer.remove(file)
        written.size() shouldBe 5000
        writer.recording shouldBe false
        release.countDown()
        eventually { stuckClosed.get() shouldBe true }
    }
})
