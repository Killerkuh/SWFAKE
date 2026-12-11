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

package de.steamwar.fight.rules

import de.steamwar.fight.fight.Fight
import de.steamwar.fight.fight.FightPhase
import de.steamwar.fight.fight.FightTeam
import de.steamwar.gamecore.phase.phases
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.block.PistonMoveReaction
import org.bukkit.block.data.Waterlogged
import org.bukkit.entity.AbstractArrow
import org.bukkit.entity.Arrow
import org.bukkit.entity.EntityType
import org.bukkit.entity.Player
import org.bukkit.entity.Pose
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockFadeEvent
import org.bukkit.event.block.BlockFormEvent
import org.bukkit.event.block.BlockPistonExtendEvent
import org.bukkit.event.block.BlockPistonRetractEvent
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.event.entity.EntityExplodeEvent
import org.bukkit.event.entity.EntityPickupItemEvent
import org.bukkit.event.entity.EntitySpawnEvent
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.event.player.PlayerSwapHandItemsEvent
import org.bukkit.util.Vector

/**
 * How blocks, water and projectiles behave in the arena.
 */
class ArenaPhysics(private val fight: Fight) {

    private val arenaConfig = fight.config.Arena

    init {
        val pistonPhases = if (arenaConfig.AllowMissiles) FightPhase.SETUP else FightPhase.ALL
        fight.phases.listener(pistonPhases, Pistons())
        fight.phases.listener(FightPhase.ALL, BlockPlaceCollision())
        fight.phases.listener(FightPhase.NOT_INGAME, DenyInventoryMovement())
        if (arenaConfig.DisableSnowMelt) fight.phases.listener(FightPhase.ALL, NoSnowMelt())
        if (arenaConfig.DisabledBlockForms.isNotEmpty()) fight.phases.listener(FightPhase.ALL, NoBlockForms())
        if (fight.settings.runsItself) fight.phases.listener(phases(FightPhase.RUNNING), WaterRemover())
        if (fight.config.Techhider.Active) fight.phases.task(phases(FightPhase.RUNNING), 1, 1) { stopArrowsThroughHiddenBlocks() }
    }

    private fun inTeamArea(block: Block) = fight.teams.any { block in it.extendRegion }

    /**
     * Pistons may not move blocks out of the team areas.
     */
    private inner class Pistons : Listener {
        @EventHandler
        fun onExtend(event: BlockPistonExtendEvent) {
            if (event.block !in fight.arena.region) return
            val leaves = event.blocks.any { !inTeamArea(it.getRelative(event.direction)) && it.pistonMoveReaction != PistonMoveReaction.BREAK }
            if (leaves) event.isCancelled = true
        }

        @EventHandler
        fun onRetract(event: BlockPistonRetractEvent) {
            if (event.block !in fight.arena.region) return
            if (event.blocks.any { !inTeamArea(it) }) event.isCancelled = true
        }
    }

    /**
     * Players can not place solid blocks inside of themselves.
     */
    private inner class BlockPlaceCollision : Listener {
        @EventHandler
        fun onBlockPlace(event: BlockPlaceEvent) {
            val block = event.block
            if (!block.type.isSolid) return

            val player = event.player
            val height = when {
                player.pose == Pose.SWIMMING -> 0.6
                player.isSneaking -> 1.5
                else -> 1.8
            }
            val min = player.location.add(-0.3, 0.0, -0.3)
            val max = player.location.add(0.3, height, 0.3)
            val blockMin = block.location
            val blockMax = block.location.add(1.0, 1.0, 1.0)
            val apart = max.x <= blockMin.x || min.x >= blockMax.x || max.y <= blockMin.y || min.y >= blockMax.y || max.z <= blockMin.z || min.z >= blockMax.z
            if (!apart) event.isCancelled = true
        }
    }

    /**
     * Outside of the fight, the inventories are fixed.
     */
    private inner class DenyInventoryMovement : Listener {
        @EventHandler
        fun onClick(event: InventoryClickEvent) {
            event.isCancelled = true
        }

        @EventHandler
        fun onDrag(event: InventoryDragEvent) {
            event.isCancelled = true
        }

        @EventHandler
        fun onPickup(event: EntityPickupItemEvent) {
            if (event.entity is Player) event.isCancelled = true
        }

        @EventHandler
        fun onSwapItems(event: PlayerSwapHandItemsEvent) {
            if (fight.isFighting(event.player)) event.isCancelled = true
        }
    }

