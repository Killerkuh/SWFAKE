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

package de.steamwar.fight.statistics

import de.steamwar.fight.event.FightSavedEvent
import de.steamwar.fight.fight.Fight
import de.steamwar.fight.fight.FightPhase
import de.steamwar.fight.fight.FightTeam
import de.steamwar.gamecore.phase.phases
import de.steamwar.gamecore.team.TeamSide
import de.steamwar.sql.SteamwarUser
import org.bukkit.Bukkit
import java.sql.Timestamp
import java.time.Instant
import java.util.logging.Level
import de.steamwar.sql.Fight as FightRecord
import de.steamwar.sql.FightPlayer as FightPlayerRecord

/**
 * Saves the fight with its players in the database and stores the result of event fights.
 */
class FightStatistics(private val fight: Fight) {

    private var startTime = Timestamp.from(Instant.now())

    init {
        if (fight.settings.saveStatistics) {
            fight.phases.onEnter(phases(FightPhase.RUNNING)) { startTime = Timestamp.from(Instant.now()) }
            fight.phases.onEnter(phases(FightPhase.SPECTATE)) {
                fight.event?.recordResult(fight.winner?.side)
                // A tick later: the recording is closed first
                Bukkit.getScheduler().runTask(fight.plugin, Runnable { save() })
            }
        }
    }

    private fun save() {
        val winner = fight.winner
        val win = when (winner?.side) {
            null -> 0
            TeamSide.BLUE -> 1
            TeamSide.RED -> 2
        }

        try {
            val fightId = FightRecord.create(
                fight.config.Schematic.Type.toDB(),
                fight.world.name,
                startTime,
                fight.timeOverCountdown?.remaining ?: 0,
                leaderId(fight.teams.blue),
                leaderId(fight.teams.red),
                fight.teams.blue.schematic.id.takeIf { it != 0 },
                fight.teams.red.schematic.id.takeIf { it != 0 },
                win,
                fight.winReason,
            )

            fight.teams.flatMap { it.members }.forEach {
                FightPlayerRecord.create(fightId, it.userId, it.team.side == TeamSide.BLUE, it.kit.name, it.kills, !it.alive)
            }
            fight.event?.eventFight?.fight = fightId

            Bukkit.getPluginManager().callEvent(FightSavedEvent(fightId))
        } catch (e: Exception) {
            fight.plugin.logger.log(Level.SEVERE, "Could not save the fight", e)
        }
    }

    private fun leaderId(team: FightTeam): Int =
        team.leader?.userId ?: team.designatedLeader?.let { SteamwarUser.get(it)?.getId() } ?: 0
}
