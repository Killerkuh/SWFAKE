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

import de.steamwar.fight.event.FightObserver
import de.steamwar.fight.fight.Fight
import de.steamwar.fight.fight.FightPhase
import de.steamwar.fight.fight.FightTeam
import de.steamwar.fight.replay.ReplayPacket
import de.steamwar.gamecore.message.LocalizedMessage
import de.steamwar.gamecore.team.TeamSide
import de.steamwar.sql.NodeData
import de.steamwar.sql.SchematicNode
import org.bukkit.Location
import org.bukkit.Registry
import org.bukkit.Sound
import org.bukkit.block.Block
import org.bukkit.craftbukkit.block.CraftBlockState
import org.bukkit.craftbukkit.entity.CraftEntity
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.util.logging.Level

/**
 * Turns what happens in the fight into replay packets.
 */
class FightRecording(private val fight: Fight, private val writer: ReplayWriter) : FightObserver {

    private val arena = fight.arena
    private val bluePasteMinY = fight.teams.blue.pasteRegion.minY

    val recording: Boolean
        get() = writer.recording

    /**
     * Starts recording into the sink, with the state of the fight so far.
     */
    fun start(sink: ReplaySink) {
        writer.add(sink)
        fight.event?.let { writer.writeTo(sink, ReplayPacket.TEAM_IDS, it.blueTeam.teamId, it.redTeam.teamId) }
        writer.writeTo(sink, ReplayPacket.ARENA_INFO, arena.blueNegativeZ, arena.region.minX, bluePasteMinY, arena.region.minZ)

        fight.teams.forEach { team ->
            if (fight.phase in FightPhase.SCHEMATIC_PASTED) schematic(team, team.schematic.id, team.schematic.changedRotation, sink)
            if (fight.phase != FightPhase.SPECTATE) {
                team.members.filter { it.alive && it.online }.forEach { playerJoins(it.player, it.userId, sink) }
            }
        }
    }

    fun stop(sink: ReplaySink): Boolean = writer.remove(sink)

    /**
     * Stops recording into all sinks, like when the server stops in the middle of the fight.
     */
    fun stopAll() = writer.removeAll()

    private fun write(sink: ReplaySink?, packet: Int, vararg fields: Any) {
        if (sink == null) writer.write(packet, *fields) else writer.writeTo(sink, packet, *fields)
    }

    fun playerJoins(player: Player, userId: Int, sink: ReplaySink? = null) {
        write(sink, ReplayPacket.PLAYER_JOINS, player.entityId, userId)
        entityMoves(player, sink)
    }

    fun entityMoves(entity: Entity, sink: ReplaySink? = null) {
        val location = entity.location
        val headYaw = ((entity as CraftEntity).handle.yHeadRot * 256 / 360).toInt().toByte()
        write(sink, ReplayPacket.ENTITY_MOVES, entity.entityId, location.x, location.y, location.z, location.pitch, location.yaw, headYaw)
    }

    fun entityDespawns(entity: Entity) = writer.write(ReplayPacket.ENTITY_DESPAWNS, entity.entityId)

    fun playerSneak(player: Player, sneaks: Boolean) = writer.write(ReplayPacket.PLAYER_SNEAK, player.entityId, sneaks)

    fun armSwing(entity: Entity) = writer.write(ReplayPacket.ENTITY_ANIMATION, entity.entityId, 0.toByte())

    fun tntSpawn(entity: Entity) {
        writer.write(ReplayPacket.TNT_SPAWN, entity.entityId)
        entityMoves(entity)
        entitySpeed(entity)
    }

    fun entitySpeed(entity: Entity) {
        val velocity = entity.velocity
        writer.write(ReplayPacket.ENTITY_SPEED, entity.entityId, velocity.x, velocity.y, velocity.z)
    }

    fun item(player: Player, item: ItemStack?, slot: String) {
        val stack = item ?: ItemStack.empty()
        writer.write(ReplayPacket.PLAYER_ITEM, player.entityId, "minecraft:" + stack.type.name.lowercase(), stack.enchantments.isNotEmpty(), slot)
    }

    fun arrowSpawn(entity: Entity) {
        writer.write(ReplayPacket.ARROW_SPAWN, entity.entityId)
        entityMoves(entity)
        entitySpeed(entity)
        if (entity.fireTicks > 0) setOnFire(entity, true)
    }

    fun fireballSpawn(entity: Entity) {
        writer.write(ReplayPacket.FIREBALL_SPAWN, entity.entityId)
        entityMoves(entity)
        entitySpeed(entity)
    }

