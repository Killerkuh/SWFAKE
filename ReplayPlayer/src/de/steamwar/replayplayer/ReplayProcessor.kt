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

package de.steamwar.replayplayer

import de.steamwar.core.BlockIds
import de.steamwar.core.worldedit.WorldEditWrapper
import de.steamwar.entity.REntity
import de.steamwar.entity.REntityServer
import de.steamwar.entity.RPlayer
import de.steamwar.fight.fight.Fight
import de.steamwar.fight.fight.FightPhase
import de.steamwar.fight.fight.FightTeam
import de.steamwar.fight.replay.MessageCodec
import de.steamwar.fight.replay.ReplayPacket
import de.steamwar.gamecore.message.LocalizedMessage
import de.steamwar.gamecore.team.GameTeam
import de.steamwar.gamecore.world.ArenaReset
import de.steamwar.gamecore.world.WorldFreeze
import de.steamwar.sql.SchematicNode
import de.steamwar.sql.SteamwarUser
import de.steamwar.sql.Team
import net.md_5.bungee.api.ChatMessageType
import net.md_5.bungee.api.chat.TextComponent
import net.minecraft.core.BlockPos
import net.minecraft.world.entity.Pose
import net.minecraft.world.level.block.Block
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.Particle
import org.bukkit.Registry
import org.bukkit.Sound
import org.bukkit.SoundCategory
import org.bukkit.craftbukkit.CraftWorld
import org.bukkit.craftbukkit.block.data.CraftBlockData
import org.bukkit.enchantments.Enchantment
import org.bukkit.entity.EntityType
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.ItemStack
import org.bukkit.scheduler.BukkitTask
import java.io.EOFException
import java.io.FilterInputStream
import java.util.ArrayDeque
import java.util.logging.Level
import org.bukkit.scoreboard.Team as ScoreboardTeam

/**
 * Plays the packets of a replay in the arena. Stored replays are played tick by tick on the main thread, live fights
 * are read as they arrive and applied on the main thread.
 *
 * The recorded arena may face the other way, positions are then turned around.
 */
class ReplayProcessor(private val fight: Fight, private val source: ReplaySource, private val onEnd: () -> Unit) : Listener {

    private val plugin = fight.plugin
    private val arena = fight.arena
    private val world = fight.world
    private val bluePasteMinY = fight.teams.blue.pasteRegion.minY

    private val parsers = arrayOfNulls<() -> Unit>(256)
    private val syncActions = ArrayDeque<() -> Unit>()
    private val lastPackets = ArrayDeque<Int>()

    private val hiddenBlockIds = fight.config.Techhider.HiddenBlocks.flatMap { BlockIds.impl.materialToAllIds(it) }.toSet()
    private val obfuscateWith = BlockIds.impl.materialToId(fight.config.Techhider.ObfuscateWith)
    private val freeze = WorldFreeze(plugin)
    private val entityServer = REntityServer()
    private val entities = HashMap<Int, REntity>()
    private val nameTags: ScoreboardTeam = GameTeam.scoreboardTeam("Replay").apply {
        setOption(ScoreboardTeam.Option.NAME_TAG_VISIBILITY, ScoreboardTeam.OptionStatus.NEVER)
    }
    private val nameTagEntries = HashSet<String>()

    /** The teams whose schematic packet arrived before the schematics were pasted, chosen or not */
    private val schematicsReceived = HashSet<FightTeam>()

    private var rotateZ = false
    private var recordedMinX = arena.region.minX
    private var recordedMinY = bluePasteMinY
    private var recordedMinZ = arena.region.minZ

    private var skipToSubtitle = false
    private var tickFinished = false
    private var ended = false

    /** The replay showed its result, the fight may already have moved on from it */
    private var won = false
    private var winner: FightTeam? = null
    private val task: BukkitTask

