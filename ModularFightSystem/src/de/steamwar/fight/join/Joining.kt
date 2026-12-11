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

package de.steamwar.fight.join

import de.steamwar.fight.fight.Fight
import de.steamwar.fight.fight.FightPhase
import de.steamwar.fight.fight.FightTeam
import de.steamwar.gamecore.message.parseForLogin
import de.steamwar.gamecore.phase.phases
import de.steamwar.sql.SteamwarUser
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerLoginEvent
import org.bukkit.event.player.PlayerQuitEvent

/**
 * Puts joining players into the teams: in normal fights the first players lead the teams, in events the members of the
 * event teams join theirs.
 */
class Joining(private val fight: Fight) {

    init {
        if (fight.settings.joinChecks.isNotEmpty()) fight.phases.listener(FightPhase.ALL, JoinChecks())
        if (fight.settings.automaticTeams) {
            val event = fight.event
            if (event != null) {
                fight.phases.listener(FightPhase.ALL, EventJoin())
            } else {
                fight.phases.listener(phases(FightPhase.PRE_LEADER_SETUP), NormalJoin())
                if (!fight.config.Arena.Leaveable) fight.phases.listener(phases(FightPhase.PRE_SCHEM_SETUP, FightPhase.POST_SCHEM_SETUP, FightPhase.PRE_RUNNING, FightPhase.RUNNING, FightPhase.SPECTATE), SpectatorJoin())
                fight.phases.listener(FightPhase.ALL, RequestCleanup())
            }
        }
    }

    private inner class JoinChecks : Listener {
        @EventHandler
        fun onLogin(event: PlayerLoginEvent) {
            val reason = fight.settings.joinChecks.firstNotNullOfOrNull { it(event.player) } ?: return
            @Suppress("DEPRECATION")
            event.disallow(PlayerLoginEvent.Result.KICK_OTHER, fight.message.parseForLogin(reason, event.player))
        }
    }

    /**
     * The designated leader of a team leads it, else the player leads the first team without leader.
     */
    private inner class NormalJoin : Listener {
        @EventHandler(priority = EventPriority.HIGH)
        fun onJoin(event: PlayerJoinEvent) {
            val player = event.player
            if (fight.team(player) != null) return

            val team = fight.teams.firstOrNull { it.designatedLeader == player.uniqueId } ?: fight.teams.firstOrNull { it.canBeLeader(player) }
            if (team != null) {
                team.addMember(player)
            } else {
                fight.hotbars.spectator.give(player, fight.hotbars.service)
            }
        }
    }

    /**
     * Players joining once the teams are led watch and can ask to join a team, fighters that are out ask to be revived.
     */
    private inner class SpectatorJoin : Listener {
        @EventHandler(priority = EventPriority.HIGH)
        fun onJoin(event: PlayerJoinEvent) {
            if (fight.fightPlayer(event.player)?.alive != true) fight.hotbars.spectator.give(event.player, fight.hotbars.service)
        }
    }

    private inner class RequestCleanup : Listener {
        @EventHandler
        fun onQuit(event: PlayerQuitEvent) = fight.joinRequests.remove(event.player)
    }

    /**
     * Members of the event teams join their team before the fight. When the fight is shown live, only participants and
     * referees may join.
     */
    private inner class EventJoin : Listener {

        private val event = fight.event!!

        private fun teamOf(teamId: Int): FightTeam? = when (teamId) {
            event.blueTeam.teamId -> fight.teams.blue
            event.redTeam.teamId -> fight.teams.red
            else -> null
        }

        @EventHandler
        fun onLogin(loginEvent: PlayerLoginEvent) {
            if (event.spectatePort == 0) return
            val player = loginEvent.player
            val teamId = SteamwarUser.get(player.uniqueId)?.team
            if (teamId != null && teamOf(teamId) != null || fight.isReferee(player)) return
            @Suppress("DEPRECATION")
            loginEvent.disallow(PlayerLoginEvent.Result.KICK_OTHER, fight.message.parseForLogin("NO_PARTICIPANT", player))
        }

        @EventHandler(priority = EventPriority.HIGH)
        fun onJoin(joinEvent: PlayerJoinEvent) {
            val player = joinEvent.player
            if (fight.isReferee(player) || fight.team(player) != null) return

            if (fight.phase in FightPhase.SETUP) {
                val team = when {
                    event.bothTeamsPublic -> if (fight.teams.red.size < fight.teams.blue.size) fight.teams.red else fight.teams.blue
                    else -> SteamwarUser.get(player.uniqueId)?.team?.let { teamOf(it) }
                        ?: if (event.redTeam.teamId == 0) fight.teams.red else if (event.blueTeam.teamId == 0) fight.teams.blue else null
                }
                if (team != null && team.size < event.maximumTeamMembers) {
                    team.addMember(player)
                    return
                }
            }

            @Suppress("DEPRECATION")
            if (event.spectatePort != 0) player.kickPlayer(fight.message.parse("NO_PARTICIPANT", player))
        }
    }
}
