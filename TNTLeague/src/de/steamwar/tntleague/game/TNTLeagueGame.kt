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

package de.steamwar.tntleague.game

import de.steamwar.gamecore.countdown.Countdown
import de.steamwar.gamecore.info.FightInfoReporter
import de.steamwar.gamecore.info.GameInfo
import de.steamwar.gamecore.info.userId
import de.steamwar.gamecore.phase.phases
import de.steamwar.gamecore.team.TeamPair
import de.steamwar.gamecore.team.TeamSide
import de.steamwar.kotlin.util.Area
import de.steamwar.scoreboard.SWScoreboard
import de.steamwar.sql.SteamwarUser
import de.steamwar.tntleague.colorByTeam
import de.steamwar.tntleague.config.TNTLeagueConfig
import de.steamwar.tntleague.config.TNTLeagueWorldConfig
import de.steamwar.tntleague.config.world
import de.steamwar.tntleague.inventory.DealerInventory
import de.steamwar.tntleague.message
import de.steamwar.tntleague.phase
import de.steamwar.tntleague.plugin
import de.steamwar.tntleague.util.TNTLeagueScoreboard
import org.bukkit.GameMode
import org.bukkit.Location
import org.bukkit.Sound
import org.bukkit.entity.Item
import org.bukkit.entity.Player
import org.bukkit.entity.TNTPrimed
import org.bukkit.inventory.ItemStack
import java.sql.Timestamp
import java.time.Instant

object TNTLeagueGame {
    val state: GameState
        get() = phase.current

    val teams = TeamPair(TNTLeagueTeam(TNTLeagueConfig.config.blueTeam, TeamSide.BLUE), TNTLeagueTeam(TNTLeagueConfig.config.redTeam, TeamSide.RED))
    val blueTeam: TNTLeagueTeam
        get() = teams.blue
    val redTeam: TNTLeagueTeam
        get() = teams.red

    private lateinit var start: Timestamp

    private var spawnCount = 0

    private val startCountdown = Countdown(plugin, TNTLeagueConfig.config.startDelay, onTick = { countdown ->
        if (countdown.elapsed == 0) {
            message.broadcast("GAME_STARTING", countdown.remaining.toString())
        } else {
            plugin.server.onlinePlayers.forEach { it.playSound(it.location, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1f) }
            if (countdown.remaining > 0) {
                plugin.server.onlinePlayers.forEach { it.level = countdown.remaining }
            }
        }
    }) {
        plugin.server.onlinePlayers.forEach { it.level = 0 }
        setup()
    }

    private val gameTimer = Countdown(plugin, TNTLeagueConfig.config.gameTime, onTick = { timer ->
        if (timer.elapsed > 0 && timer.remaining > 0 && timer.remaining % 300 == 0) {
            message.broadcast("TIME_REMAINING", (timer.remaining / 60))
            plugin.server.onlinePlayers.forEach { it.playSound(it.location, Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 1f) }
        }
    }) {
        if (blueTeam.damagedBlocks > redTeam.damagedBlocks) {
            win(blueTeam, WinReason.TIMEOUT)
        } else if (redTeam.damagedBlocks > blueTeam.damagedBlocks) {
            win(redTeam, WinReason.TIMEOUT)
        } else {
            draw(WinReason.TIMEOUT)
        }
    }

    val gameTimeRemaining: Int
        get() = gameTimer.remaining

    // Announces the shutdown from one second after the end on, the server stops after the announcement of 0
    private val shutdownCountdown = Countdown(plugin, SHUTDOWN_DELAY + 1, onTick = { countdown ->
        if (countdown.elapsed > 0) message.broadcast("SHUTDOWN", countdown.remaining)
    }) {
        plugin.server.shutdown()
    }

    private val fightInfo = FightInfoReporter(plugin) { gameInfo() }

    init {
        phase.bind(phases(GameState.STARTING), startCountdown)
        // The game time keeps running after the end
        phase.bind(phases(GameState.RUNNING, GameState.END), gameTimer)
        phase.task(phases(GameState.RUNNING), 5, 10) { spawnCoins() }
        phase.bind(phases(GameState.END), shutdownCountdown)
    }

    private fun setup() {
        assert(state == GameState.STARTING) { "Game is already running" }

        phase.switchTo(GameState.RUNNING)

        plugin.server.onlinePlayers.forEach { SWScoreboard.impl.createScoreboard(it, TNTLeagueScoreboard(it)) }

        blueTeam.start()
        redTeam.start()

        updateFightinfo()

        message.broadcast("GAME_STARTED")

        start = Timestamp.from(Instant.now())
    }

    private fun spawnCoins() {
        val coinsToSpawn = if (spawnCount % 28 == 0) {
            DealerInventory.huge_coins
        } else if (spawnCount % 7 == 0) {
            DealerInventory.big_coins
        } else {
            DealerInventory.coins
        }
        spawnCount++

        if (world.getNearbyEntitiesByType(Item::class.java, TNTLeagueWorldConfig.blueTeam.itemSpawn, 3.0).sumOf { it.itemStack.amount } <= 256) {
            spawnItems(TNTLeagueWorldConfig.blueTeam.itemSpawn, coinsToSpawn)
        }
        if (world.getNearbyEntitiesByType(Item::class.java, TNTLeagueWorldConfig.redTeam.itemSpawn, 3.0).sumOf { it.itemStack.amount } <= 256) {
            spawnItems(TNTLeagueWorldConfig.redTeam.itemSpawn, coinsToSpawn)
        }
    }