    init {
        registerParsers()
        ArenaReset.forceLoad(world, arena.region)
        Bukkit.getPluginManager().registerEvents(this, plugin)
        Bukkit.getOnlinePlayers().forEach(entityServer::addPlayer)

        task = if (source.async) {
            Bukkit.getScheduler().runTaskAsynchronously(plugin, Runnable { process() })
            Bukkit.getScheduler().runTaskTimer(plugin, Runnable { runSyncActions() }, 1, 1)
        } else {
            Bukkit.getScheduler().runTaskTimer(plugin, Runnable { if (Bukkit.getServerTickManager().isRunningNormally) process() }, 1, 1)
        }
    }

    /**
     * Plays the replay until the next subtitle without waiting for the ticks.
     */
    fun skipToSubtitle() {
        skipToSubtitle = true
    }

    /**
     * Stops reading the replay, like when the server stops.
     */
    fun close() = source.close()

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onJoin(event: PlayerJoinEvent) = entityServer.addPlayer(event.player)

    private fun registerParsers() {
        parsers[ReplayPacket.PLAYER_JOINS] = ::playerJoins
        parsers[ReplayPacket.ENTITY_MOVES] = ::entityMoves
        parsers[ReplayPacket.ENTITY_DESPAWNS] = ::entityDespawns
        parsers[ReplayPacket.PLAYER_SNEAK] = { entityAction(source.readInt(), source.readBoolean()) { entity, sneaks -> entity.setPose(if (sneaks) Pose.CROUCHING else Pose.STANDING) } }
        parsers[ReplayPacket.ENTITY_ANIMATION] = { entityAction(source.readInt(), source.readByte()) { entity, animation -> entity.showAnimation(animation) } }
        parsers[ReplayPacket.TNT_SPAWN] = { spawn(source.readInt(), EntityType.TNT) }
        parsers[ReplayPacket.ENTITY_SPEED] = ::entitySpeed
        parsers[ReplayPacket.PLAYER_ITEM] = ::playerItem
        parsers[ReplayPacket.ARROW_SPAWN] = { spawn(source.readInt(), EntityType.ARROW) }
        parsers[ReplayPacket.FIREBALL_SPAWN] = { spawn(source.readInt(), EntityType.FIREBALL) }
        parsers[ReplayPacket.BOW_SPAN] = {
            val entityId = source.readInt()
            val drawn = source.readBoolean()
            val offHand = source.readBoolean()
            sync { entities[entityId]?.setBowDrawn(drawn, offHand) }
        }
        parsers[ReplayPacket.PLAYER_DAMAGE] = { entityAction(source.readInt(), Unit) { entity, _ -> entity.showDamage() } }
        parsers[ReplayPacket.SET_ON_FIRE] = { entityAction(source.readInt(), source.readBoolean()) { entity, permanent -> entity.setOnFire(permanent) } }

        parsers[ReplayPacket.ARENA_INFO_OLD] = {
            rotateZ = source.readBoolean() != arena.blueNegativeZ
            recordedMinY = source.readUnsignedByte()
            recordedMinX = source.readInt()
            recordedMinZ = source.readInt()
        }
        parsers[ReplayPacket.ARENA_INFO] = {
            rotateZ = source.readBoolean() != arena.blueNegativeZ
            recordedMinX = source.readInt()
            recordedMinY = source.readInt()
            recordedMinZ = source.readInt()
        }

        parsers[ReplayPacket.BLOCK_OLD] = { relativeBlock(source.readInt() - recordedMinX, source.readUnsignedByte() - recordedMinY, source.readInt() - recordedMinZ, source.readInt()) }
        parsers[ReplayPacket.PARTICLE] = ::particle
        parsers[ReplayPacket.SOUND] = ::sound
        parsers[ReplayPacket.SHORT_BLOCK_OLD] = {
            val x = source.readUnsignedByte() + arena.region.minX
            val y = source.readUnsignedByte()
            val z = source.readUnsignedByte() + arena.region.minZ
            setBlock(x, y, z, source.readShort().toInt())
        }
        parsers[ReplayPacket.SOUND_AT_PLAYER] = parser@{
            val name = source.readUTF()
            val volume = source.readFloat()
            val pitch = source.readFloat()
            val sound = sound(name) ?: return@parser unknown("sound", name)
            sync { fight.playSound(sound, volume, pitch) }
        }
        parsers[ReplayPacket.SHORT_BLOCK] = { relativeBlock(source.readUnsignedByte(), source.readUnsignedByte(), source.readUnsignedByte(), source.readShort().toInt()) }
        parsers[ReplayPacket.BLOCK] = { relativeBlock(source.readInt() - recordedMinX, source.readShort() - recordedMinY, source.readInt() - recordedMinZ, source.readInt()) }

        parsers[ReplayPacket.CHAT_OLD] = { legacyText(ChatMessageType.CHAT) }
        parsers[ReplayPacket.ACTION_BAR_OLD] = { legacyText(ChatMessageType.ACTION_BAR) }
        parsers[ReplayPacket.SYSTEM_OLD] = { legacyText(ChatMessageType.SYSTEM) }
        parsers[ReplayPacket.COUNTDOWN] = ::countdown
        parsers[ReplayPacket.CHAT] = {
            val message = readMessage()
            sync { Bukkit.getOnlinePlayers().forEach { it.sendMessage(message.render(fight.message, it)) } }
        }
        parsers[ReplayPacket.SYSTEM] = {
            val message = readMessage()
            sync { Bukkit.getOnlinePlayers().forEach { fight.message.send(message.key, it, *renderParams(message, it)) } }
        }

        parsers[ReplayPacket.BLUE_SCHEMATIC] = { schematic(fight.teams.blue) }
        parsers[ReplayPacket.RED_SCHEMATIC] = { schematic(fight.teams.red) }
        parsers[ReplayPacket.TEAM_IDS] = ::teamIds
        parsers[ReplayPacket.BLUE_EMBEDDED_SCHEMATIC] = { embeddedSchematic(fight.teams.blue) }
        parsers[ReplayPacket.RED_EMBEDDED_SCHEMATIC] = { embeddedSchematic(fight.teams.red) }
        parsers[ReplayPacket.BLUE_ROTATION] = { rotation(fight.teams.blue) }
        parsers[ReplayPacket.RED_ROTATION] = { rotation(fight.teams.red) }

        // The scoreboard of old replays is not shown anymore
        parsers[ReplayPacket.SCOREBOARD_TITLE_OLD] = { source.readUTF() }
        parsers[ReplayPacket.SCOREBOARD_DATA_OLD] = {
            source.readUTF()
            source.readInt()
        }
        parsers[ReplayPacket.BOSS_BAR_OLD] = {
            val blueProgress = source.readDouble()
            val redProgress = source.readDouble()
            val blueText = LocalizedMessage("OLD_STRING", source.readUTF())
            val redText = LocalizedMessage("OLD_STRING", source.readUTF())
            sync { fight.ui.bossBar(blueProgress, redProgress, blueText, redText) }
        }
        parsers[ReplayPacket.SUBTITLE_OLD] = { subtitle(LocalizedMessage("OLD_STRING", source.readUTF())) }
        parsers[ReplayPacket.WIN_OLD] = {
            val title = source.readUTF()
            val subtitle = source.readUTF()
            sync {
                Bukkit.getOnlinePlayers().forEach {
                    it.resetTitle()
                    @Suppress("DEPRECATION")
                    it.sendTitle(title, subtitle, 5, 40, 5)
                }
            }
        }
        parsers[ReplayPacket.SUBTITLE] = { subtitle(readMessage()) }
        parsers[ReplayPacket.WIN] = ::win
        parsers[ReplayPacket.BOSS_BAR] = {
            val blueProgress = source.readDouble()
            val redProgress = source.readDouble()
            val blueText = readMessage()
            val redText = readMessage()
            sync { fight.ui.bossBar(blueProgress, redProgress, blueText, redText) }
        }
        parsers[ReplayPacket.COMMENT] = { source.readUTF() }
        // Written by older recordings as comment
        parsers[0xef] = { source.readUTF() }
        parsers[ReplayPacket.TICK] = ::tick
    }