    private inner class NoSnowMelt : Listener {
        private val melting = setOf(Material.SNOW_BLOCK, Material.SNOW, Material.ICE)

        @EventHandler
        fun onFade(event: BlockFadeEvent) {
            if (event.block in fight.arena.region && event.block.type in melting) event.isCancelled = true
        }
    }

    private inner class NoBlockForms : Listener {
        @EventHandler
        fun onForm(event: BlockFormEvent) {
            if (event.block in fight.arena.region && event.newState.type in arenaConfig.DisabledBlockForms) event.isCancelled = true
        }
    }

    /**
     * Explosions remove the water around them in the team areas. TNT from one team removes the water where it explodes
     * in the other team area, if the game mode allows water damage.
     */
    private inner class WaterRemover : Listener {

        private val minY = fight.teams.blue.pasteRegion.minY + arenaConfig.WaterDepth
        private val spawnedBy = HashMap<Int, FightTeam>()

        init {
            fight.phases.onEnter(phases(FightPhase.RUNNING)) { spawnedBy.clear() }
        }

        @EventHandler
        fun onSpawn(event: EntitySpawnEvent) {
            if (event.entityType != EntityType.TNT) return
            fight.teams.firstOrNull { event.location in it.extendRegion }?.let { spawnedBy[event.entity.entityId] = it }
        }

        @EventHandler
        fun onExplode(event: EntityExplodeEvent) {
            if (event.entityType == EntityType.WIND_CHARGE && !arenaConfig.WindchargesDestroyWater) return

            // No drops
            event.yield = 0f
            val spawner = spawnedBy.remove(event.entity.entityId)
            if (arenaConfig.WaterDamage && spawner != null && event.location !in spawner.extendRegion) {
                val center = event.location.block
                for (x in -1..1) for (y in -1..1) for (z in -1..1) removeWater(center.getRelative(x, y, z))
            }
            event.blockList().forEach(::removeWaterAround)
        }

        private fun removeWaterAround(block: Block) {
            listOf(BlockFace.UP, BlockFace.EAST, BlockFace.WEST, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.DOWN).forEach { removeWater(block.getRelative(it)) }
        }

        private fun removeWater(block: Block) {
            if (!inTeamArea(block)) return

            val removed = when {
                block.type == Material.WATER || block.type == Material.LAVA || block.type == Material.BUBBLE_COLUMN -> true
                (block.blockData as? Waterlogged)?.isWaterlogged == true -> true
                else -> false
            }
            if (!removed) return

            block.type = Material.AIR
            if (block.y >= minY) removeWaterAround(block)
        }
    }

    /**
     * Arrows of players that would fly through hidden blocks are removed, they would reveal them.
     */
    private fun stopArrowsThroughHiddenBlocks() {
        fight.world.getEntitiesByClass(AbstractArrow::class.java).forEach { arrow ->
            val shooter = arrow.shooter as? Player ?: return@forEach
            if (ignoredArrow(arrow)) return@forEach

            val previous = if (arrow.ticksLived == 0) shooter.eyeLocation else arrow.location.toVector().subtract(arrow.velocity).toLocation(arrow.world)
            if (passesHiddenBlock(arrow.location.block, previous.block)) arrow.remove()
        }
    }

    private fun ignoredArrow(arrow: AbstractArrow): Boolean {
        val location = arrow.location
        val fromNegativeZ = arrow.velocity.z > 0
        val overMid = location.z > fight.arena.spectatorSpawn.z
        if (fromNegativeZ == overMid || location !in fight.arena.region) return true
        return (arrow is Arrow && arrow.isInBlock) || arrow.velocity == Vector(0, 0, 0)
    }

    private fun passesHiddenBlock(start: Block, end: Block): Boolean {
        val faces = listOf(BlockFace.UP, BlockFace.DOWN, BlockFace.EAST, BlockFace.WEST, BlockFace.NORTH, BlockFace.SOUTH)
        val target: Location = end.location
        var cursor = start
        while (cursor.location != target) {
            cursor = cursor.getRelative(faces.minBy { cursor.getRelative(it).location.distance(target) })
            if (cursor.type in fight.config.Techhider.HiddenBlocks) return true
        }
        return false
    }
}
