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

package de.steamwar.fight.schematic

import com.sk89q.worldedit.extent.clipboard.Clipboard
import com.sk89q.worldedit.math.transform.AffineTransform
import de.steamwar.fight.fight.FightPhase
import de.steamwar.fight.fight.FightTeam
import de.steamwar.gamecore.phase.phases
import de.steamwar.gamecore.world.WorldFreeze
import de.steamwar.sql.SchematicData
import de.steamwar.sql.SchematicNode
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.util.Vector
import java.io.IOException
import java.util.logging.Level

/**
 * The schematic of a team. It is pasted when the fight enters [FightPhase.POST_SCHEM_SETUP], a team without one gets
 * a public schematic. When the preparation ends, the replacements of the game mode are applied.
 */
class TeamSchematic internal constructor(private val team: FightTeam) {

    private val fight = team.fight
    private val region = team.pasteRegion

    /** The id of the schematic, 0 for none */
    var id = 0
        private set

    var clipboard: Clipboard? = null
        private set

    /** The schematic is turned around compared to the default of the team */
    var changedRotation = false
        private set

    val chosen: Boolean
        get() = clipboard != null

    /** The schematic is turned by 180 degrees when pasted */
    val rotated: Boolean
        get() = team.area.rotate xor changedRotation

    init {
        fight.phases.onEnter(phases(FightPhase.POST_SCHEM_SETUP)) { prepare() }
        fight.phases.onLeave(phases(FightPhase.POST_SCHEM_SETUP)) { applyReplacements() }
    }

    /**
     * Loads the revision of the schematic, the latest one if negative.
     */
    fun load(node: SchematicNode, revision: Int = -1) {
        try {
            val loaded = SchematicData(node, revision).load()
            if (node.replaceColor()) ClipboardPaster.replaceTeamColor(loaded, team.dyeColor)
            id = node.getId()
            clipboard = loaded
        } catch (e: IOException) {
            team.broadcastSystem("SCHEMATIC_UNLOADABLE")
            fight.plugin.logger.log(Level.SEVERE, e) { "Could not load schematic ${node.name}" }
        }
    }

    /**
     * Uses a schematic that is already loaded, like one embedded in a replay.
     */
    fun use(id: Int, clipboard: Clipboard) {
        this.id = id
        this.clipboard = clipboard
    }

    fun changeRotation(changed: Boolean) {
        changedRotation = changed
    }

    internal fun reset() {
        id = 0
        clipboard = null
        changedRotation = false
    }

    private fun prepare() {
        if (!chosen && fight.settings.runsItself && fight.settings.publicSchematicFallback) PublicSchematics.random(fight.config)?.let { load(it) }
        // Without a schematic the observers still learn that the team has none, a replay waits for both teams
        fight.observers.forEach { it.schematicPasted(team, id, changedRotation) }
        if (!chosen) return

        // A fight driven by another plugin, like a replay, goes on with the pasted blocks right away
        if (fight.settings.runsItself) Bukkit.getScheduler().runTask(fight.plugin, Runnable { paste() }) else paste()
    }

    /**
     * Pastes the schematic into the area of the team.
     */
    fun paste() {
        val clipboard = clipboard ?: return
        val freeze = WorldFreeze(fight.plugin)

        team.teleportToSpawn()
        fight.hiders.schematicPasting(team)

        val dimensions = ClipboardPaster.dimensions(clipboard)
        val aligned = fight.config.Schematic.PasteAligned
        val waterDepth = fight.config.Arena.WaterDepth
        val turn = if (rotated) 1.0 else 0.0
        val offset = Vector(
            if (aligned && fight.arena.blueToRedX != 0) region.sizeX / 2.0 - dimensions.blockX else -dimensions.blockX / 2.0,
            if (waterDepth != 0) (waterDepth - ClipboardPaster.waterDepth(clipboard)).toDouble() else 0.0,
            if (aligned && fight.arena.blueToRedZ != 0) region.sizeZ / 2.0 - dimensions.blockZ else -dimensions.blockZ / 2.0,
        ).add(Vector(turn, 0.0, turn))

        ClipboardPaster.paste(
            clipboard,
            Location(fight.world, region.centerX, region.minY.toDouble(), region.centerZ),
            offset,
            AffineTransform().rotateY(if (rotated) 180.0 else 0.0),
        )

        fight.hiders.schematicPasted(team)
        Bukkit.getScheduler().runTaskLater(fight.plugin, Runnable { freeze.release() }, 3)
    }

    /**
     * Replaces all blocks of a type in the schematic area.
     */
    fun replace(target: Material, replacement: Material) {
        region.forEachBlock { x, y, z ->
            val block = fight.world.getBlockAt(x, y, z)
            if (block.type == target) block.type = replacement
        }
    }

    private fun applyReplacements() {
        if (!chosen) return

        val withoutUpdates = fight.config.Schematic.ReplacementsWithoutBlockUpdates
        if (withoutUpdates.isNotEmpty()) {
            val freeze = WorldFreeze(fight.plugin)
            withoutUpdates.forEach { (target, replacement) -> replace(target, replacement) }
            freeze.release()
        }

        fight.config.Schematic.ReplacementsWithBlockUpdates.forEach { (target, replacement) -> replace(target, replacement) }
    }
}
