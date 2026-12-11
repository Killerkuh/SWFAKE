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

package de.steamwar.fight.arena

import de.steamwar.gamecore.region.Region
import de.steamwar.gamecore.team.TeamSide
import de.steamwar.sql.GameModeConfig
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.util.Vector

/**
 * Where a team builds and spawns.
 *
 * @param paste the region of the schematic
 * @param extend the schematic region with the border around it, the team area
 * @param rotate the schematic is turned by 180 degrees, it faces the other team
 */
class TeamArea(val spawn: Location, val paste: Region, val extend: Region, val rotate: Boolean)

/**
 * The geometry of the arena, from the size of the schematics of the game mode and the corner of the blue team in the
 * world config. The red team is at the blue team moved by `BlueToRed`.
 */
class Arena(val world: World, config: GameModeConfig<Material, String>, worldConfig: ConfigurationSection) {

    val blue: TeamArea
    val red: TeamArea

    /** The arena, from one team area to the other */
    val region: Region

    /** Where players may move */
    val playerRegion: Region

    val spectatorSpawn: Location
    val blueToRedX: Int
    val blueToRedZ: Int

    init {
        val size = config.Schematic.Size
        val arenaConfig = config.Arena

        val blueCornerX = worldConfig.getInt("BlueCorner.x")
        val blueCornerY = worldConfig.getInt("BlueCorner.y")
        val blueCornerZ = worldConfig.getInt("BlueCorner.z")
        val underBorder = worldConfig.getInt("UnderBorder", blueCornerY)

        blueToRedX = worldConfig.getInt("BlueToRed.x", 0)
        val blueToRedY = worldConfig.getInt("BlueToRed.y", 0)
        blueToRedZ = worldConfig.getInt("BlueToRed.z", size.z + 50)

        val redCornerX = blueToRedX + blueCornerX
        val redCornerY = blueToRedY + blueCornerY
        val redCornerZ = blueToRedZ + blueCornerZ

        val bluePasteX = blueCornerX + size.x / 2
        val bluePasteZ = blueCornerZ + size.z / 2
        val redPasteX = bluePasteX + blueToRedX
        val redPasteZ = bluePasteZ + blueToRedZ

        val blueSpawn = Location(
            world,
            bluePasteX + 0.5 + arenaConfig.SpawnOffset.x,
            blueCornerY + 0.5 + arenaConfig.SpawnOffset.y,
            bluePasteZ + 0.5 + arenaConfig.SpawnOffset.z,
        )
        val redSpawn = Location(
            world,
            redPasteX + 0.5 - arenaConfig.SpawnOffset.x,
            redCornerY + 0.5 + arenaConfig.SpawnOffset.y,
            redPasteZ + 0.5 - arenaConfig.SpawnOffset.z,
        )
        spectatorSpawn = Location(
            world,
            bluePasteX + blueToRedX / 2.0,
            blueCornerY + blueToRedY / 2.0 + size.y / 2.0,
            bluePasteZ + blueToRedZ / 2.0,
        )

        // The teams look at each other
        val blueToRed = blueSpawn.toVector().subtract(redSpawn.toVector())
        val pitch = Math.toDegrees(blueToRed.angle(blueToRed.clone().setY(0)).toDouble())
        val yaw = Math.toDegrees(blueToRed.clone().setY(0).angle(Vector(0, 0, 1)).toDouble())
        blueSpawn.yaw = yaw.toFloat() + 180
        blueSpawn.pitch = pitch.toFloat()
        redSpawn.yaw = yaw.toFloat()
        redSpawn.pitch = -pitch.toFloat()

        var redRotate: Boolean
        var blueRotate: Boolean
        val arenaMinX: Int
        val arenaMaxX: Int
        if (blueToRedX > 0) {
            arenaMinX = blueCornerX - arenaConfig.Schem2Border.x
            arenaMaxX = redCornerX + size.x + arenaConfig.Schem2Border.x
            redRotate = true
            blueRotate = false
        } else {
            arenaMinX = redCornerX - arenaConfig.Schem2Border.x
            arenaMaxX = blueCornerX + size.x + arenaConfig.Schem2Border.x
            redRotate = false
            blueRotate = true
        }
        val arenaMinZ: Int
        val arenaMaxZ: Int
        if (blueToRedZ > 0) {
            arenaMinZ = blueCornerZ - arenaConfig.Schem2Border.z
            arenaMaxZ = redCornerZ + size.z + arenaConfig.Schem2Border.z
            redRotate = true
            blueRotate = false
        } else {
            arenaMinZ = redCornerZ - arenaConfig.Schem2Border.z
            arenaMaxZ = blueCornerZ + size.z + arenaConfig.Schem2Border.z
            if (blueToRedZ != 0) {
                redRotate = false
                blueRotate = true
            }
        }
        if (!config.Schematic.Rotate) {
            redRotate = false
            blueRotate = false
        }

        val border = arenaConfig.BorderFromSchematic
        val bluePaste = Region.ofSize(blueCornerX, blueCornerY, blueCornerZ, size.x, size.y, size.z)
        val redPaste = Region.ofSize(redCornerX, redCornerY, redCornerZ, size.x, size.y, size.z)
        blue = TeamArea(blueSpawn, bluePaste, bluePaste.extend(border, border, border), blueRotate)
        red = TeamArea(redSpawn, redPaste, redPaste.extend(border, border, border), redRotate)

        region = Region(arenaMinX, blueCornerY - border, arenaMinZ, arenaMaxX, blueCornerY + size.y + border, arenaMaxZ)
        playerRegion = Region(arenaMinX, underBorder, arenaMinZ, arenaMaxX, world.maxHeight, arenaMaxZ)
    }

    /** The blue team is at the negative z side */
    val blueNegativeZ: Boolean
        get() = blueToRedZ > 0

    operator fun get(side: TeamSide) = when (side) {
        TeamSide.BLUE -> blue
        TeamSide.RED -> red
    }

    /**
     * The team whose schematic is not rotated.
     */
    val unrotatedSide: TeamSide
        get() = if (blueNegativeZ) TeamSide.BLUE else TeamSide.RED
}
