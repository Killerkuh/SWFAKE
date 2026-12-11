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

package de.steamwar.gamecore.hotbar

import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.event.Cancellable
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.block.Action
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.PlayerInventory
import org.bukkit.plugin.Plugin

/**
 * An item in the hotbar that runs an action when the player clicks it.
 *
 * @param item the item, built for the player that gets it (for the translated name)
 */
class HotbarItem(val item: (Player) -> ItemStack, val onClick: (Player) -> Unit)

/**
 * A hotbar of clickable items. A hotbar is immutable, [with] and [without] build variants of it.
 */
class Hotbar private constructor(private val items: Map<Int, HotbarItem>) {

    constructor() : this(emptyMap())

    fun with(slot: Int, item: HotbarItem): Hotbar {
        require(slot in 0 until HOTBAR_SIZE) { "No hotbar slot $slot" }
        return Hotbar(items + (slot to item))
    }

    fun without(slot: Int) = Hotbar(items - slot)

    operator fun get(slot: Int) = items[slot]

    /**
     * Clears the inventory of the player and gives the items. Clicks on them run their action until the player gets
     * another hotbar or the inventory is changed with [Hotbars.clear].
     */
    fun give(player: Player, hotbars: Hotbars) {
        player.inventory.clear()
        items.forEach { (slot, item) -> player.inventory.setItem(slot, item.item(player)) }
        hotbars.active[player] = this
    }

    companion object {
        const val HOTBAR_SIZE = 9
    }
}

/**
 * Runs the actions of the hotbar items clicked by the players. A player can click once every half second, players spam
 * right-click.
 */
class Hotbars(plugin: Plugin) : Listener {

    internal val active = HashMap<Player, Hotbar>()
    private val clicked = HashSet<Player>()

    /**
     * Players whose clicks are not handled, for example while they edit a kit.
     */
    var ignoreClicksOf: (Player) -> Boolean = { false }

    init {
        Bukkit.getPluginManager().registerEvents(this, plugin)
        Bukkit.getScheduler().runTaskTimer(plugin, Runnable { clicked.clear() }, 10, 10)
    }

    fun clear(player: Player) {
        active.remove(player)
    }

    fun of(player: Player): Hotbar? = active[player]

    @EventHandler
    fun onInteract(event: PlayerInteractEvent) {
        if (event.action == Action.PHYSICAL || event.hand != EquipmentSlot.HAND) return
        click(event.player, event.player.inventory.heldItemSlot, event)
    }

    @EventHandler
    fun onInventoryClick(event: InventoryClickEvent) {
        if (event.slot !in 0 until Hotbar.HOTBAR_SIZE || event.clickedInventory !is PlayerInventory) return
        click(event.whoClicked as Player, event.slot, event)
    }

    @EventHandler
    fun onQuit(event: PlayerQuitEvent) {
        active.remove(event.player)
        clicked.remove(event.player)
    }

    private fun click(player: Player, slot: Int, event: Cancellable) {
        val item = active[player]?.get(slot) ?: return
        if (ignoreClicksOf(player)) return

        event.isCancelled = true
        if (!clicked.add(player)) return
        item.onClick(player)
    }
}
