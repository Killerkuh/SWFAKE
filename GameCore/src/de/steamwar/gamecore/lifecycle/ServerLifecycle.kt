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

package de.steamwar.gamecore.lifecycle

import org.bukkit.Bukkit
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.plugin.Plugin

/**
 * Starting and stopping of a game server.
 */
object ServerLifecycle {

    /**
     * Kicks the players one after another before stopping the server, so the lobby is not flooded by all of them at
     * once.
     */
    fun staggeredShutdown(plugin: Plugin) {
        val player = Bukkit.getOnlinePlayers().firstOrNull()
        if (player == null) {
            Bukkit.shutdown()
            return
        }

        player.kick()
        Bukkit.getScheduler().runTaskLater(plugin, Runnable { staggeredShutdown(plugin) }, 10)
    }

    /**
     * Stops the server when the last player leaves.
     */
    fun shutdownWhenEmpty(plugin: Plugin): Listener = ShutdownWhenEmpty().also { Bukkit.getPluginManager().registerEvents(it, plugin) }

    /**
     * The arena given with `-DarenaMap`, which the server reports to the lobby.
     */
    fun applyArenaMap() {
        System.getProperty("arenaMap")?.let { de.steamwar.core.WorldIdentifier.setArena(it) }
    }

    class ShutdownWhenEmpty : Listener {

        @EventHandler(priority = EventPriority.MONITOR)
        fun onQuit(event: PlayerQuitEvent) {
            if (Bukkit.getOnlinePlayers().all { it == event.player }) Bukkit.shutdown()
        }
    }
}
