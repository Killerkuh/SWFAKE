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

import de.steamwar.gamecore.info.userId
import de.steamwar.gamecore.team.GameTeam
import de.steamwar.gamecore.team.TeamMember
import de.steamwar.gamecore.team.TeamSide
import de.steamwar.message.SubMessage
import de.steamwar.tntleague.colorByTeam
import de.steamwar.tntleague.config.TNTLeagueWorldConfig
import de.steamwar.tntleague.config.TeamConfig
import de.steamwar.tntleague.config.targetedBlocks
import de.steamwar.tntleague.game.TNTLeagueGame.WinReason
import de.steamwar.tntleague.game.TNTLeagueGame.updateFightinfo
import de.steamwar.tntleague.game.TNTLeagueGame.win
import de.steamwar.tntleague.message
import de.steamwar.tntleague.phase
import de.steamwar.tntleague.plugin
import net.kyori.adventure.text.Component
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.Sound
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import java.util.UUID

class TNTLeagueMember(val player: Player) : TeamMember {
    override val uuid: UUID = player.uniqueId
}

// TNTLeague has no scoreboard teams: the name tags of all players stay visible and friendly fire stays on
class TNTLeagueTeam(val config: TeamConfig, val side: TeamSide) :
    GameTeam<TNTLeagueMember>("TNTLeague${side.name}", message.parse(config.name.message, null, *config.name.params), config.color, joinScoreboardTeam = false) {

    val invites = mutableListOf<Player>()

    val localizedName: SubMessage
        get() = config.name

    val leaderPlayer: Player?
        get() = leader?.player

    val userIds: List<Int>
        get() = members.mapNotNull { it.player.userId }

    var isReady: Boolean = false
        set(value) {
            field = value
            leaderPlayer?.inventory?.setItem(4, readyItem())
            leaderPlayer?.let { it.playSound(it.location, Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 1f) }

            message.broadcastActionbar(if (value) "IS_READY" else "IS_NOT_READY", localizedName)

            if (value && opposite.isReady) {
                TNTLeagueGame.checkStart()
            }
        }

    var damagedBlocks: Int = 0
        set(value) {
            field = value
            if (value >= targetedBlocks) {
                win(this, WinReason.DESTROYED)
            }
        }

    var coins: Int = 0

    val opposite: TNTLeagueTeam
        get() = TNTLeagueGame.teams.opposite(this)

    val ergebnisInt: Int
        get() = when (side) {
            TeamSide.RED -> 2
            TeamSide.BLUE -> 3
        }

    fun join(player: Player): Boolean {
        val member = TNTLeagueMember(player)
        putMember(member, player.name)

        with(player) {
            teleport(config.worldConfig.spawnLocation)
            gameMode = GameMode.ADVENTURE
            inventory.clear()
            message.broadcast("JOIN_TEAM", player.name.colorByTeam(this@TNTLeagueTeam), localizedName)
        }

        if (leader == null) {
            lead(member)
        }

        updateFightinfo()

        return true
    }

    private fun lead(member: TNTLeagueMember?) {
        leader = member
        member?.player?.inventory?.apply {
            clear()
            setItem(4, readyItem())
        }
    }

    fun readyItem() =
        if (isReady) {
            ItemStack.of(Material.LIME_DYE).apply {
                itemMeta = itemMeta.apply {
                    displayName(Component.text(message.parse("READY", leaderPlayer)))
                }
            }
        } else {
            ItemStack.of(Material.RED_DYE).apply {
                itemMeta = itemMeta.apply {
                    displayName(Component.text(message.parse("NOT_READY", leaderPlayer)))
                }
            }
        }

    fun start() =
        members.forEach {
            with(it.player) {
                gameMode = GameMode.SURVIVAL
            }
        }

    fun leave(player: Player) {
        val wasLeader = leaderPlayer == player
        this[player]?.let { removeMember(it, player.name) }
        // The start countdown ran for the departed captain, the team readies again
        val restarted = wasLeader && TNTLeagueGame.state == TNTLeagueGame.GameState.STARTING
        if (restarted) {
            phase.switchTo(TNTLeagueGame.GameState.LOBBY)
            opposite.leaderPlayer?.inventory?.setItem(4, opposite.readyItem())
        }
        if (TNTLeagueGame.state == TNTLeagueGame.GameState.LOBBY) {
            if (members.isEmpty()) {
                // Only a player that may join this team, like a member of the event team, fills it
                plugin.server.onlinePlayers.firstOrNull { it != player && TNTLeagueGame.getTeam(it) == null && TNTLeagueGame.getFreeTeam(it) == this }?.run {
                    join(this)
                }
            }
            if (wasLeader) {
                // A player that joined the empty team already leads it
                if (leader == null) lead(members.firstOrNull())

                if (leader == null || restarted) {
                    isReady = false
                }
            }
        } else if (TNTLeagueGame.state == TNTLeagueGame.GameState.RUNNING) {
            if (members.isEmpty()) {
                win(this.opposite, WinReason.LEAVE)
            }
        }
    }

    fun remove(player: Player) {
        leave(player)
        with(player) {
            teleport(TNTLeagueWorldConfig.lobby)
            gameMode = GameMode.SPECTATOR
            inventory.clear()
            message.broadcast("QUIT_TEAM", player.name.colorByTeam(this@TNTLeagueTeam), localizedName)
        }
        updateFightinfo()
    }
}
