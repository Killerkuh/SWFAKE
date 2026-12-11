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

package de.steamwar.gamecore.info

import de.steamwar.network.NetworkSender
import de.steamwar.network.packets.common.FightInfoPacket
import de.steamwar.sql.SteamwarUser
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin
import org.bukkit.scheduler.BukkitTask

/**
 * What the lobby shows about a running game.
 */
data class GameInfo(
    val gameMode: String,
    val arena: String,
    val blueName: String,
    val redName: String,
    val state: String,
    val countdown: Int,
    val blueLeader: Int = 0,
    val redLeader: Int = 0,
    val blueSchematic: Int = 0,
    val redSchematic: Int = 0,
    val bluePlayers: List<Int>,
    val redPlayers: List<Int>,
    /** The server the lobby sends players to */
    val serverName: String = Bukkit.getWorlds().first().name,
) {
    /**
     * The online players of neither team.
     */
    val spectators: List<Int>
        get() = Bukkit.getOnlinePlayers().mapNotNull { it.userId }.filter { it !in bluePlayers && it !in redPlayers }
}

/** The SteamWar user id of the player, null while the user is not known yet */
val Player.userId: Int?
    get() = SteamwarUser.get(uniqueId)?.getId()

/**
 * Sends the [GameInfo] of the game to the lobby every second.
 */
class FightInfoReporter(private val plugin: Plugin, private val info: () -> GameInfo?) {

    private var task: BukkitTask? = null

    fun start() {
        task = Bukkit.getScheduler().runTaskTimer(plugin, Runnable { report() }, 20, 20)
    }

    fun stop() {
        task?.cancel()
        task = null
    }

    fun report() {
        val info = info() ?: return
        NetworkSender.send(
            FightInfoPacket(
                info.serverName,
                info.gameMode,
                info.arena,
                info.blueName,
                info.redName,
                info.state,
                info.countdown,
                info.blueLeader,
                info.redLeader,
                info.blueSchematic,
                info.redSchematic,
                info.bluePlayers,
                info.redPlayers,
                info.spectators,
            )
        )
    }
}
