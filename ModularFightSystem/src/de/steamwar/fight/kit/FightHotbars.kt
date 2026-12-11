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
import de.steamwar.fight.schematic.SchematicMenu
import de.steamwar.gamecore.hotbar.Hotbar
import de.steamwar.gamecore.hotbar.HotbarItem
import de.steamwar.gamecore.hotbar.Hotbars
import de.steamwar.inventory.SWItem
import org.bukkit.Material
import org.bukkit.enchantments.Enchantment
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemFlag
import org.bukkit.inventory.ItemStack

/**
 * The hotbars of the players before the fight.
 */
class FightHotbars(private val fight: Fight) {

    val service = Hotbars(fight.plugin)

    private fun item(material: Material, key: String, enchanted: Boolean = false, onClick: (Player) -> Unit) = HotbarItem({ player ->
        ItemStack(material).apply {
            editMeta { meta ->
                meta.setDisplayName(fight.message.parse(key, player, fight.config.GameName))
                if (enchanted) {
                    meta.addEnchant(Enchantment.UNBREAKING, 1, true)
                    meta.addItemFlags(ItemFlag.HIDE_ENCHANTS)
                }
            }
        }
    }, onClick)

    private fun Hotbar.withKitButton(leader: Boolean): Hotbar =
        if (fight.kits.available(leader).size > 1) with(1, item(Material.LEATHER_CHESTPLATE, "CHOOSE_KIT", true) { KitMenu.open(fight, it) }) else this

    private val respawn = item(Material.BEACON, "RESPAWN") { player -> fight.team(player)?.let { player.teleport(it.spawn) } }

    /** A member of a team */
    val member: Hotbar = Hotbar().withKitButton(false).with(7, respawn)

    /** A leader that has a schematic and is not ready yet */
    val leaderNotReady: Hotbar = Hotbar().withKitButton(true).with(7, respawn)
        .let { if (fight.settings.automaticTeams) it.with(2, item(Material.PAPER, "REQUESTS") { player -> fight.joinRequests.openDecisionMenu(player) }) else it }
        .with(3, HotbarItem({ player ->
            SWItem.getPlayerSkull("AdmiralSeekrank").itemStack.apply { editMeta { it.setDisplayName(fight.message.parse("MANAGE_PLAYERS", player)) } }
        }) { player -> TeamMenu.open(fight, player) })
        .with(4, item(Material.LIME_DYE, "TEAM_NOT_READY", true) { player -> fight.team(player)?.setReady(true) })

    /** A leader that has to choose a schematic */
    val leaderChoosingSchematic: Hotbar = leaderNotReady.with(4, item(Material.CAULDRON, "CHOOSE_SCHEMATIC", true) { SchematicMenu.open(fight, it) })

    /** A leader that is ready */
    val leaderReady: Hotbar = member.without(1).with(4, item(Material.GRAY_DYE, "TEAM_READY", true) { player -> fight.team(player)?.setReady(false) })

    /** A spectator that can ask to join a team */
    val spectator: Hotbar = (0 until Hotbar.HOTBAR_SIZE).fold(Hotbar()) { hotbar, slot ->
        hotbar.with(slot, item(Material.PAPER, "JOIN_REQUEST") { fight.joinRequests.openRequestMenu(it) })
    }
}
