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

import de.steamwar.fight.fight.Fight
import de.steamwar.fight.fight.FightPhase
import de.steamwar.inventory.SWInventory
import de.steamwar.inventory.SchematicSelector
import de.steamwar.sql.SchematicNode
import de.steamwar.sql.SchematicType
import de.steamwar.sql.SteamwarUser
import net.md_5.bungee.api.ChatMessageType
import org.bukkit.Material
import org.bukkit.entity.Player

/**
 * The menu of a leader to choose the schematic of the team: one row per schematic type of the game mode, with private,
 * unchecked and public schematics.
 */
object SchematicMenu {

    fun open(fight: Fight, player: Player) {
        if (fight.phase != FightPhase.PRE_SCHEM_SETUP) {
            fight.message.sendPrefixless("SCHEM_NO_ENEMY", player, ChatMessageType.ACTION_BAR)
            return
        }

        val types = listOf(fight.config.Schematic.Type) + fight.config.Schematic.SubTypes
        val inventory = SWInventory(player, types.size * 9, fight.message.parse("SCHEM_TITLE", player, fight.config.GameName))
        types.forEachIndexed { row, type -> typeRow(fight, player, inventory, type, row * 9) }
        inventory.setCallback(-999) { player.closeInventory() }
        inventory.open()
    }

    private fun typeRow(fight: Fight, player: Player, inventory: SWInventory, type: SchematicType, start: Int) {
        inventory.setItem(start + 8, Material.REDSTONE, fight.message.parse("SCHEM_PUBLIC", player, type.name())) {
            player.closeInventory()
            select(fight, player, type, publics = true)
        }

        if (fight.publicSchematicsOnly()) {
            inventory.setItem(start, Material.GRAY_DYE, fight.message.parse("SCHEM_PRIVATE_FORBIDDEN", player, type.name())) {}
            return
        }

        val userId = SteamwarUser.get(player.uniqueId)!!.getId()
        val checkType = type.checkType()
        if (fight.event == null && checkType != null && checkType != type && SchematicNode.getAllAccessibleSchematicsOfType(userId, checkType.toDB()).isNotEmpty()) {
            inventory.setItem(start + 4, Material.ANVIL, fight.message.parse("SCHEM_UNCHECKED", player, type.name())) {
                player.closeInventory()
                select(fight, player, checkType, publics = false)
            }
        }

        if (SchematicNode.getAllAccessibleSchematicsOfType(userId, type.toDB()).isEmpty()) {
            inventory.setItem(start, Material.GRAY_DYE, fight.message.parse("SCHEM_NO_PRIVATE", player, type.name())) {}
            return
        }

        inventory.setItem(start, Material.CAULDRON, fight.message.parse("SCHEM_PRIVATE", player, type.name())) {
            player.closeInventory()
            select(fight, player, type, publics = false)
        }
    }

    private fun select(fight: Fight, player: Player, type: SchematicType, publics: Boolean) {
        val selector = object : SchematicSelector(player, selectSchematicType(type), { node ->
            player.closeInventory()
            if (fight.phase == FightPhase.PRE_SCHEM_SETUP) fight.team(player)?.chooseSchematic(node)
        }) {
            override fun getSchematicList(parent: SchematicNode?): List<SchematicNode> {
                val configured = fight.config.Schematic.Publics
                if (!publics || parent != null || configured.isEmpty()) return super.getSchematicList(parent)
                return configured.mapNotNull { SchematicNode.byId(it) }
            }
        }
        selector.publicMode = if (publics) SchematicSelector.PublicMode.PUBLIC_ONLY else SchematicSelector.PublicMode.PRIVATE_ONLY
        selector.open()
    }
}
