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

package de.steamwar.fight

import org.bukkit.entity.Player

/**
 * How the fight runs. The defaults are a normal fight, the plugins of the other kinds of servers (checks, replays)
 * change them in their onLoad with [ModularFightSystem.configure], before the fight starts.
 */
class FightSettings {

    /**
     * The fight runs its phases on its own: joining players lead the teams, countdowns advance the phases, win
     * conditions end the fight. Without it the fight only shows the arena and another plugin drives the phases, like the
     * replay player.
     */
    var runsItself = true

    /**
     * Joining players lead the teams and others can request to join them. Off, only the plugin that configured the
     * fight puts players into the teams.
     */
    var automaticTeams = true

    /**
     * The fight starts once one team is ready, for servers with only one team like checks.
     */
    var singleTeamStart = false

    /**
     * A team that chose no schematic gets a random public one when the schematics are pasted.
     */
    var publicSchematicFallback = true

    /**
     * Countdowns limit the time to choose a schematic and to prepare it.
     */
    var limitedSetup = true

    /**
     * After the fight the arena is reset and the next fight can start. Off, the server stops after the fight.
     */
    var restartAfterFight = true

    /**
     * Seconds the result is shown before the arena resets, null for the time of the game mode.
     */
    var spectateDuration: Int? = null

    /**
     * Players can not enter the area of the other team, for servers where one player tests both, like checks.
     */
    var teamAreaBorders = true

    /**
     * Fights are saved in the database, with the replay if one was recorded.
     */
    var saveStatistics = true

    /**
     * The players can not see the schematic of the other team, if the game mode hides it.
     */
    var techHider = true

    /**
     * The fight is reported to the lobby.
     */
    var reportToLobby = true

    /**
     * The server stops when the last player leaves.
     */
    var shutdownWhenEmpty = true

    /**
     * What `/skip` does instead of skipping the countdowns, for servers that drive the fight themselves.
     */
    var skipAction: ((Player) -> Unit)? = null

    /**
     * Joining players are kicked when one of the checks returns a message key, the reason for the player.
     */
    val joinChecks = mutableListOf<(Player) -> String?>()
}