    private fun readMessage() = MessageCodec.read(source)

    private fun renderParams(message: LocalizedMessage, player: org.bukkit.entity.Player): Array<Any> =
        message.params.map { if (it is LocalizedMessage) it.render(fight.message, player) else it }.toTypedArray()

    /**
     * Runs the action on the main thread, right away for stored replays.
     */
    private fun sync(action: () -> Unit) {
        if (!source.async) {
            runAction(action)
            return
        }
        synchronized(syncActions) { syncActions += action }
    }

    private fun runSyncActions() {
        val actions = synchronized(syncActions) { syncActions.toList().also { syncActions.clear() } }
        actions.forEach(::runAction)
    }

    /**
     * Runs the action of a packet, a packet that can not be played is skipped.
     */
    private fun runAction(action: () -> Unit) {
        try {
            action()
        } catch (e: Exception) {
            plugin.logger.log(Level.WARNING, "Could not play packet, last packets: ${lastPackets()}", e)
        }
    }

    /** The packets are read on another thread for live fights */
    private fun lastPackets() = synchronized(lastPackets) { lastPackets.toList() }

    private fun <T> entityAction(entityId: Int, value: T, action: (REntity, T) -> Unit) {
        sync { entities[entityId]?.let { action(it, value) } }
    }

    private fun addEntity(entityId: Int, entity: REntity) {
        entities[entityId] = entity
        fight.hiders.updateREntity(entity)
    }

