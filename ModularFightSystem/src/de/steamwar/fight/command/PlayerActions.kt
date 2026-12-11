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

package de.steamwar.fight.command

import de.steamwar.fight.fight.Fight
import de.steamwar.fight.fight.FightPhase
import de.steamwar.fight.fight.FightPlayer
import de.steamwar.fight.fight.FightTeam
import net.md_5.bungee.api.ChatMessageType
import org.bukkit.Bukkit
import org.bukkit.entity.Player

/**
 * What players can do with their team, from commands and menus. Each action tells the player why it is not possible.
 */
class PlayerActions(private val fight: Fight) {

    private fun actionBar(player: Player, key: String, vararg params: Any) {
        fight.message.sendPrefixless(key, player, ChatMessageType.ACTION_BAR, *params)
    }

    private fun inSetup(player: Player): Boolean {
        if (fight.phase in FightPhase.SETUP) return true
        actionBar(player, "FIGHT_ALREADY_STARTED")
        return false
    }

    fun member(player: Player): FightPlayer? = fight.fightPlayer(player) ?: run {
        actionBar(player, "NO_TEAM")
        null
    }

    fun leader(player: Player): FightPlayer? {
        val fightPlayer = member(player) ?: return null
        if (fightPlayer.isLeader) return fightPlayer
        actionBar(player, "NOT_LEADER")
        return null
    }

    private fun leaderTeam(player: Player): FightTeam? = leader(player)?.team

    fun toggleReady(player: Player) {
        val team = leaderTeam(player) ?: return
        team.setReady(!team.ready)
    }

    fun toggleSkip(player: Player) {
        leaderTeam(player)?.toggleSkip()
    }

    fun leave(player: Player) {
        if (!inSetup(player)) return
        member(player)?.team?.removePlayer(player)
    }

    fun kick(player: Player, targetName: String) {
        if (!inSetup(player)) return
        val team = leaderTeam(player) ?: return

        val target = Bukkit.getPlayer(targetName)
        if (target == null) {
            actionBar(player, "PLAYER_UNAVAILABLE")
            return
        }
        if (target !in team) {
            actionBar(player, "NOT_IN_TEAM", target.name)
            return
        }

        team.removePlayer(target)
    }

    fun promote(player: Player, target: Player) {
        val team = leaderTeam(player) ?: return
        team[target]?.let { team.setLeader(it, false) }
    }

    fun chooseKit(player: Player, name: String) {
        if (!inSetup(player)) return
        val fightPlayer = member(player) ?: return

        val kit = fight.kits.byName(name)
        if (kit == null || !kit.usableBy(fightPlayer.isLeader)) {
            actionBar(player, "KIT_UNAVAILABLE")
            return
        }

        fightPlayer.kit = kit
        actionBar(player, "KIT_CHOSEN", kit.name)
    }
}