    fun bowSpan(entity: Entity, start: Boolean, offHand: Boolean) = writer.write(ReplayPacket.BOW_SPAN, entity.entityId, start, offHand)

    fun damage(entity: Entity) = writer.write(ReplayPacket.PLAYER_DAMAGE, entity.entityId)

    fun setOnFire(entity: Entity, permanent: Boolean) = writer.write(ReplayPacket.SET_ON_FIRE, entity.entityId, permanent)

    fun blockChange(block: Block) {
        val state = net.minecraft.world.level.block.Block.getId((block.state as CraftBlockState).handle)
        val x = block.x - arena.region.minX
        val y = block.y - bluePasteMinY
        val z = block.z - arena.region.minZ
        if (state.toShort().toInt() == state && x in 0..255 && y in 0..255 && z in 0..255) {
            writer.write(ReplayPacket.SHORT_BLOCK, x.toByte(), y.toByte(), z.toByte(), state.toShort())
        } else {
            writer.write(ReplayPacket.BLOCK, block.x, block.y.toShort(), block.z, state)
        }
    }

    fun particle(location: Location, particle: String) = writer.write(ReplayPacket.PARTICLE, location.x, location.y, location.z, particle)

    fun sound(location: Location, sound: Sound, category: String, volume: Float, pitch: Float) =
        writer.write(ReplayPacket.SOUND, location.blockX, location.blockY, location.blockZ, soundKey(sound), category, volume, pitch)

    fun chat(message: LocalizedMessage) = writer.write(ReplayPacket.CHAT, message)

    fun tick() = writer.write(ReplayPacket.TICK)

    private fun soundKey(sound: Sound) = Registry.SOUNDS.getKey(sound)?.key ?: error("Sound $sound has no key")

    /**
     * The schematic with its blocks, so the replay shows it even after the schematic changed.
     */
    private fun schematic(team: FightTeam, schematicId: Int, changedRotation: Boolean, sink: ReplaySink?) {
        val blue = team.side == TeamSide.BLUE
        write(sink, if (blue) ReplayPacket.BLUE_ROTATION else ReplayPacket.RED_ROTATION, changedRotation)

        if (schematicId == 0) {
            write(sink, if (blue) ReplayPacket.BLUE_SCHEMATIC else ReplayPacket.RED_SCHEMATIC, 0)
            return
        }

        val data = SchematicNode.getSchematicNode(schematicId)?.let { NodeData.getLatest(it) }
        if (data == null) {
            write(sink, if (blue) ReplayPacket.BLUE_SCHEMATIC else ReplayPacket.RED_SCHEMATIC, schematicId)
            return
        }

        val buffer = ByteArrayOutputStream()
        try {
            data.schemData(true).use { it.copyTo(buffer) }
        } catch (_: EOFException) {
            // The data ends early, the schematic is still readable
        } catch (e: IOException) {
            fight.plugin.logger.log(Level.SEVERE, "Could not embed schematic $schematicId", e)
            write(sink, if (blue) ReplayPacket.BLUE_SCHEMATIC else ReplayPacket.RED_SCHEMATIC, schematicId)
            return
        }
        write(sink, if (blue) ReplayPacket.BLUE_EMBEDDED_SCHEMATIC else ReplayPacket.RED_EMBEDDED_SCHEMATIC, schematicId, buffer.toByteArray())
    }

    override fun subtitle(message: LocalizedMessage) = writer.write(ReplayPacket.SUBTITLE, message)

    override fun bossBar(leftBlueProgress: Double, leftRedProgress: Double, leftBlueText: LocalizedMessage, leftRedText: LocalizedMessage) =
        writer.write(ReplayPacket.BOSS_BAR, leftBlueProgress, leftRedProgress, leftBlueText, leftRedText)

    override fun countdown(key: String, displayTime: Int, appendix: LocalizedMessage) = writer.write(ReplayPacket.COUNTDOWN, key, displayTime, appendix)

    override fun win(winner: FightTeam?, subtitle: LocalizedMessage) {
        val team: Byte = when (winner?.side) {
            null -> 0
            TeamSide.BLUE -> 1
            TeamSide.RED -> 2
        }
        writer.write(ReplayPacket.WIN, team, subtitle)
    }

    override fun sound(sound: Sound, volume: Float, pitch: Float) = writer.write(ReplayPacket.SOUND_AT_PLAYER, soundKey(sound), volume, pitch)

    override fun schematicPasted(team: FightTeam, schematicId: Int, changedRotation: Boolean) = schematic(team, schematicId, changedRotation, null)
}
