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

package de.steamwar.fight.rules

import com.comphenix.tinyprotocol.TinyProtocol
import com.mojang.authlib.GameProfile
import de.steamwar.core.ProtocolWrapper
import de.steamwar.fight.fight.Fight
import de.steamwar.fight.fight.FightPhase
import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerGameModeChangeEvent
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerQuitEvent

/**
 * Spectators are invisible to everyone. Outside of their own team area they see themselves as creative players, so
 * they can not look through blocks into the schematics.
 */
class Spectators(private val fight: Fight) : Listener {

    private val pseudoSpectators = HashSet<Player>()

    init {
        fight.phases.listener(FightPhase.ALL, this)
        fight.phases.task(FightPhase.ALL, 1, 1) { checkPseudoSpectators() }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onJoin(event: PlayerJoinEvent) {
        if (event.player.gameMode == GameMode.SPECTATOR) gameModeChanged(event.player, GameMode.SPECTATOR)
    }

    @EventHandler
    fun onGameModeChange(event: PlayerGameModeChangeEvent) = gameModeChanged(event.player, event.newGameMode)

    @EventHandler
    fun onQuit(event: PlayerQuitEvent) {
        pseudoSpectators.remove(event.player)
    }

    private fun gameModeChanged(player: Player, gameMode: GameMode) {
        Bukkit.getOnlinePlayers().filter { it != player }.forEach {
            if (gameMode == GameMode.SPECTATOR) it.hidePlayer(fight.plugin, player) else it.showPlayer(fight.plugin, player)
        }
    }

    private fun checkPseudoSpectators() {
        Bukkit.getOnlinePlayers().forEach { player ->
            if (player.gameMode != GameMode.SPECTATOR) {
                pseudoSpectators.remove(player)
                return@forEach
            }
            if (fight.isReferee(player)) return@forEach

            val fightPlayer = fight.fightPlayer(player)
            if (fightPlayer == null || !fightPlayer.team.extendRegion.containsPlayerAt(player.location)) {
                if (pseudoSpectators.add(player)) showAs(player, GameMode.CREATIVE)
            } else if (pseudoSpectators.remove(player)) {
                showAs(player, GameMode.SPECTATOR)
            }
        }
    }

    private fun showAs(player: Player, gameMode: GameMode) {
        TinyProtocol.instance.sendPacket(
            player,
            ProtocolWrapper.playerInfoPacketConstructor(ProtocolWrapper.PlayerInfoAction.GAMEMODE, GameProfile(player.uniqueId, player.name), gameMode),
        )
    }
}
