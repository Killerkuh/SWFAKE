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

import de.steamwar.gamecore.phase.allPhases
import de.steamwar.gamecore.phase.allPhasesExcept
import de.steamwar.gamecore.phase.phases

/**
 * The phases of a fight. The names are reported to the lobby, keep them.
 */
enum class FightPhase {
    /** Waiting for the leaders of both teams */
    PRE_LEADER_SETUP,

    /** The leaders choose their schematics */
    PRE_SCHEM_SETUP,

    /** The schematics are pasted, the teams prepare them */
    POST_SCHEM_SETUP,

    /** The players have their kits, the fight starts soon */
    PRE_RUNNING,

    /** The fight */
    RUNNING,

    /** The fight is decided */
    SPECTATE;

    companion object {
        val ALL = allPhases<FightPhase>()
        val SETUP = phases(PRE_LEADER_SETUP, PRE_SCHEM_SETUP, POST_SCHEM_SETUP)
        val INGAME = phases(PRE_RUNNING, RUNNING)

        /** The teams can not change anymore */
        val TEAM_FIX = phases(PRE_RUNNING, RUNNING, SPECTATE)

        /** The schematics are in the arena */
        val SCHEMATIC_PASTED = allPhasesExcept(PRE_LEADER_SETUP, PRE_SCHEM_SETUP)

        /** The part of the fight that is worth recording */
        val RECORDED = allPhasesExcept(PRE_LEADER_SETUP, PRE_SCHEM_SETUP, SPECTATE)
        val NOT_RUNNING = allPhasesExcept(RUNNING)
        val NOT_INGAME = allPhasesExcept(PRE_RUNNING, RUNNING)
        val NOT_SPECTATE = allPhasesExcept(SPECTATE)
    }
}