    private fun spawn(entityId: Int, type: EntityType) {
        sync { addEntity(entityId, REntity(entityServer, type, arena.spectatorSpawn)) }
    }

    private fun playerJoins() {
        val entityId = source.readInt()
        val userId = source.readInt()
        sync {
            val user = SteamwarUser.byId(userId) ?: return@sync
            addEntity(entityId, RPlayer(entityServer, user.getUUID(), user.userName, arena.spectatorSpawn))
            nameTags.addEntry(user.userName)
            nameTagEntries += user.userName
        }
    }

    private fun turnX(relativeX: Double) = if (rotateZ) arena.region.sizeX - relativeX else relativeX

    private fun turnZ(relativeZ: Double) = if (rotateZ) arena.region.sizeZ - relativeZ else relativeZ

    private fun entityMoves() {
        val entityId = source.readInt()
        val x = turnX(source.readDouble() - recordedMinX) + arena.region.minX
        val y = source.readDouble() - recordedMinY + bluePasteMinY
        val z = turnZ(source.readDouble() - recordedMinZ) + arena.region.minZ
        val pitch = source.readFloat()
        val yaw = source.readFloat() + if (rotateZ) 180 else 0
        val headYaw = ((source.readByte() + if (rotateZ) 128 else 0) % 256).toByte()
        sync {
            val entity = entities[entityId] ?: return@sync
            entity.move(x, y, z, pitch, yaw, headYaw)
            fight.hiders.updateREntity(entity)
        }
    }

    private fun entityDespawns() {
        val entityId = source.readInt()
        sync {
            val entity = entities.remove(entityId) ?: return@sync
            fight.hiders.despawnREntity(entity)
            entity.die()
        }
    }

    private fun entitySpeed() {
        val entityId = source.readInt()
        val dx = source.readDouble().let { if (rotateZ) -it else it }
        val dy = source.readDouble()
        val dz = source.readDouble().let { if (rotateZ) -it else it }
        sync { entities[entityId]?.setVelocity(dx, dy, dz) }
    }

    private fun playerItem() {
        val entityId = source.readInt()
        val item = source.readUTF()
        val enchanted = source.readBoolean()
        val slot = when (source.readUTF()) {
            "HEAD" -> EquipmentSlot.HEAD
            "CHEST" -> EquipmentSlot.CHEST
            "LEGS" -> EquipmentSlot.LEGS
            "FEET" -> EquipmentSlot.FEET
            "OFFHAND" -> EquipmentSlot.OFF_HAND
            else -> EquipmentSlot.HAND
        }
        sync {
            val stack = ItemStack(Material.matchMaterial(item) ?: Material.AIR)
            if (enchanted && !stack.isEmpty) stack.addUnsafeEnchantment(Enchantment.UNBREAKING, 1)
            entities[entityId]?.setItem(slot, stack)
        }
    }

