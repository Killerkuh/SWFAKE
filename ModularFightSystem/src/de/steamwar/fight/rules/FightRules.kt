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
import de.steamwar.fight.fight.FightPlayer
import de.steamwar.gamecore.message.LocalizedMessage
import de.steamwar.gamecore.phase.phases
import net.md_5.bungee.api.ChatMessageType
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.Sound
import org.bukkit.Tag
import org.bukkit.block.Block
import org.bukkit.block.data.type.Dispenser
import org.bukkit.block.data.type.DriedGhast
import org.bukkit.entity.Arrow
import org.bukkit.entity.Entity
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import org.bukkit.entity.TNTPrimed
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockDispenseEvent
import org.bukkit.event.block.BlockFromToEvent
import org.bukkit.event.block.BlockGrowEvent
import org.bukkit.event.block.BlockIgniteEvent
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.event.entity.EntityDamageByEntityEvent
import org.bukkit.event.entity.EntityDamageEvent
import org.bukkit.event.entity.EntityDeathEvent
import org.bukkit.event.entity.EntityExplodeEvent
import org.bukkit.event.entity.EntityPickupItemEvent
import org.bukkit.event.entity.FoodLevelChangeEvent
import org.bukkit.event.entity.PlayerDeathEvent
import org.bukkit.event.entity.ProjectileLaunchEvent
import org.bukkit.event.entity.SpawnerSpawnEvent
import org.bukkit.event.hanging.HangingBreakEvent
import org.bukkit.event.inventory.CraftItemEvent
import org.bukkit.event.inventory.FurnaceSmeltEvent
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.event.inventory.InventoryType
import org.bukkit.event.player.PlayerPickupArrowEvent
import org.bukkit.event.player.PlayerBedEnterEvent
import org.bukkit.event.player.PlayerDropItemEvent
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerKickEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.event.player.PlayerRespawnEvent
import org.bukkit.event.player.PlayerTeleportEvent
import org.bukkit.event.weather.WeatherChangeEvent
import org.bukkit.event.world.WorldLoadEvent

/**
 * The rules of the arena: what players and the world may do in which phase.
 */
class FightRules(private val fight: Fight) {

    private val arena = fight.arena
    private val leaveable = fight.config.Arena.Leaveable

    init {
        fight.phases.listener(FightPhase.ALL, Permanent())
        fight.phases.listener(FightPhase.NOT_RUNNING, DenyWorldInteraction())
        fight.phases.listener(FightPhase.NOT_RUNNING, NoDamage())
        fight.phases.listener(phases(FightPhase.RUNNING), InFightDamage())
        if (fight.settings.runsItself) {
            fight.phases.listener(FightPhase.INGAME, InFightInventory())
            fight.phases.listener(FightPhase.INGAME, IngameDeath())
            fight.phases.listener(phases(FightPhase.RUNNING), RunningWorldInteraction())
            fight.phases.listener(FightPhase.SETUP, SetupQuit())
        }
    }

    private fun actionBar(player: Player, key: String) = fight.message.sendPrefixless(key, player, ChatMessageType.ACTION_BAR)

    private fun inTeamArea(block: Block) = fight.teams.any { block in it.extendRegion }

