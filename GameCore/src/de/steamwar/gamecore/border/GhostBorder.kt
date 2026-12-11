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

package de.steamwar.gamecore.border

import de.steamwar.gamecore.phase.PhaseFeature
import de.steamwar.gamecore.region.Region
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin
import org.bukkit.scheduler.BukkitTask
import java.util.UUID

/**
 * Keeps the players added to it inside (or outside) of a region. The players see barriers where the border is close to
 * them, players crossing it are teleported back to their last position.
 *
 * @param keepInside true keeps the players inside of the region, false outside of it
 * @param onReset tells the player why they were teleported back
 */
class GhostBorder(
    private val plugin: Plugin,
    private val world: World,
    private val region: Region,
    private val keepInside: Boolean,
    private val ghostRange: Int,
    private val onReset: (Player) -> Unit,
) : PhaseFeature {

    private val ghostBarriers = HashMap<UUID, MutableSet<Block>>()
    private val lastLocation = HashMap<UUID, Location>()
    private val ghostSize = 2 * ghostRange + 1
    private var task: BukkitTask? = null

    fun add(player: Player) {
        if (ghostBarriers.containsKey(player.uniqueId)) return
        ghostBarriers[player.uniqueId] = HashSet()
        lastLocation[player.uniqueId] = player.location
    }

    operator fun contains(player: Player) = ghostBarriers.containsKey(player.uniqueId)

    fun remove(player: Player) {
        lastLocation.remove(player.uniqueId)
        val blocks = ghostBarriers.remove(player.uniqueId) ?: return
        if (!player.isOnline) return
        blocks.forEach { sendChange(player, it, Material.AIR) }
    }

    override fun enable() {
        task = Bukkit.getScheduler().runTaskTimer(plugin, Runnable { run() }, 1, 1)
    }

    override fun disable() {
        task?.cancel()
        task = null
        ghostBarriers.forEach { (uuid, blocks) ->
            val player = Bukkit.getPlayer(uuid) ?: return@forEach
            blocks.forEach { sendChange(player, it, Material.AIR) }
            blocks.clear()
        }
    }

    private fun run() {
        ghostBarriers.keys.filter { Bukkit.getPlayer(it) == null }.forEach {
            ghostBarriers.remove(it)
            lastLocation.remove(it)
        }

        for ((uuid, ghostBlocks) in ghostBarriers) {
            val player = Bukkit.getPlayer(uuid) ?: continue
            val location = player.location
            if (region.containsPlayerAt(location) != keepInside) {
                player.teleport(lastLocation.getValue(uuid))
                onReset(player)
                continue
            }

            val ghostRegion = Region.ofSize(location.blockX - ghostRange, location.blockY - ghostRange, location.blockZ - ghostRange, ghostSize, ghostSize, ghostSize)
            ghostBlocks.removeIf { block ->
                if (block !in ghostRegion) {
                    sendChange(player, block, Material.AIR)
                    true
                } else {
                    false
                }
            }

            borderWalls().forEach { wall ->
                wall.intersection(ghostRegion).forEachBlock { x, y, z ->
                    val block = world.getBlockAt(x, y, z)
                    if (ghostBlocks.add(block)) sendChange(player, block, Material.BARRIER)
                }
            }
            lastLocation[uuid] = location
        }
    }

    /**
     * The walls of blocks the player sees as barriers: just outside of the region for players inside, at the edge of the
     * region for players outside.
     */
    private fun borderWalls(): List<Region> = with(region) {
        if (keepInside) {
            listOf(
                Region.ofSize(minX - 1, minY, minZ, 1, sizeY, sizeZ),
                Region.ofSize(minX, minY - 1, minZ, sizeX, 1, sizeZ),
                Region.ofSize(minX, minY, minZ - 1, sizeX, sizeY, 1),
                Region.ofSize(maxX, minY, minZ, 1, sizeY, sizeZ),
                Region.ofSize(minX, maxY, minZ, sizeX, 1, sizeZ),
                Region.ofSize(minX, minY, maxZ, sizeX, sizeY, 1),
            )
        } else {
            listOf(
                Region.ofSize(minX, minY, minZ, 1, sizeY, sizeZ),
                Region.ofSize(minX, minY, minZ, sizeX, 1, sizeZ),
                Region.ofSize(minX, minY, minZ, sizeX, sizeY, 1),
                Region.ofSize(maxX - 1, minY, minZ, 1, sizeY, sizeZ),
                Region.ofSize(minX, maxY - 1, minZ, sizeX, 1, sizeZ),
                Region.ofSize(minX, minY, maxZ - 1, sizeX, sizeY, 1),
            )
        }
    }

    private fun sendChange(player: Player, block: Block, type: Material) {
        if (block.type == Material.AIR) player.sendBlockChange(block.location, type.createBlockData())
    }
}
