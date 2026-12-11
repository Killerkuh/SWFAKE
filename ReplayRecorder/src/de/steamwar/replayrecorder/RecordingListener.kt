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

package de.steamwar.replayrecorder

import com.comphenix.tinyprotocol.TinyProtocol
import de.steamwar.fight.event.TeamDeathEvent
import de.steamwar.fight.event.TeamLeaveEvent
import de.steamwar.fight.event.TeamSpawnEvent
import de.steamwar.fight.fight.Fight
import de.steamwar.fight.fight.FightPhase
import de.steamwar.gamecore.phase.PhaseFeature
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket
import net.minecraft.network.protocol.game.ServerboundUseItemPacket
import net.minecraft.world.InteractionHand
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.Sound
import org.bukkit.entity.Entity
import org.bukkit.entity.EntityType
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import org.bukkit.entity.TNTPrimed
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockPhysicsEvent
import org.bukkit.event.entity.EntityCombustEvent
import org.bukkit.event.entity.EntityDamageEvent
import org.bukkit.event.entity.EntityExplodeEvent
import org.bukkit.event.entity.EntitySpawnEvent
import org.bukkit.event.entity.ProjectileLaunchEvent
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryType
import org.bukkit.event.player.PlayerAnimationEvent
import org.bukkit.event.player.PlayerAnimationType
import org.bukkit.event.player.PlayerItemHeldEvent
import org.bukkit.event.player.PlayerMoveEvent
import org.bukkit.event.player.PlayerSwapHandItemsEvent
import org.bukkit.event.player.PlayerToggleSneakEvent
import org.bukkit.inventory.EquipmentSlot
import java.util.function.BiFunction
import kotlin.random.Random

/**
 * Records what the fighters and the world do.
 */
class RecordingListener(private val fight: Fight, private val recording: FightRecording) : Listener {

    private val arrows = HashSet<Entity>()

    init {
        fight.phases.listener(FightPhase.ALL, this)
        fight.phases.bind(FightPhase.INGAME, Ingame())
        fight.phases.bind(FightPhase.INGAME, BowPackets())
        fight.phases.task(FightPhase.ALL, 1, 1) { tick() }
    }

    /** Only living fighters are in the replay, and nobody after the fight */
    private fun notRecorded(entity: Entity): Boolean {
        val fightPlayer = fight.fightPlayer(entity)
        return fightPlayer == null || !fightPlayer.alive || fight.phase == FightPhase.SPECTATE
    }

    private fun tick() {
        recording.tick()
        if (fight.phase == FightPhase.SPECTATE || !recording.recording) return

        fight.world.getEntitiesByClass(TNTPrimed::class.java).forEach(::track)
        // Arrows are tracked too, the replay hides them inside of hidden hulls
        arrows.removeIf { arrow ->
            if (!arrow.isValid) {
                recording.entityDespawns(arrow)
                true
            } else {
                track(arrow)
                false
            }
        }
    }

    private fun track(entity: Entity) {
        recording.entityMoves(entity)
        recording.entitySpeed(entity)
    }

    /**
     * The kits are recorded once the fighters have them, everything they carried is gone after the fight.
     */
    private inner class Ingame : PhaseFeature {
        override fun enable() {
            Bukkit.getScheduler().runTaskLater(fight.plugin, Runnable { recordKits() }, 1)
        }

        override fun disable() {
            fight.teams.flatMap { it.members }.filter { it.alive }.forEach { recording.entityDespawns(it.player) }
            fight.world.getEntitiesByClass(TNTPrimed::class.java).forEach(recording::entityDespawns)
            arrows.forEach(recording::entityDespawns)
            arrows.clear()
        }

        private fun recordKits() {
            if (fight.phase != FightPhase.PRE_RUNNING) return
            fight.teams.flatMap { it.members }.filter { it.alive && it.online }.map { it.player }.forEach { player ->
                val inventory = player.inventory
                recording.item(player, inventory.itemInMainHand, "MAINHAND")
                recording.item(player, inventory.itemInOffHand, "OFFHAND")
                recording.item(player, inventory.helmet, "HEAD")
                recording.item(player, inventory.chestplate, "CHEST")
                recording.item(player, inventory.leggings, "LEGS")
                recording.item(player, inventory.boots, "FEET")
            }
        }
    }