    private fun end() {
        if (state != GameState.RUNNING) return
        phase.switchTo(GameState.END)

        plugin.server.onlinePlayers.forEach {
            it.gameMode = GameMode.SPECTATOR
            SWScoreboard.impl.removeScoreboard(it)
            it.playSound(it.location, Sound.ENTITY_ENDER_DRAGON_DEATH, 1f, 1f)
        }

        message.broadcast("GAME_ENDED")

        updateFightinfo()
    }

    private fun spawnItems(loc: Location, item: ItemStack) =
        plugin.server.worlds.first().dropItem(loc, item)

    fun getTeam(player: Player) =
        teams.of(player)

    fun getFreeTeam(player: Player) =
        if (TNTLeagueConfig.isEvent()) getEventFreeTeam(player) else getNormalFreeTeam(player)

    private fun getNormalFreeTeam(player: Player) =
        if (blueTeam.leader == null && (TNTLeagueConfig.config.blueLeader == null || player.uniqueId == TNTLeagueConfig.config.blueLeader)) blueTeam
        else if (redTeam.leader == null && TNTLeagueConfig.config.redLeader == null || player.uniqueId == TNTLeagueConfig.config.redLeader) redTeam
        else null

    private fun getEventFreeTeam(player: Player) =
        SteamwarUser.get(player.uniqueId)!!.let { user ->
            if (user.team == TNTLeagueConfig.config.eventTeamBlue.teamId && blueTeam.size < TNTLeagueConfig.config.event.maximumTeamMembers) blueTeam
            else if (user.team == TNTLeagueConfig.config.eventTeamRed.teamId && redTeam.size < TNTLeagueConfig.config.event.maximumTeamMembers) redTeam
            else null
        }

    fun checkStart() {
        if (blueTeam.isReady && redTeam.isReady) {
            blueTeam.leaderPlayer?.inventory?.clear()
            redTeam.leaderPlayer?.inventory?.clear()
            phase.switchTo(GameState.STARTING)

            updateFightinfo()
        }
    }

    fun playerLeave(player: Player) {
        blueTeam.invites.remove(player)
        redTeam.invites.remove(player)
        getTeam(player)?.apply {
            remove(player)
        }
    }

    fun reset() {
        assert(state == GameState.LOBBY || state == GameState.STARTING) { "Game is not in lobby or starting state" }

        phase.switchTo(GameState.LOBBY)

        updateFightinfo()
    }

    fun win(tntLeagueTeam: TNTLeagueTeam, reason: WinReason) {
        if (state != GameState.RUNNING) return
        end()
        plugin.server.onlinePlayers.forEach { message.send("TEAM_WIN", it, tntLeagueTeam.localizedName) }
        explode(tntLeagueTeam.opposite)

        if (TNTLeagueConfig.isEvent()) {
            TNTLeagueConfig.config.eventFight.ergebnis = tntLeagueTeam.ergebnisInt
        }
    }

    fun draw(reason: WinReason) {
        if (state != GameState.RUNNING) return
        end()
        message.broadcast("DRAW")

        if (TNTLeagueConfig.isEvent()) {
            TNTLeagueConfig.config.eventFight.ergebnis = 3
        }
    }

    fun explode(team: TNTLeagueTeam) {
        Area(team.config.worldConfig.spawnLocation.clone().add(20.0, 30.0, 20.0), team.config.worldConfig.spawnLocation.clone().subtract(20.0, 0.0, 20.0).add(0.0, 30.0, 0.0))
            .locations
            .filterIndexed { index, _ -> index % 7 == 0 }
            .forEachIndexed { index, location ->
                world.spawn(location, TNTPrimed::class.java).apply {
                    fuseTicks = index + 40
                }
            }
    }

    fun updateFightinfo() =
        fightInfo.report()

    private fun gameInfo() =
        GameInfo(
            gameMode = "TNTLeague",
            arena = "",
            blueName = blueTeam.localizedName.message.colorByTeam(blueTeam),
            redName = redTeam.localizedName.message.colorByTeam(redTeam),
            state = state.lobbyName,
            countdown = gameTimer.elapsed,
            blueLeader = blueTeam.leaderPlayer?.userId ?: 0,
            redLeader = redTeam.leaderPlayer?.userId ?: 0,
            bluePlayers = blueTeam.userIds,
            redPlayers = redTeam.userIds,
        )

    private const val SHUTDOWN_DELAY = 10

    enum class GameState(val lobbyName: String) {
        LOBBY("PRE_LEADER_SETUP"),
        STARTING("POST_SCHEM_SETUP"),
        RUNNING("RUNNING"),
        END("SPECTATE");
    }

    enum class WinReason {
        TIMEOUT,
        DESTROYED,
        LEAVE
    }
}
