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

import de.steamwar.fight.ModularFightSystem
import de.steamwar.fight.fight.Fight
import de.steamwar.gamecore.config.WorldConfig
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.plugin.java.JavaPlugin
import java.io.IOException
import java.net.ServerSocket
import java.util.logging.Level

/**
 * Shows replays in the arena: a stored fight if `-Dreplay` is the id of the fight, or the fights of an event live if
 * it is the negative port the fight servers send to.
 */
class ReplayPlayer : JavaPlugin() {

    private val replay = WorldConfig.intArgument("replay")
    private var current: ReplayProcessor? = null
    private var server: ServerSocket? = null

    override fun onLoad() {
        val live = replay < 0
        ModularFightSystem.configure {
            runsItself = false
            automaticTeams = false
            saveStatistics = false
            reportToLobby = false
            restartAfterFight = live
            shutdownWhenEmpty = !live
            skipAction = ::skip
        }
        ModularFightSystem.onStart(::start)
    }

    override fun onDisable() {
        try {
            server?.close()
        } catch (e: IOException) {
            logger.log(Level.WARNING, "Could not close the live server", e)
        }
    }

    private fun start(fight: Fight) {
        if (replay > 0) {
            play(fight, FileSource.ofFight(replay))
            return
        }
        if (replay == 0) return

        val socket = ServerSocket(-replay)
        server = socket
        Bukkit.getScheduler().runTaskAsynchronously(this, Runnable {
            try {
                while (!socket.isClosed) {
                    val connection = socket.accept()
                    Bukkit.getScheduler().runTask(this, Runnable {
                        if (current != null) connection.close() else play(fight, LiveSource(connection))
                    })
                }
            } catch (e: IOException) {
                logger.log(Level.INFO, "Stopped accepting live fights", e)
            }
        })
    }

    private fun play(fight: Fight, source: ReplaySource) {
        current = ReplayProcessor(fight, source) { current = null }
    }

    /**
     * The designated leader of blue watches the replay and may skip to the next subtitle.
     */
    private fun skip(player: Player) {
        if (player.uniqueId == WorldConfig.uuidArgument("blueLeader")) current?.skipToSubtitle()
    }
}
