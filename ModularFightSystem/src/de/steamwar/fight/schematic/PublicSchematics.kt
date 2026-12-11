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

package de.steamwar.fight.schematic

import de.steamwar.sql.GameModeConfig
import de.steamwar.sql.SchematicNode
import org.bukkit.Material

/**
 * The public schematics of a game mode, for teams that chose none.
 */
object PublicSchematics {

    /**
     * A random public schematic: one of the configured ones, else one of the type or the sub types of the game mode.
     */
    fun random(config: GameModeConfig<Material, String>): SchematicNode? {
        config.Schematic.Publics.shuffled().firstNotNullOfOrNull { SchematicNode.getSchematicNode(it) }?.let { return it }

        return (listOf(config.Schematic.Type) + config.Schematic.SubTypes)
            .asSequence()
            .map { SchematicNode.getAllSchematicsOfType(0, it.toDB()) }
            .firstOrNull { it.isNotEmpty() }
            ?.random()
    }
}
