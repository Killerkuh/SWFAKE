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

package de.steamwar.fight.fight

import de.steamwar.gamecore.team.TeamSide
import de.steamwar.sql.Event
import de.steamwar.sql.EventFight
import de.steamwar.sql.EventRelation
import de.steamwar.sql.Referee
import de.steamwar.sql.SteamwarUser
import de.steamwar.sql.Team
import org.bukkit.entity.Player
import java.util.UUID

/**
 * The event fight the server hosts, started with `-DfightID`.
 */
class EventFightSetup(val eventFight: EventFight) {

    val blueTeam: Team = Team.byId(eventFight.teamBlue) ?: error("Team ${eventFight.teamBlue} of event fight ${eventFight.fightID} is missing")
    val redTeam: Team = Team.byId(eventFight.teamRed) ?: error("Team ${eventFight.teamRed} of event fight ${eventFight.fightID} is missing")

    /** Both teams are made of random players, not of SteamWar teams */
    val bothTeamsPublic = blueTeam.teamId == 0 && redTeam.teamId == 0

    private val referees: Set<UUID> = Referee.get(eventFight.eventID).mapNotNull { SteamwarUser.byId(it)?.uuid }.toSet()

    val maximumTeamMembers: Int
    val publicSchematicsOnly: Boolean

    /** Port of the server that shows the fight live, 0 for none */
    val spectatePort: Int = eventFight.spectatePort ?: 0

    init {
        val event = Event.byId(eventFight.eventID) ?: error("Event ${eventFight.eventID} is missing")
        if (bothTeamsPublic) {
            maximumTeamMembers = Int.MAX_VALUE
            publicSchematicsOnly = true
        } else {
            maximumTeamMembers = event.maximumTeamMembers
            publicSchematicsOnly = event.publicSchemsOnly()
        }
    }

    fun isReferee(player: Player) = player.uniqueId in referees

    fun teamOf(side: TeamSide) = when (side) {
        TeamSide.BLUE -> blueTeam
        TeamSide.RED -> redTeam
    }

    /**
     * Stores the result and advances the event to the fights that depend on it.
     */
    fun recordResult(winner: TeamSide?) {
        eventFight.ergebnis = when (winner) {
            null -> 0
            TeamSide.BLUE -> 1
            TeamSide.RED -> 2
        }

        eventFight.dependents.forEach(EventRelation::apply)
        eventFight.group.ifPresent { group ->
            if (group.lastFight.map { it.fightID }.orElse(-1) == eventFight.fightID && !group.needsTieBreak()) {
                group.dependents.forEach(EventRelation::apply)
            }
        }
    }

    companion object {
        fun load(fightId: Int): EventFightSetup = EventFightSetup(EventFight.byId(fightId) ?: error("Event fight $fightId is missing"))
    }
}
