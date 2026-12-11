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

package de.steamwar.fight.rules

import de.steamwar.fight.event.BoardingEvent
import de.steamwar.fight.event.TeamDeathEvent
import de.steamwar.fight.event.TeamLeaveEvent
import de.steamwar.fight.event.TeamSpawnEvent
import de.steamwar.fight.fight.Fight
import de.steamwar.fight.fight.FightPhase
import de.steamwar.fight.fight.FightPlayer
import de.steamwar.fight.fight.FightTeam
import de.steamwar.gamecore.border.GhostBorder
import de.steamwar.gamecore.phase.phases
import de.steamwar.gamecore.region.Region
import net.md_5.bungee.api.ChatMessageType
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerMoveEvent
import org.bukkit.event.player.PlayerQuitEvent

/**
 * Keeps spectators in the arena and out of the team areas, and fighters in their team area until they may board.
 */
class Borders(private val fight: Fight) {

    private fun border(region: Region, keepInside: Boolean, ghostRange: Int, message: String) =
        GhostBorder(fight.plugin, fight.world, region, keepInside, ghostRange) { fight.message.sendPrefixless(message, it, ChatMessageType.ACTION_BAR) }
            .also { fight.phases.bind(FightPhase.ALL, it) }

    private val spectatorBorder = border(fight.arena.playerRegion, true, 5, "NO_ARENA_LEAVING")
    private val playerBorder = border(fight.arena.playerRegion.to2d(), true, 5, "NO_ARENA_LEAVING")

    init {
        fight.phases.listener(FightPhase.ALL, ArenaBorder())
        fight.phases.task(phases(FightPhase.RUNNING), 2, 2) { damageBelowArena() }
        if (!fight.config.Arena.GroundWalkable) fight.phases.listener(FightPhase.NOT_RUNNING, GroundNotWalkable())
        if (fight.settings.teamAreaBorders) fight.teams.forEach { TeamAreaBorder(it) }
    }

    private fun damageBelowArena() {
        fight.teams.flatMap { it.members }.filter { it.alive && it.online && it.player.location.y <= fight.arena.playerRegion.minY }.forEach { it.player.damage(1.0) }
    }

    private fun addToSpectators(player: Player) {
        if (fight.config.Arena.Leaveable || !player.isOnline || player in playerBorder) return
        spectatorBorder.add(player)
    }

    private inner class ArenaBorder : Listener {
        @EventHandler
        fun onJoin(event: PlayerJoinEvent) = addToSpectators(event.player)

        @EventHandler
        fun onTeamSpawn(event: TeamSpawnEvent) {
            val player = event.fightPlayer.player
            spectatorBorder.remove(player)
            playerBorder.add(player)
        }

        @EventHandler
        fun onTeamDeath(event: TeamDeathEvent) = leftFight(event.fightPlayer.player)

        @EventHandler
        fun onTeamLeave(event: TeamLeaveEvent) = leftFight(event.fightPlayer.player)

        private fun leftFight(player: Player) {
            playerBorder.remove(player)
            addToSpectators(player)
        }

        @EventHandler
        fun onQuit(event: PlayerQuitEvent) {
            spectatorBorder.remove(event.player)
        }
    }

    /**
     * Outside of the fight, fighters that fall below the arena are sent back to their spawn.
     */
    private inner class GroundNotWalkable : Listener {
        @EventHandler
        fun onMove(event: PlayerMoveEvent) {
            val player = event.player
            if (event.to.y > fight.arena.playerRegion.minY || player !in playerBorder) return
            fight.team(player)?.let { player.teleport(it.spawn) }
        }
    }

    /**
     * Spectators stay out of the team area, its members inside until they may board.
     */
    private inner class TeamAreaBorder(private val team: FightTeam) : Listener {

        private val spectatorBorder = border(team.extendRegion, false, 5, "NO_TEAMAREA")
        private val boardingBorder = border(team.extendRegion.to2d(), true, 1, "NO_ENTERN")

        init {
            fight.phases.listener(FightPhase.ALL, this)
            fight.phases.onEnter(phases(FightPhase.SPECTATE)) { fight.teams.flatMap { it.members }.forEach(::toSpectator) }
        }

        private fun toSpectator(fightPlayer: FightPlayer) {
            if (!fightPlayer.online) return
            if (fightPlayer.team == team) boardingBorder.remove(fightPlayer.player) else spectatorBorder.add(fightPlayer.player)
        }

        @EventHandler
        fun onJoin(event: PlayerJoinEvent) {
            val player = event.player
            if (fight.team(player) != team && !fight.isReferee(player)) spectatorBorder.add(player)
        }

        @EventHandler
        fun onTeamSpawn(event: TeamSpawnEvent) {
            if (event.fightPlayer.team != team) return
            spectatorBorder.remove(event.fightPlayer.player)
            boardingBorder.add(event.fightPlayer.player)
        }

        @EventHandler
        fun onTeamLeave(event: TeamLeaveEvent) {
            val player = event.fightPlayer.player
            if (!player.isOnline) return
            spectatorBorder.add(player)
            if (event.fightPlayer.team == team) boardingBorder.remove(player)
        }

        @EventHandler
        fun onBoarding(event: BoardingEvent) {
            val player = event.fightPlayer.player
            if (event.fightPlayer.team == team) boardingBorder.remove(player) else spectatorBorder.remove(player)
        }

        @EventHandler
        fun onTeamDeath(event: TeamDeathEvent) = toSpectator(event.fightPlayer)

        @EventHandler
        fun onQuit(event: PlayerQuitEvent) {
            spectatorBorder.remove(event.player)
            boardingBorder.remove(event.player)
        }
    }
}