    private fun relativeBlock(x: Int, y: Int, z: Int, state: Int) {
        // Blocks are cells: the last cell of the turned arena is size - 1
        val turnedX = if (rotateZ) arena.region.sizeX - 1 - x else x
        val turnedZ = if (rotateZ) arena.region.sizeZ - 1 - z else z
        setBlock(turnedX + arena.region.minX, y + bluePasteMinY, turnedZ + arena.region.minZ, state)
    }

    private fun setBlock(x: Int, y: Int, z: Int, state: Int) {
        if (!arena.region.in2d(x, z)) return

        sync {
            val shown = if (fight.hiders.enabled && state in hiddenBlockIds) obfuscateWith else state
            val level = (world as CraftWorld).handle
            val position = BlockPos(x, y, z)
            level.removeBlockEntity(position)
            // The replay contains every block change, the neighbours must not react to it
            level.setBlock(position, Block.stateById(shown), Block.UPDATE_CLIENTS or Block.UPDATE_KNOWN_SHAPE)
            level.chunkSource.blockChanged(position)
            fight.hiders.blockUpdate(world.getBlockAt(x, y, z), CraftBlockData.createData(Block.stateById(state)))
        }
    }

    private fun particle() {
        val x = turnX(source.readDouble() - recordedMinX) + arena.region.minX
        val y = source.readDouble() - recordedMinY + bluePasteMinY
        val z = turnZ(source.readDouble() - recordedMinZ) + arena.region.minZ
        val name = source.readUTF()
        val particle = particle(name) ?: return unknown("particle", name)
        sync { world.spawnParticle(particle, x, y, z, 1) }
    }

    /** Old recordings name the particles by their former names */
    private fun particle(name: String): Particle? = when (name) {
        "EXPLOSION_HUGE" -> Particle.EXPLOSION_EMITTER
        else -> Particle.entries.firstOrNull { it.name == name }
    }

    /** Old recordings name the sounds by their former enum names */
    private fun sound(name: String): Sound? = NamespacedKey.fromString(name)?.let(Registry.SOUNDS::get)
        ?: runCatching { @Suppress("DEPRECATION") Sound.valueOf(name) }.getOrNull()

    private fun unknown(type: String, name: String) = plugin.logger.warning("Skipped unknown $type $name, last packets: ${lastPackets()}")

    private fun sound() {
        val x = turnX((source.readInt() - recordedMinX).toDouble()) + arena.region.minX
        val y = source.readInt() - recordedMinY + bluePasteMinY
        val z = turnZ((source.readInt() - recordedMinZ).toDouble()) + arena.region.minZ
        val soundName = source.readUTF()
        val categoryName = source.readUTF()
        val volume = source.readFloat()
        val pitch = source.readFloat()
        val sound = sound(soundName) ?: return unknown("sound", soundName)
        val category = SoundCategory.entries.firstOrNull { it.name == categoryName } ?: return unknown("sound category", categoryName)
        sync { world.playSound(Location(world, x, y.toDouble(), z), sound, category, volume, pitch) }
    }

    private fun legacyText(type: ChatMessageType) {
        val text = TextComponent.fromLegacyText(source.readUTF())
        sync { Bukkit.getOnlinePlayers().forEach { it.spigot().sendMessage(type, *text) } }
    }

    private fun countdown() {
        val key = source.readUTF()
        val displayTime = source.readInt()
        val appendix = readMessage()
        sync { Bukkit.getOnlinePlayers().forEach { fight.message.sendPrefixless(key, it, ChatMessageType.ACTION_BAR, displayTime, appendix.render(fight.message, it)) } }
    }

    private fun subtitle(message: LocalizedMessage) {
        sync { fight.ui.subtitle(message) }
        skipToSubtitle = false
    }

    private fun win() {
        val team = source.readByte().toInt()
        val subtitle = readMessage()
        sync {
            val winner = when (team) {
                1 -> fight.teams.blue
                2 -> fight.teams.red
                else -> null
            }
            won = true
            this.winner = winner
            fight.win(winner, "Replay", subtitle)
        }
    }