    private inner class Permanent : Listener {

        @EventHandler
        fun onRespawn(event: PlayerRespawnEvent) {
            val team = fight.team(event.player) ?: return
            event.player.gameMode = GameMode.SPECTATOR
            event.respawnLocation = team.spawn
            if (fight.variableTeams && fight.phase in FightPhase.INGAME) fight.hotbars.spectator.give(event.player, fight.hotbars.service)
        }

        @EventHandler
        fun onSpectatorTeleport(event: PlayerTeleportEvent) {
            if (event.cause != PlayerTeleportEvent.TeleportCause.SPECTATE) return
            // Where players may go everywhere, they may also teleport there
            if (!fight.settings.teamAreaBorders) return
            event.isCancelled = true
            actionBar(event.player, "NO_TELEPORT")
            event.player.kick()
        }

        @EventHandler(priority = EventPriority.HIGH)
        fun onJoin(event: PlayerJoinEvent) {
            @Suppress("DEPRECATION")
            event.joinMessage = null
            val player = event.player
            val fightPlayer = fight.fightPlayer(player)
            if (!leaveable && fightPlayer == null) {
                player.gameMode = GameMode.SPECTATOR
                fight.spectatorTeam.addEntry(player.name)
                player.teleport(arena.spectatorSpawn)
            } else if (fightPlayer != null && !fightPlayer.alive) {
                player.gameMode = GameMode.SPECTATOR
                player.teleport(fightPlayer.team.spawn)
            }
        }

        @EventHandler(priority = EventPriority.MONITOR)
        fun onDeath(event: PlayerDeathEvent) {
            @Suppress("DEPRECATION")
            if (!leaveable || fight.isFighting(event.entity)) event.deathMessage = null
        }

        @EventHandler(priority = EventPriority.MONITOR)
        fun onQuit(event: PlayerQuitEvent) {
            @Suppress("DEPRECATION")
            if (!leaveable) event.quitMessage = null
        }

        @EventHandler
        fun onFoodLevelChange(event: FoodLevelChangeEvent) {
            if (fight.isFighting(event.entity)) event.isCancelled = true
        }

        @EventHandler
        fun onWeatherChange(event: WeatherChangeEvent) {
            event.isCancelled = true
        }

        @EventHandler
        fun onSpawnerSpawn(event: SpawnerSpawnEvent) {
            if (event.spawner?.block?.let { it in arena.region } == true) event.isCancelled = true
        }

        @EventHandler
        fun onSleep(event: PlayerBedEnterEvent) {
            if (fight.isFighting(event.player)) event.isCancelled = true
        }

        @EventHandler
        fun onCrafting(event: CraftItemEvent) {
            if (fight.isFighting(event.whoClicked)) event.isCancelled = true
        }

        @EventHandler
        fun onFurnace(event: FurnaceSmeltEvent) {
            if (event.block in arena.region) event.isCancelled = true
        }

        @EventHandler
        fun onArrowPickup(event: PlayerPickupArrowEvent) {
            if (fight.isFighting(event.player)) event.isCancelled = true
        }

        /** Fighters may only pick up items of their kit */
        @EventHandler
        fun onPickup(event: EntityPickupItemEvent) {
            if (event.item.location !in arena.region) return
            val fightPlayer = fight.fightPlayer(event.entity) ?: return
            if (event.item.itemStack !in fightPlayer.kit) event.isCancelled = true
        }

        /** TNT destroys the blocks of the arena without dropping items, if the game mode wants it */
        @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
        fun onExplosion(event: EntityExplodeEvent) {
            if (event.entity !is TNTPrimed || !fight.config.Arena.WaterDamage) return
            event.blockList().removeIf { block ->
                if (block.type == Material.TNT) {
                    false
                } else {
                    block.type = Material.AIR
                    true
                }
            }
        }

        @EventHandler
        fun onWorldLoad(event: WorldLoadEvent) {
            if (!leaveable) event.world.isAutoSave = false
        }

        /** Dragon eggs may not teleport out of a team area */
        @EventHandler
        fun onBlockFromTo(event: BlockFromToEvent) {
            if (event.block.type != Material.DRAGON_EGG) return
            if (fight.teams.any { event.block in it.extendRegion && event.toBlock in it.extendRegion }) return
            event.isCancelled = true
        }

        @EventHandler
        fun onDispense(event: BlockDispenseEvent) {
            val block = event.block
            if (block !in arena.region) return
            val facing = (block.blockData as? Dispenser)?.facing ?: return
            if (event.item.type == Material.TNT || block.getRelative(facing).isLiquid) event.isCancelled = true
        }

        @EventHandler
        fun onBlockPlace(event: BlockPlaceEvent) {
            if (inTeamArea(event.block)) return
            event.isCancelled = true
            actionBar(event.player, "NO_BLOCK_PLACE")
        }

        @EventHandler
        fun onBlockBreak(event: BlockBreakEvent) {
            if (event.block.y >= fight.teams.blue.extendRegion.minY) return
            event.isCancelled = true
            actionBar(event.player, "NO_BLOCK_BREAK")
        }

        /** No dried ghasts and no growing plants */
        @EventHandler
        fun onBlockGrow(event: BlockGrowEvent) {
            val type = event.block.type
            if (event.block.blockData is DriedGhast || Tag.CROPS.isTagged(type) || Tag.SAPLINGS.isTagged(type)) event.isCancelled = true
        }
    }

    /**
     * Outside of the fight, fighters can not change the world and explosions do nothing.
     */
    private inner class DenyWorldInteraction : Listener {

        @EventHandler
        fun onBlockBreak(event: BlockBreakEvent) {
            if (!fight.isFighting(event.player)) return
            event.isCancelled = true
            actionBar(event.player, "NO_BLOCK_BREAK")
        }

        @EventHandler
        fun onItemDrop(event: PlayerDropItemEvent) {
            if (fight.isFighting(event.player)) event.isCancelled = true
        }

        @EventHandler
        fun onHangingBreak(event: HangingBreakEvent) {
            if (event.entity.location in arena.region) event.isCancelled = true
        }

        @EventHandler
        fun onBlockPlace(event: BlockPlaceEvent) {
            if (!fight.isFighting(event.player)) return
            event.isCancelled = true
            actionBar(event.player, "NO_BLOCK_PLACE")
        }

        @EventHandler
        fun onEntityExplode(event: EntityExplodeEvent) {
            if (!leaveable || event.location in arena.region) event.isCancelled = true
        }

        @EventHandler
        fun onBlockIgnite(event: BlockIgniteEvent) {
            if (!leaveable || event.block in arena.region) event.isCancelled = true
        }

        @EventHandler
        fun onKick(event: PlayerKickEvent) {
            @Suppress("DEPRECATION")
            if (event.reason.contains("Flying is not enabled")) event.isCancelled = true
        }

        @EventHandler
        fun onProjectileLaunch(event: ProjectileLaunchEvent) {
            val shooter = event.entity.shooter as? Player ?: return
            if (!fight.isFighting(shooter)) return
            event.isCancelled = true
            actionBar(shooter, "NO_BOW_USAGE")
        }
    }

