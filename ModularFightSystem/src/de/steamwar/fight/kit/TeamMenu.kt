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
import de.steamwar.inventory.SWListInv
import org.bukkit.Bukkit
import org.bukkit.entity.Player

/**
 * The menu of a leader to remove members (left click) or make them leader (right click).
 */
object TeamMenu {

    fun open(fight: Fight, leader: Player) {
        val team = fight.team(leader) ?: return
        val entries = SWListInv.createPlayerList(leader.uniqueId).filter { entry -> Bukkit.getPlayer(entry.`object`)?.let { it in team } == true }
        entries.forEach { it.item.setLore(fight.message.parse("MANAGE_LORE1", leader), fight.message.parse("MANAGE_LORE2", leader)) }

        val inventory = SWListInv(leader, fight.message.parse("MANAGE_TITLE", leader), entries) { click, uuid ->
            leader.closeInventory()
            val target = Bukkit.getPlayer(uuid) ?: return@SWListInv
            if (click.isLeftClick) {
                fight.actions.kick(leader, target.name)
            } else if (click.isRightClick) {
                fight.actions.promote(leader, target)
            }
        }
        inventory.setCallback(-999) { leader.closeInventory() }
        inventory.open()
    }
}