    private fun schematic(team: FightTeam) {
        val schematicId = source.readInt()
        sync {
            if (schematicId != 0) SchematicNode.getSchematicNode(schematicId)?.let { team.schematic.load(it) }
            schematicChanged(team, schematicId != 0)
        }
    }

    private fun embeddedSchematic(team: FightTeam) {
        val schematicId = source.readInt()
        // The schematic ends where its gzip stream ends, the replay goes on after it
        val clipboard = WorldEditWrapper.impl.getClipboard(object : FilterInputStream(source) {
            override fun close() {
                // The replay is still read
            }
        })
        sync {
            team.schematic.use(schematicId, clipboard)
            schematicChanged(team, true)
        }
    }

    /**
     * Pastes the schematics once both teams sent theirs, even if a team has none, or the new one if the fight already
     * started.
     *
     * @param chosen the packet contains a schematic
     */
    private fun schematicChanged(team: FightTeam, chosen: Boolean) {
        if (fight.phase in FightPhase.SCHEMATIC_PASTED) {
            if (chosen) team.schematic.paste()
            return
        }
        schematicsReceived += team
        if (team.opposite in schematicsReceived) fight.phases.switchTo(FightPhase.POST_SCHEM_SETUP)
    }

    private fun rotation(team: FightTeam) {
        val changed = source.readBoolean()
        sync { team.schematic.changeRotation(changed) }
    }

    private fun teamIds() {
        val blueId = source.readInt()
        val redId = source.readInt()
        sync {
            rename(fight.teams.blue, blueId)
            rename(fight.teams.red, redId)
        }
    }

    private fun rename(team: FightTeam, teamId: Int) {
        val eventTeam = Team.byId(teamId) ?: return
        team.rename("§" + eventTeam.teamColor, eventTeam.teamKuerzel)
    }

    private fun tick() {
        sync { entityServer.tick() }
        if (!source.async && !skipToSubtitle) tickFinished = true
    }

    private fun process() {
        tickFinished = false
        try {
            while (!source.closed && !tickFinished) {
                val packet = source.readUnsignedByte()
                synchronized(lastPackets) {
                    lastPackets += packet
                    if (lastPackets.size > 10) lastPackets.removeFirst()
                }

                val parser = parsers[packet]
                if (parser == null) {
                    plugin.logger.severe("Unknown replay packet $packet, last packets: ${lastPackets()}")
                    source.close()
                } else {
                    parser()
                }
            }
        } catch (_: EOFException) {
            plugin.logger.info("The replay ended")
            source.close()
        } catch (e: Exception) {
            plugin.logger.log(Level.WARNING, "Could not read the replay, last packets: ${lastPackets()}", e)
            source.close()
        }

        if (!source.closed) return
        // A stored replay is processed every tick, it must end only once
        if (!source.async) task.cancel()
        sync { Bukkit.getScheduler().runTask(plugin, Runnable { end() }) }
    }

    private fun end() {
        if (ended) return
        ended = true

        // The next fight may start only once this one is cleaned up
        try {
            cleanUp()
        } finally {
            try {
                freeze.release()
                if (!won && fight.phase != FightPhase.SPECTATE) fight.phases.switchTo(FightPhase.SPECTATE)
            } finally {
                onEnd()
            }
        }
    }

    private fun cleanUp() {
        HandlerList.unregisterAll(this)
        task.cancel()
        entityServer.close()
        entities.values.forEach(fight.hiders::despawnREntity)
        entities.clear()
        nameTagEntries.forEach(nameTags::removeEntry)
        nameTagEntries.clear()

        val blue = fight.teams.blue.coloredName
        val red = fight.teams.red.coloredName
        val winner = if (won) winner else fight.winner
        if (winner != null) {
            fight.ui.bossBar(0.5, 0.5, LocalizedMessage("BAR_WIN", "", blue, red, winner.coloredName), LocalizedMessage("BAR_WIN", "", red, blue, winner.coloredName))
        } else {
            fight.ui.bossBar(0.5, 0.5, LocalizedMessage("BAR_TIE", "", blue, red), LocalizedMessage("BAR_TIE", "", red, blue))
        }
    }
}
