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

package de.steamwar.fight.kit

import de.steamwar.fight.fight.Fight
import de.steamwar.inventory.SWAnvilInv
import de.steamwar.inventory.SWInventory
import de.steamwar.inventory.SWItem
import de.steamwar.inventory.SWListInv
import org.bukkit.Material
import org.bukkit.entity.Player

/**
 * The menu to look at and choose kits.
 */
object KitMenu {

    fun open(fight: Fight, player: Player, query: String = "") {
        val fightPlayer = fight.fightPlayer(player) ?: return
        val entries = fight.kits.available(fightPlayer.isLeader)
            .filter { it.name.contains(query, ignoreCase = true) }
            .map { SWListInv.SWListEntry(SWItem(Material.LEATHER_CHESTPLATE, it.name, null, it.leaderExclusive, null), it) }

        val inventory = SWListInv(player, fight.message.parse("KIT_SELECTION_TITLE", player), false, entries) { _, kit -> preview(fight, player, kit) }
        inventory.setCallback(-999) { player.closeInventory() }
        if (entries.isEmpty()) inventory.setItem(22, SWItem(Material.BARRIER, fight.message.parse("KIT_NO_KITS", player)))
        inventory.setItem(50, Material.NAME_TAG, fight.message.parse("KIT_SEARCH", player)) {
            val search = SWAnvilInv(player, fight.message.parse("KITSEARCH_TITLE", player))
            search.setItem(Material.PAPER)
            search.setCallback { open(fight, player, it) }
            search.open()
        }
        inventory.open()
    }

    private fun preview(fight: Fight, player: Player, kit: Kit) {
        val inventory = SWInventory(player, 54, kit.name)
        kit.items.take(36).forEachIndexed { slot, item -> item?.let { inventory.setItem(slot, SWItem().setItemStack(it)) } }
        kit.armorItems.forEachIndexed { slot, item -> item?.let { inventory.setItem(36 + slot, SWItem().setItemStack(it)) } }

        inventory.setCallback(-999) { player.closeInventory() }
        inventory.setItem(45, Material.LIME_DYE, fight.message.parse("KIT_PREVIEW_CHOOSE", player)) {
            fight.actions.chooseKit(player, kit.name)
            player.closeInventory()
        }
        inventory.setItem(53, Material.RED_DYE, fight.message.parse("KIT_PREVIEW_BACK", player)) { open(fight, player) }
        inventory.open()
    }
}
