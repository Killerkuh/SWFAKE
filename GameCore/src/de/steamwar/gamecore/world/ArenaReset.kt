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

package de.steamwar.gamecore.world

import de.steamwar.core.CraftbukkitWrapper
import de.steamwar.gamecore.region.Region
import org.bukkit.Bukkit
import org.bukkit.World
import org.bukkit.WorldCreator
import org.bukkit.craftbukkit.CraftWorld
import org.bukkit.entity.Entity
import org.bukkit.entity.EntityType

/**
 * Resets the chunks of an arena to the backup world in the folder `backup` of the world.
 */
object ArenaReset {

    fun forceLoad(world: World, region: Region) {
        region.forEachChunk { chunkX, chunkZ ->
            world.loadChunk(chunkX, chunkZ)
            world.setChunkForceLoaded(chunkX, chunkZ, true)
        }
    }

    /**
     * Copies the blocks of the chunks of the region from the backup and removes all entities except players.
     *
     * @param removeEntity which entities to remove
     * @param beforeResend runs after the reset, before the chunks are sent to the players again
     */
    fun reset(world: World, region: Region, removeEntity: (Entity) -> Boolean = { true }, beforeResend: () -> Unit = {}) {
        val backup = WorldCreator(world.name + "/backup").createWorld() ?: error("The backup of ${world.name} is missing")
        region.forEachChunk { chunkX, chunkZ -> resetChunk(world, backup, chunkX, chunkZ) }
        Bukkit.unloadWorld(backup, false)

        world.entities.filter { it.type != EntityType.PLAYER && removeEntity(it) }.forEach { it.remove() }
        beforeResend()

        region.forEachChunk { chunkX, chunkZ ->
            Bukkit.getOnlinePlayers().forEach { CraftbukkitWrapper.sendChunk(it, chunkX, chunkZ) }
        }
    }

    private fun resetChunk(world: World, backup: World, chunkX: Int, chunkZ: Int) {
        val chunk = (world as CraftWorld).handle.getChunk(chunkX, chunkZ)
        val backupChunk = (backup as CraftWorld).handle.getChunk(chunkX, chunkZ)
        val sections = chunk.sections
        System.arraycopy(backupChunk.sections, 0, sections, 0, sections.size)
        chunk.blockEntities.keys.filter { it !in backupChunk.blockEntities }.forEach { chunk.removeBlockEntity(it) }
        chunk.heightmaps.clear()
        chunk.heightmaps.putAll(backupChunk.heightmaps)
    }
}
