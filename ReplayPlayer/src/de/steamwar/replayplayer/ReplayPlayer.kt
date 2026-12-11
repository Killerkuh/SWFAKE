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

import de.steamwar.core.Core
import de.steamwar.fight.ModularFightSystem
import de.steamwar.fight.fight.Fight
import de.steamwar.fight.fight.FightPhase
import de.steamwar.gamecore.config.WorldConfig
import de.steamwar.gamecore.phase.phases
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.plugin.java.JavaPlugin
import java.io.IOException
import java.net.ServerSocket
import java.net.Socket
import java.util.logging.Level

/** How often a live fight waits three ticks for the last fight to end and the arena reset before it is rejected */
private const val MAX_RESET_RETRIES = 20

/**
 * Shows replays in the arena: a stored fight if `-Dreplay` is the id of the fight, or the fights of an event live if
 * it is the negative port the fight servers send to.
 */
class ReplayPlayer : JavaPlugin() {

    private val replay = WorldConfig.intArgument("replay")
    private var fight: Fight? = null
    private var current: ReplayProcessor? = null
    private var server: ServerSocket? = null

    /** The arena is reset after the last live fight, the next one may start */
    private var arenaReset = true

    override fun onLoad() {
        // Without a replay the server is a normal fight server, the plugin does nothing
        if (replay == 0) return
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
        // The fight exists while the ModularFightSystem is enabled, before this plugin can schedule tasks
        ModularFightSystem.onStart { fight = it }
    }

    override fun onEnable() {
        val fight = fight ?: return
        if (replay > 0) {
            Core.setServerName("Replay")
            play(fight, FileSource.ofFight(replay))
        } else if (replay < 0) {
            Core.setServerName("Spectate")
            startLiveServer(fight)
        }
    }

    override fun onDisable() {
        try {
            server?.close()
        } catch (e: IOException) {
            logger.log(Level.WARNING, "Could not close the live server", e)
        }
        current?.close()
    }

    private fun startLiveServer(fight: Fight) {
        // The fight system resets the arena a tick after the fight, the next fight starts after that
        fight.phases.onLeave(phases(FightPhase.PRE_LEADER_SETUP)) { arenaReset = false }
        fight.phases.onEnter(phases(FightPhase.PRE_LEADER_SETUP)) {
            Bukkit.getScheduler().runTaskLater(this, Runnable { arenaReset = fight.phase == FightPhase.PRE_LEADER_SETUP }, 2)
        }

        val socket = ServerSocket(-replay)
        server = socket
        Bukkit.getScheduler().runTaskAsynchronously(this, Runnable {
            try {
                while (!socket.isClosed) {
                    val connection = socket.accept()
                    Bukkit.getScheduler().runTask(this, Runnable { admit(fight, connection) })
                }
            } catch (e: IOException) {
                logger.log(Level.INFO, "Stopped accepting live fights", e)
            }
        })
    }

    /**
     * Plays the live fight if no other one runs and the arena is ready for it.
     *
     * @param retries how often the fight already waited for the last fight to end or the arena reset
     */
    private fun admit(fight: Fight, connection: Socket, retries: Int = 0) {
        val current = current
        when {
            // The last fight is decided, its connection closes in a moment: the fight server sends only once
            current != null && (fight.phase == FightPhase.SPECTATE || current.finished) -> retry(fight, connection, retries)
            current != null -> reject(connection)
            arenaReset && fight.phase == FightPhase.PRE_LEADER_SETUP -> play(fight, LiveSource(connection))
            // The arena is still being reset, the fight server sends only once
            fight.phase == FightPhase.PRE_LEADER_SETUP -> retry(fight, connection, retries)
            fight.phase == FightPhase.SPECTATE -> {
                // The next fight starts while the last one is still shown: reset the arena now, the fight server sends
                // only once
                fight.phases.switchTo(FightPhase.PRE_LEADER_SETUP)
                Bukkit.getScheduler().runTaskLater(this, Runnable {
                    if (current == null && fight.phase == FightPhase.PRE_LEADER_SETUP) play(fight, LiveSource(connection)) else reject(connection)
                }, 3)
            }
            else -> reject(connection)
        }
    }

    private fun retry(fight: Fight, connection: Socket, retries: Int) {
        if (retries < MAX_RESET_RETRIES) {
            Bukkit.getScheduler().runTaskLater(this, Runnable { admit(fight, connection, retries + 1) }, 3)
        } else {
            reject(connection)
        }
    }

    private fun reject(connection: Socket) {
        try {
            connection.close()
        } catch (e: IOException) {
            logger.log(Level.WARNING, "Could not reject a live fight", e)
        }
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