    /**
     * Drawing a bow is only visible in the packets of the player. The packets arrive off the main thread, they are
     * recorded on it.
     */
    private inner class BowPackets : PhaseFeature {
        private val use = BiFunction<Player, ServerboundUseItemPacket, Any> { player, packet ->
            val mainHand = packet.hand() == InteractionHand.MAIN_HAND
            Bukkit.getScheduler().runTask(fight.plugin, Runnable {
                val item = if (mainHand) player.inventory.itemInMainHand else player.inventory.itemInOffHand
                if (!notRecorded(player) && item.type == Material.BOW) recording.bowSpan(player, true, !mainHand)
            })
            packet
        }
        private val action = BiFunction<Player, ServerboundPlayerActionPacket, Any> { player, packet ->
            if (packet.action == ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM) {
                Bukkit.getScheduler().runTask(fight.plugin, Runnable {
                    if (!notRecorded(player)) recording.bowSpan(player, false, false)
                })
            }
            packet
        }

        override fun enable() {
            TinyProtocol.instance.addFilter(ServerboundUseItemPacket::class.java, use)
            TinyProtocol.instance.addFilter(ServerboundPlayerActionPacket::class.java, action)
        }

        override fun disable() {
            TinyProtocol.instance.removeFilter(ServerboundUseItemPacket::class.java, use)
            TinyProtocol.instance.removeFilter(ServerboundPlayerActionPacket::class.java, action)
        }
    }

    @EventHandler
    fun onTeamSpawn(event: TeamSpawnEvent) = recording.playerJoins(event.fightPlayer.player, event.fightPlayer.userId)

    @EventHandler
    fun onTeamDeath(event: TeamDeathEvent) = recording.entityDespawns(event.fightPlayer.player)

    @EventHandler
    fun onTeamLeave(event: TeamLeaveEvent) = recording.entityDespawns(event.fightPlayer.player)

    @EventHandler(priority = EventPriority.HIGH)
    fun onMove(event: PlayerMoveEvent) {
        if (!notRecorded(event.player)) recording.entityMoves(event.player)
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onBlockPhysics(event: BlockPhysicsEvent) {
        if (event.block == event.sourceBlock || event.changedType == Material.AIR) recording.blockChange(event.block)
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onSneak(event: PlayerToggleSneakEvent) {
        if (!notRecorded(event.player)) recording.playerSneak(event.player, event.isSneaking)
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onAnimation(event: PlayerAnimationEvent) {
        if (!notRecorded(event.player) && event.animationType == PlayerAnimationType.ARM_SWING) recording.armSwing(event.player)
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onDamage(event: EntityDamageEvent) {
        val entity = event.entity as? LivingEntity ?: return
        if (notRecorded(entity)) return
        recording.damage(entity)
        if (event.cause == EntityDamageEvent.DamageCause.FIRE_TICK || event.cause == EntityDamageEvent.DamageCause.FIRE) recording.setOnFire(entity, false)
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onCombust(event: EntityCombustEvent) {
        val entity = event.entity as? LivingEntity ?: return
        if (!notRecorded(entity)) recording.setOnFire(entity, false)
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onTntSpawn(event: EntitySpawnEvent) {
        if (event.entityType == EntityType.TNT) recording.tntSpawn(event.entity)
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onExplosion(event: EntityExplodeEvent) {
        if (event.entityType != EntityType.TNT) return
        recording.entityDespawns(event.entity)
        recording.particle(event.location, "EXPLOSION_HUGE")
        recording.sound(event.location, Sound.ENTITY_GENERIC_EXPLODE, "BLOCKS", 4.0f, (1.0f + (Random.nextFloat() - Random.nextFloat()) * 0.2f) * 0.7f)
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onItemHeld(event: PlayerItemHeldEvent) {
        if (!notRecorded(event.player)) recording.item(event.player, event.player.inventory.getItem(event.newSlot), "MAINHAND")
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onItemSwap(event: PlayerSwapHandItemsEvent) {
        if (notRecorded(event.player)) return
        recording.item(event.player, event.mainHandItem, "MAINHAND")
        recording.item(event.player, event.offHandItem, "OFFHAND")
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onProjectileLaunch(event: ProjectileLaunchEvent) {
        when (event.entityType) {
            EntityType.FIREBALL -> recording.fireballSpawn(event.entity)
            EntityType.ARROW -> {
                recording.arrowSpawn(event.entity)
                if (recording.recording) arrows += event.entity
            }
            else -> {}
        }
    }

    /**
     * The armor is recorded a tick after the click, once the player wears it.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onArmorChange(event: InventoryClickEvent) {
        val player = event.whoClicked as? Player ?: return
        if (notRecorded(player) || event.slotType != InventoryType.SlotType.ARMOR) return
        val (slot, name) = when (event.slot) {
            39 -> EquipmentSlot.HEAD to "HEAD"
            38 -> EquipmentSlot.CHEST to "CHEST"
            37 -> EquipmentSlot.LEGS to "LEGS"
            36 -> EquipmentSlot.FEET to "FEET"
            else -> return
        }
        Bukkit.getScheduler().runTask(fight.plugin, Runnable {
            if (!notRecorded(player)) recording.item(player, player.inventory.getItem(slot), name)
        })
    }
}
