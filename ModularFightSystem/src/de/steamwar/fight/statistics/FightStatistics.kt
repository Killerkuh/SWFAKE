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
                // The result is taken now, the next fight may already have reset it a tick later
                val result = Result()
                // A tick later: the recording is closed first
                Bukkit.getScheduler().runTask(fight.plugin, Runnable { save(result) })
            }
        }
    }

    private class PlayerResult(val userId: Int, val blue: Boolean, val kit: String, val kills: Int, val out: Boolean)

    private inner class Result {
        val win = when (fight.winner?.side) {
            null -> 0
            TeamSide.BLUE -> 1
            TeamSide.RED -> 2
        }
        val winReason = fight.winReason
        val startTime = this@FightStatistics.startTime
        val remaining = fight.timeOverCountdown?.remaining ?: 0
        val blueLeader = leaderId(fight.teams.blue)
        val redLeader = leaderId(fight.teams.red)
        val blueSchematic = fight.teams.blue.schematic.id.takeIf { it != 0 }
        val redSchematic = fight.teams.red.schematic.id.takeIf { it != 0 }
        val players = fight.teams.flatMap { it.members }.map {
            PlayerResult(it.userId, it.team.side == TeamSide.BLUE, it.kit.name, it.kills, !it.alive)
        }
        val eventFight = fight.event?.eventFight
    }

    private fun save(result: Result) {
        try {
            val fightId = FightRecord.create(
                fight.config.Schematic.Type.toDB(),
                fight.world.name,
                result.startTime,
                result.remaining,
                result.blueLeader,
                result.redLeader,
                result.blueSchematic,
                result.redSchematic,
                result.win,
                result.winReason,
            )

            result.players.forEach { FightPlayerRecord.create(fightId, it.userId, it.blue, it.kit, it.kills, it.out) }
            result.eventFight?.fight = fightId

            Bukkit.getPluginManager().callEvent(FightSavedEvent(fightId))
        } catch (e: Exception) {
            fight.plugin.logger.log(Level.SEVERE, "Could not save the fight", e)
        }
    }

    private fun leaderId(team: FightTeam): Int =
        team.leader?.userId ?: team.designatedLeader?.let { SteamwarUser.get(it)?.getId() } ?: 0
}
