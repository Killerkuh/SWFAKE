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

package de.steamwar.checkserver

import de.steamwar.command.SWCommand
import de.steamwar.entity.RBlockDisplay
import de.steamwar.entity.REntity
import de.steamwar.entity.REntityServer
import de.steamwar.fight.fight.Fight
import de.steamwar.message.Message
import de.steamwar.techhider.ObfuscationConfig
import net.minecraft.core.BlockPos
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.craftbukkit.CraftWorld
import org.bukkit.entity.Player
import org.bukkit.util.Transformation
import org.joml.Quaternionf
import org.joml.Vector3f

/**
 * Highlights the blocks of the schematic the tech hider hides but that have no full hitbox, they give the hidden tech
 * away.
 */
class HiderHighlightCommand(private val fight: Fight, private val messages: Message) : SWCommand("hiderhighlight") {

    private val entityServer = REntityServer()
    private val obfuscation = ObfuscationConfig.of(fight.config.Techhider)

    init {
        message = messages
    }

    @Register(description = ["HIDERHIGHLIGHT_HELP"])
    fun toggle(player: Player) {
        if (player in entityServer.players) {
            entityServer.removePlayer(player)
            messages.send("HIDERHIGHLIGHT_OFF", player)
            return
        }

        val highlighted = rebuild()
        entityServer.addPlayer(player)
        messages.send("HIDERHIGHLIGHT_ON", player, highlighted)
    }

    private fun rebuild(): Int {
        entityServer.entities.forEach(REntity::die)

        val level = (fight.world as CraftWorld).handle
        val position = BlockPos.MutableBlockPos()
        val region = fight.teams.blue.pasteRegion
        var highlighted = 0
        for (x in region.minX until region.maxX) {
            for (z in region.minZ until region.maxZ) {
                for (y in region.minY until region.maxY) {
                    val state = level.getBlockState(position.set(x, y, z))
                    if (!obfuscation.hidesBlockState(state) || state.isCollisionShapeFullBlock(level, position)) continue

                    RBlockDisplay(entityServer, Location(fight.world, x.toDouble(), y.toDouble(), z.toDouble())).apply {
                        setBlock(HIGHLIGHT)
                        setTransform(TRANSFORM)
                    }
                    highlighted++
                }
            }
        }
        return highlighted
    }

    private companion object {
        val HIGHLIGHT = Material.RED_STAINED_GLASS.createBlockData()
        val TRANSFORM = Transformation(Vector3f(-0.005f), Quaternionf(), Vector3f(1.01f), Quaternionf())
    }
}
