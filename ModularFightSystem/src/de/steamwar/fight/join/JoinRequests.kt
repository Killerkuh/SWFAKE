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

package de.steamwar.fight.join

import de.steamwar.fight.fight.Fight
import de.steamwar.fight.fight.FightPhase
import de.steamwar.fight.fight.FightTeam
import de.steamwar.gamecore.phase.phases
import de.steamwar.inventory.SWInventory
import de.steamwar.inventory.SWItem
import de.steamwar.inventory.SWListInv
import net.md_5.bungee.api.ChatMessageType
import net.md_5.bungee.api.chat.ClickEvent
import org.bukkit.Material
import org.bukkit.entity.Player

/**
 * A spectator asks to join a team. Before the fight the leader of the team decides, during the fight both leaders.
 */
class JoinRequest internal constructor(private val requests: JoinRequests, val player: Player, val team: FightTeam, deciders: Collection<FightTeam>) {

    private val waitingFor = deciders.toMutableSet()

    fun requires(decider: FightTeam) = decider in waitingFor

    fun accept(decider: FightTeam) {
        // A menu opened earlier can still show a request that is gone, or a fight that ended since
        if (requests[player] !== this) return
        if (!requests.canJoin(player, team)) {
            close()
            return
        }

        waitingFor -= decider
        if (waitingFor.isNotEmpty()) return

        close()
        if (player.isOnline) team.addMember(player)
    }

    fun decline() {
        // A menu opened earlier can still show a request that was decided or replaced since
        if (requests[player] !== this) return
        requests.fight.message.sendPrefixless("REQUEST_YOUR_DECLINED", player, ChatMessageType.ACTION_BAR)
        waitingFor.forEach { it.broadcastSystem("REQUEST_DECLINED", player.name) }
        close()
    }

    internal fun close() {
        requests.remove(this)
    }
}

/**
 * The open join requests of the fight.
 */
class JoinRequests(val fight: Fight) {

    private val requests = LinkedHashMap<Player, JoinRequest>()

    init {
        fight.phases.onEnter(phases(FightPhase.PRE_LEADER_SETUP)) { requests.clear() }
        fight.phases.onEnter(phases(FightPhase.PRE_RUNNING)) { requests.clear() }
        fight.phases.onEnter(phases(FightPhase.SPECTATE)) { requests.clear() }
    }

    operator fun get(player: Player) = requests[player]

    fun open(decider: FightTeam) = requests.values.filter { it.requires(decider) }

    /**
     * The player can join the team: the fight is not decided and the player is in no team, or out of this one.
     */
    internal fun canJoin(player: Player, team: FightTeam): Boolean {
        if (fight.phase == FightPhase.SPECTATE) return false
        val fightPlayer = fight.fightPlayer(player) ?: return true
        return !fightPlayer.alive && fightPlayer.team == team
    }

    fun request(player: Player, team: FightTeam) {
        if (!canJoin(player, team)) return
        if (player in requests) {
            fight.message.sendPrefixless("JOIN_REQUEST_ALREADY", player, ChatMessageType.ACTION_BAR)
            return
        }

        val deciders = if (fight.phase in FightPhase.INGAME) fight.teams.toList() else listOf(team)
        val request = JoinRequest(this, player, team, deciders)
        requests[player] = request

        deciders.mapNotNull { it.leader?.takeIf { leader -> leader.online } }.forEach {
            fight.message.sendPrefixless("JOIN_REQUEST_NOTIFICATION", it.player, "REQUESTS", ClickEvent(ClickEvent.Action.RUN_COMMAND, "/requests"), player.name, team.coloredName)
        }
        fight.message.sendPrefixless("JOIN_REQUEST_CONFIRMATION", player, ChatMessageType.ACTION_BAR)
    }

    fun remove(player: Player) {
        requests.remove(player)
    }

    internal fun remove(request: JoinRequest) {
        requests.remove(request.player, request)
    }

    /**
     * The list of open requests the leader decides on: left click accepts, right click declines.
     */
    fun openDecisionMenu(leader: Player) {
        val team = fight.team(leader) ?: return
        val entries = open(team).map { request ->
            SWListInv.SWListEntry(
                SWItem.getPlayerSkull(request.player).setLore(
                    fight.message.parse("REQUESTS_LEFT_CLICK", leader),
                    fight.message.parse("REQUESTS_RIGHT_CLICK", leader),
                ),
                request,
            )
        }

        val inventory = SWListInv(leader, fight.message.parse("REQUESTS_TITLE", leader), entries) { click, request ->
            leader.closeInventory()
            if (!request.requires(team)) {
                fight.message.send("NO_CONFIRMATION", leader)
            } else if (click.isLeftClick) {
                request.accept(team)
            } else {
                request.decline()
            }
        }
        inventory.setCallback(-999) { leader.closeInventory() }
        inventory.open()
    }

    /**
     * The menu of a spectator to ask to join a team.
     */
    fun openRequestMenu(player: Player) {
        if (fight.phase == FightPhase.SPECTATE) return
        if (player in requests) {
            fight.message.sendPrefixless("JOIN_REQUEST_ALREADY", player, ChatMessageType.ACTION_BAR)
            return
        }

        val inventory = SWInventory(player, 9, fight.message.parse("JOIN_REQUEST_TITLE", player))
        // A dead fighter asks to be revived in the own team
        val own = fight.team(player)
        (if (own != null) listOf(own) else fight.teams.toList()).forEachIndexed { index, team ->
            val slot = if (own != null) 4 else index * 8
            val name = team.leader?.name ?: team.name
            inventory.setItem(slot, dye(team), fight.message.parse("JOIN_REQUEST_TEAM", player, team.prefix + name)) {
                player.closeInventory()
                if (!canJoin(player, team)) return@setItem
                if (team.canBeLeader(player)) team.addMember(player) else request(player, team)
            }
        }
        inventory.open()
    }

    private fun dye(team: FightTeam) = Material.matchMaterial(team.dyeColor.name + "_DYE") ?: Material.GRAY_DYE
}
