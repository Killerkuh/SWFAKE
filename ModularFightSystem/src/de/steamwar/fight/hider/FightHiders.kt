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

package de.steamwar.fight.hider

import de.steamwar.core.CraftbukkitWrapper
import de.steamwar.entity.REntity
import de.steamwar.fight.event.BoardingEvent
import de.steamwar.fight.event.TeamDeathEvent
import de.steamwar.fight.event.TeamSpawnEvent
import de.steamwar.fight.fight.Fight
import de.steamwar.fight.fight.FightPhase
import de.steamwar.fight.fight.FightPlayer
import de.steamwar.fight.fight.FightTeam
import de.steamwar.gamecore.region.Region
import de.steamwar.hullhider.Hull
import de.steamwar.hullhider.HullHider
import de.steamwar.hullhider.HullRegion
import de.steamwar.hullhider.Viewers
import de.steamwar.techhider.AccessPrivilegeProvider
import de.steamwar.techhider.AccessPrivilegeProvider.ForPlayer
import de.steamwar.techhider.ObfuscationConfig
import de.steamwar.techhider.TechHider
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockState
import org.bukkit.GameMode
import org.bukkit.block.data.BlockData
import org.bukkit.craftbukkit.CraftWorld
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerQuitEvent
import java.util.concurrent.ConcurrentHashMap

/**
 * Hides the schematic of the other team: the tech hider obfuscates the blocks of the team areas the player may not
 * see, the hull hider hides everything inside the hull of a schematic. Referees, members of the team and boarding
 * players see a schematic.
 */
class FightHiders(private val fight: Fight) : Listener {

    val enabled = fight.settings.techHider && fight.config.Techhider.Active && !fight.publicSchematicsOnly()

    private val obfuscation = ObfuscationConfig.of(fight.config.Techhider)
    private val hullHider = HullHider<FightTeam>(true)
    private val hiddenRegions = ConcurrentHashMap<Player, List<Region>>()

    init {
        if (enabled) {
            fight.teams.forEach { team ->
                val region = team.pasteRegion
                val hullRegion = HullRegion.fromSize(region.minX, region.minY, region.minZ, region.sizeX, region.sizeY, region.sizeZ)
                val groundVisible = region.minY != fight.arena.playerRegion.minY
                hullHider.addHull(team, Hull(fight.plugin, fight.world, hullRegion, groundVisible, obfuscation, Viewers.HiddenByDefault()))
            }

            fight.phases.listener(FightPhase.ALL, this)
            fight.phases.listener(FightPhase.SCHEMATIC_PASTED, hullHider)
            fight.phases.task(FightPhase.SCHEMATIC_PASTED, 0, 1) { tick() }
            TechHider(Provider())
            hullHider.fillAll(true)
        }
    }

    /**
     * The player joined or left the team, what the player may see changed. The client gets the area of the team again,
     * as it got it with the old view.
     */
    fun teamChanged(player: Player, team: FightTeam) {
        if (!enabled) return
        update(player)
        reloadChunks(player, team.extendRegion)
    }

    /**
     * The player may not board anymore, the other team is hidden again.
     */
    internal fun boardingEnded(fightPlayer: FightPlayer) {
        if (!enabled || !fightPlayer.online) return
        update(fightPlayer.player)
        reloadChunks(fightPlayer.player, fightPlayer.team.opposite.extendRegion)
    }

    internal fun schematicPasting(team: FightTeam) {
        if (enabled) hullHider.fill(team, false)
    }

    internal fun schematicPasted(team: FightTeam) {
        if (enabled) hullHider.initialize(team)
    }

    /**
     * Shows everything again, the arena was reset.
     */
    fun arenaReset() {
        if (enabled) hullHider.fillAll(true)
    }

    fun blockUpdate(block: org.bukkit.block.Block, changedData: BlockData) {
        if (enabled) hullHider.blockUpdate(block, changedData)
    }

    fun isBlockHidden(player: Player, x: Int, y: Int, z: Int) = enabled && hullHider.isBlockHidden(player, x, y, z)

    fun isEntityHidden(player: Player, entityId: Int) = enabled && hullHider.isEntityHidden(player, entityId)

    fun updateREntity(entity: REntity) {
        if (enabled) hullHider.updateREntity(entity)
    }

