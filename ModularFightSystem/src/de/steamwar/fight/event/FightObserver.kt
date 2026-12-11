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

package de.steamwar.fight.event

import de.steamwar.fight.fight.FightTeam
import de.steamwar.gamecore.message.LocalizedMessage
import org.bukkit.Sound

/**
 * What the fight shows to everyone, for plugins that pass it on, like the recording of the replay.
 */
interface FightObserver {

    fun subtitle(message: LocalizedMessage) {
        // Not observed
    }

    fun bossBar(leftBlueProgress: Double, leftRedProgress: Double, leftBlueText: LocalizedMessage, leftRedText: LocalizedMessage) {
        // Not observed
    }

    /**
     * @param key message key of the countdown with the time as first and [appendix] as second parameter
     */
    fun countdown(key: String, displayTime: Int, appendix: LocalizedMessage) {
        // Not observed
    }

    fun win(winner: FightTeam?, subtitle: LocalizedMessage) {
        // Not observed
    }

    /**
     * A sound all players hear.
     */
    fun sound(sound: Sound, volume: Float, pitch: Float) {
        // Not observed
    }

    /**
     * The schematic of the team is pasted.
     *
     * @param schematicId the schematic, 0 for none
     * @param changedRotation the schematic is pasted turned around compared to the default of the team
     */
    fun schematicPasted(team: FightTeam, schematicId: Int, changedRotation: Boolean) {
        // Not observed
    }
}