    /**
     * Outside of the fight, players in the arena take no damage.
     */
    private inner class NoDamage : Listener {
        @EventHandler
        fun onDamage(event: EntityDamageEvent) {
            if (event.entity is Player && arena.region.in2d(event.entity.location)) event.isCancelled = true
        }
    }

    /**
     * Only fighters of different teams can damage each other, kills are counted.
     */
    private inner class InFightDamage : Listener {
        @EventHandler
        fun onDamageByEntity(event: EntityDamageByEntityEvent) {
            val target = event.entity as? LivingEntity ?: return
            if (!fight.isFighting(target)) return

            val damager: Entity = when (val source = event.damager) {
                is LivingEntity -> source
                is Arrow -> source.shooter as? LivingEntity ?: return
                else -> return
            }

            val damagerPlayer = fight.fightPlayer(damager)
            if (damagerPlayer == null) {
                event.isCancelled = true
                return
            }

            if (damagerPlayer.team == fight.team(target)) {
                event.isCancelled = true
                if (event.damager is Arrow) {
                    event.damager.fireTicks = 0
                    target.fireTicks = 0
                }
                (damager as? Player)?.let { actionBar(it, "NO_FRIENDLY_FIRE") }
                return
            }

            if (target.health - event.finalDamage <= 0) damagerPlayer.addKill()
        }
    }

    /**
     * Fighters can only move TNT between inventories.
     */
    private inner class InFightInventory : Listener {

        private val allowed = setOf(Material.TNT, Material.AIR)

        @EventHandler
        fun onClick(event: InventoryClickEvent) {
            if (!fight.isFighting(event.whoClicked)) return
            if (event.view.topInventory.type == InventoryType.CRAFTING) return
            if (event.cursor.type !in allowed || (event.currentItem?.type ?: Material.AIR) !in allowed) event.isCancelled = true
        }

        @EventHandler
        fun onDrag(event: InventoryDragEvent) {
            if (!fight.isFighting(event.whoClicked)) return
            if (event.inventory.type == InventoryType.PLAYER) return
            if (event.rawSlots.any { it < event.inventory.size }) event.isCancelled = true
        }
    }

    /**
     * A fighter that dies or leaves is out.
     */
    private inner class IngameDeath : Listener {

        private fun living(entity: Entity): FightPlayer? = fight.fightPlayer(entity)?.takeIf { it.alive }

        @EventHandler
        fun announceDeath(event: EntityDeathEvent) {
            val fightPlayer = living(event.entity) ?: return
            fight.ui.subtitle(LocalizedMessage("UI_PLAYER_DEATH", fightPlayer.team.prefix, fightPlayer.name))
            fight.playSound(Sound.ENTITY_WITHER_DEATH, 100.0f, 1.0f)
        }

        @EventHandler
        fun announceQuit(event: PlayerQuitEvent) {
            val fightPlayer = living(event.player) ?: return
            fight.ui.subtitle(LocalizedMessage("UI_PLAYER_LEAVE", fightPlayer.team.prefix, fightPlayer.name))
        }

        @EventHandler(priority = EventPriority.MONITOR)
        fun onDeath(event: EntityDeathEvent) {
            living(event.entity)?.setOut()
        }

        @EventHandler(priority = EventPriority.MONITOR)
        fun onQuit(event: PlayerQuitEvent) {
            living(event.player)?.setOut()
        }
    }

    /**
     * Only kits with TNT may place it.
     */
    private inner class RunningWorldInteraction : Listener {
        @EventHandler
        fun onBlockPlace(event: BlockPlaceEvent) {
            val fightPlayer = fight.fightPlayer(event.player) ?: return
            if (fightPlayer.kit.tnt || event.blockPlaced.type != Material.TNT) return
            actionBar(event.player, "NO_TNT_PLACE")
            event.isCancelled = true
        }
    }

    /**
     * Before the fight, a player that leaves leaves the team.
     */
    private inner class SetupQuit : Listener {
        // Before the hiders and hotbars forget the player, leaving the team would add them again
        @EventHandler(priority = EventPriority.LOW)
        fun onQuit(event: PlayerQuitEvent) {
            fight.team(event.player)?.removePlayer(event.player)
        }
    }
}