    fun despawnREntity(entity: REntity) {
        if (enabled) hullHider.despawnREntity(entity)
    }

    private fun tick() {
        (fight.world as CraftWorld).handle.entities.all.forEach { hullHider.checkEntity(it.bukkitEntity) }
        hullHider.sendUncoveredBlocks()
    }

    private fun update(player: Player) {
        val fightPlayer = fight.fightPlayer(player)
        val seesAll = fight.isReferee(player) || fightPlayer?.canBoard == true
        fight.teams.forEach { team ->
            if (seesAll || team == fightPlayer?.team) hullHider.addViewer(player, team) else hullHider.removeViewer(player, team)
        }
        if (player.isOnline) hiddenRegions[player] = computeHiddenRegions(player)
    }

    private fun computeHiddenRegions(player: Player): List<Region> {
        if (fight.isReferee(player)) return emptyList()
        val fightPlayer = fight.fightPlayer(player) ?: return fight.teams.map { it.extendRegion }
        if (fightPlayer.canBoard) return emptyList()
        return listOf(fightPlayer.team.opposite.extendRegion)
    }

    private fun reloadChunks(player: Player, region: Region) {
        if (fight.phase !in FightPhase.SCHEMATIC_PASTED || !player.isOnline) return
        region.forEachChunk { chunkX, chunkZ -> CraftbukkitWrapper.sendChunk(player, chunkX, chunkZ) }
    }

    @EventHandler(priority = EventPriority.HIGH)
    fun onJoin(event: PlayerJoinEvent) = update(event.player)

    @EventHandler
    fun onQuit(event: PlayerQuitEvent) {
        hullHider.forgetViewer(event.player)
        hiddenRegions.remove(event.player)
    }

    @EventHandler
    fun onTeamSpawn(event: TeamSpawnEvent) = update(event.fightPlayer.player)

    /** The client got the chunks of the other team hidden before boarding */
    @EventHandler
    fun onBoarding(event: BoardingEvent) {
        val player = event.fightPlayer.player
        update(player)
        reloadChunks(player, event.fightPlayer.team.opposite.extendRegion)
    }

    /** A dead player may not see the schematic of the other team anymore */
    @EventHandler
    fun onTeamDeath(event: TeamDeathEvent) {
        val player = event.fightPlayer.player
        update(player)
        reloadChunks(player, event.fightPlayer.team.opposite.extendRegion)
    }

    private inner class Provider : AccessPrivilegeProvider {
        override fun forPlayer(p: Player): ForPlayer = Access(p, hiddenRegions[p] ?: computeHiddenRegions(p))

        override fun isPlayerPrivilegedToPerformAction(p: Player) = p.gameMode != GameMode.SPECTATOR
    }

    /**
     * What one player may see, taken once per outgoing packet on the netty thread.
     */
    private inner class Access(private val player: Player, private val hidden: List<Region>) : ForPlayer {

        private fun isHidden(x: Int, y: Int, z: Int) = hidden.any { it.contains(x, y, z) }

        override fun getPlayer() = player

        override fun canAccessAllDataWithinChunk(chunkX: Int, chunkZ: Int) = hidden.all { it.chunkOutside(chunkX, chunkZ) }

        override fun canAccessPosition(blockX: Int, blockY: Int, blockZ: Int) = !hullHider.isBlockHidden(player, blockX, blockY, blockZ)

        override fun canAccessBlock(blockX: Int, blockY: Int, blockZ: Int, block: Block) = !isHidden(blockX, blockY, blockZ) || !obfuscation.hidesBlock(block)

        override fun canAccessBlockState(blockX: Int, blockY: Int, blockZ: Int, blockState: BlockState) =
            !isHidden(blockX, blockY, blockZ) || !obfuscation.hidesBlockState(blockState)

        override fun canAccessEntity(entityId: Int) = !hullHider.isEntityHidden(player, entityId)

        override fun canAccessBlockEntity(blockX: Int, blockY: Int, blockZ: Int, type: BlockEntityType<*>) =
            !isHidden(blockX, blockY, blockZ) || !obfuscation.hidesBlockEntity(type)

        override fun getObfuscation(blockX: Int, blockY: Int, blockZ: Int): BlockState = obfuscation.obfuscationState
    }
}
