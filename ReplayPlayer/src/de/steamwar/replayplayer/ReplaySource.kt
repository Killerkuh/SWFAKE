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

package de.steamwar.replayplayer

import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.Socket
import java.nio.file.Files
import java.util.zip.GZIPInputStream

/**
 * Where the packets of a replay come from.
 *
 * @param async the packets arrive while the fight happens, they are read off the main thread
 */
abstract class ReplaySource(input: InputStream, val async: Boolean) : DataInputStream(input) {

    abstract val closed: Boolean

    override fun close() {
        try {
            super.close()
        } catch (_: IOException) {
            // Closed anyway
        }
    }
}

/**
 * A stored replay of a fight.
 */
class FileSource(file: File) : ReplaySource(GZIPInputStream(Files.newInputStream(file.toPath())), async = false) {

    override val closed: Boolean
        get() = try {
            available() == 0
        } catch (_: IOException) {
            true
        }

    companion object {
        /** Where the ReplayRecorder stores the replays, the same property */
        private val storage = File(System.getProperty("replayStorage", "/mnt/storage/replays"))

        fun ofFight(fightId: Int) = FileSource(File(storage, "$fightId.replay"))
    }
}

/**
 * A fight sent live by the fight server.
 */
class LiveSource(private val socket: Socket) : ReplaySource(socket.getInputStream(), async = true) {

    override val closed: Boolean
        get() = socket.isClosed

    override fun close() {
        super.close()
        try {
            socket.close()
        } catch (_: IOException) {
            // Closed anyway
        }
    }
}
