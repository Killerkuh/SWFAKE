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

package de.steamwar.fight.fight

import de.steamwar.fight.arena.TeamArea
import de.steamwar.fight.event.TeamLeaveEvent
import de.steamwar.fight.event.TeamSpawnEvent
import de.steamwar.fight.schematic.TeamSchematic
import de.steamwar.gamecore.message.LocalizedMessage
import de.steamwar.gamecore.region.Region
import de.steamwar.gamecore.team.GameTeam
import de.steamwar.gamecore.team.TeamSide
import de.steamwar.sql.SchematicNode
import net.md_5.bungee.api.ChatMessageType
import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.attribute.Attribute
import org.bukkit.entity.Player
import java.util.UUID

/**
 * A team of the fight with its area, schematic and leader.
 *
 * @param designatedLeader the only player that may lead the team, null for anyone
 */
class FightTeam internal constructor(
    val fight: Fight,
    val side: TeamSide,
    name: String,
    colorCode: Char,
    val area: TeamArea,
    designatedLeader: UUID?,
) : GameTeam<FightPlayer>(side.name.lowercase().replaceFirstChar { it.uppercase() }, name, colorCode) {

    var designatedLeader: UUID? = designatedLeader
        private set

    var ready = false
        private set

    private var skipRequested = false

    /** The leader has no schematic of their own, only public schematics can be chosen */
    var publicsOnly = false
        private set

    val schematic = TeamSchematic(this)

    val isBlue: Boolean
        get() = side == TeamSide.BLUE

    val opposite: FightTeam
        get() = fight.teams.opposite(this)

    val spawn
        get() = area.spawn

    val pasteRegion: Region
        get() = area.paste

    val extendRegion: Region
        get() = area.extend

    val alivePlayers: Int
        get() = members.count { it.alive }

    val allOut: Boolean
        get() = members.none { it.alive }

    val currentHearts: Double
        get() = members.filter { it.alive }.sumOf { it.player.health }

    val heartRatio: Double
        get() = if (members.isEmpty()) 0.0 else currentHearts / (members.size * 20)

    fun canBeLeader(player: Player) = leader == null && (designatedLeader == null || designatedLeader == player.uniqueId)

    fun addMember(player: Player, silent: Boolean = false) {
        val fightPlayer = this[player] ?: FightPlayer(this, player)
        fightPlayer.revive()
        fight.spectatorTeam.removeEntry(player.name)
        putMember(fightPlayer, player.name)
        Bukkit.getPluginManager().callEvent(TeamSpawnEvent(fightPlayer))

        player.health = player.getAttribute(Attribute.MAX_HEALTH)?.value ?: 20.0
        player.teleport(spawn)
        player.getAttribute(Attribute.ATTACK_SPEED)?.baseValue = 16.0
        player.foodLevel = 20
        player.inventory.clear()

        if (fight.phase == FightPhase.SPECTATE) {
            player.gameMode = GameMode.SPECTATOR
        } else {
            player.gameMode = GameMode.SURVIVAL
            if (fight.phase in FightPhase.INGAME) fightPlayer.giveKit() else fight.hotbars.member.give(player, fight.hotbars.service)
        }

        if (fight.phase == FightPhase.RUNNING) fightPlayer.startBoardingCountdown()
        fight.hiders.teamChanged(player, this)

        if (leader == null) {
            setLeader(fightPlayer, silent)
        } else if (!silent) {
            fight.ui.subtitle(LocalizedMessage("UI_PLAYER_JOINS", prefix, player.name))
        }
    }

    fun removePlayer(player: Player) {
        val fightPlayer = this[player] ?: return
        Bukkit.getPluginManager().callEvent(TeamLeaveEvent(fightPlayer))

        val wasLeader = fightPlayer.isLeader
        fightPlayer.stopBoardingCountdown()
        removeMember(fightPlayer, player.name)
        fight.spectatorTeam.addEntry(player.name)
        fight.ui.subtitle(LocalizedMessage("UI_PLAYER_LEAVES", prefix, player.name))
        if (wasLeader) leaderLeft()

        player.teleport(fight.arena.spectatorSpawn)
        player.gameMode = GameMode.SPECTATOR
        player.inventory.clear()
        if (player.isOnline) {
            fight.hiders.teamChanged(player, this)
            if (fight.variableTeams) fight.hotbars.spectator.give(player, fight.hotbars.service)
        }
    }

    /**
     * Removes the members that left, the next round starts without them.
     *
     * @param promote without the leader, the first member left leads
     */
    fun removeOfflineMembers(promote: Boolean = true) {
        members.filter { !it.online }.forEach { removeMember(it, it.name) }
        if (promote && leader == null) members.firstOrNull()?.let { setLeader(it, true) }
    }

    private fun leaderLeft() {
        val next = members.firstOrNull()
        if (next != null) {
            setLeader(next, false)
        } else if (fight.phase != FightPhase.PRE_LEADER_SETUP && fight.event == null && fight.settings.runsItself) {
            Bukkit.getScheduler().runTask(fight.plugin, Runnable { fight.phases.switchTo(FightPhase.PRE_LEADER_SETUP) })
        }
    }

    fun setLeader(newLeader: FightPlayer, silent: Boolean) {
        leader?.let { old ->
            if (old.online && fight.phase in FightPhase.SETUP) fight.hotbars.member.give(old.player, fight.hotbars.service)
            fight.kits.byName(fight.config.Kits.MemberDefault)?.let { old.kit = it }
        }

        leader = newLeader
        designatedLeader = null
        if (ready) setReady(false)

        if (!silent) fight.ui.subtitle(LocalizedMessage("UI_LEADER_JOINS", prefix, newLeader.name))

        publicsOnly = SchematicNode.getAllAccessibleSchematicsOfType(newLeader.userId, fight.config.Schematic.Type.toDB()).isEmpty()
        fight.kits.byName(fight.config.Kits.LeaderDefault)?.let { newLeader.kit = it }

        // In the fight the leader keeps the kit
        if (newLeader.online && fight.phase in FightPhase.SETUP) {
            val hotbar = if (fight.phase == FightPhase.POST_SCHEM_SETUP) fight.hotbars.leaderNotReady else fight.hotbars.leaderChoosingSchematic
            hotbar.give(newLeader.player, fight.hotbars.service)
        }

        if (fight.phase == FightPhase.PRE_LEADER_SETUP && opposite.leader?.online == true && fight.settings.runsItself) {
            fight.phases.switchTo(FightPhase.PRE_SCHEM_SETUP)
        }
    }

    /**
     * Chooses the schematic of the team. Once both teams chose, the schematics are pasted.
     */
    fun chooseSchematic(node: SchematicNode) {
        if (node.schemtype.check()) fight.message.broadcast("SCHEMATIC_UNCHECKED", coloredName)
        schematic.load(node)
        broadcastActionBar("SCHEMATIC_CHOSEN", fight.config.GameName, node.name)
        schematicChosen()
    }

    internal fun schematicChosen() {
        if (fight.phase == FightPhase.PRE_SCHEM_SETUP && (opposite.schematic.chosen || fight.settings.singleTeamStart)) {
            fight.phases.switchTo(FightPhase.POST_SCHEM_SETUP)
        } else if (fight.phase in FightPhase.SCHEMATIC_PASTED && fight.phase != FightPhase.SPECTATE) {
            schematic.paste()
        }
    }

    fun setReady(ready: Boolean) {
        val leader = leader ?: return
        if (!schematic.chosen) {
            fight.message.sendPrefixless("SCHEMATIC_REQUIRED", leader.player, ChatMessageType.ACTION_BAR)
            return
        }

        this.ready = ready
        if (ready) {
            broadcastActionBar("TEAM_READY")
            if (leader.online) fight.hotbars.leaderReady.give(leader.player, fight.hotbars.service)
            if (opposite.ready || fight.settings.singleTeamStart) fight.phases.switchTo(FightPhase.PRE_RUNNING)
        } else {
            broadcastActionBar("TEAM_NOT_READY")
            if (leader.online) fight.hotbars.leaderNotReady.give(leader.player, fight.hotbars.service)
        }
    }

    /**
     * The leader wants to skip to the next phase, it is skipped once both leaders want to.
     */
    fun toggleSkip() {
        skipRequested = !skipRequested
        if (!skipRequested) {
            broadcastActionBar("SKIP_NOT_READY")
            return
        }

        broadcastActionBar("SKIP_READY")
        if (opposite.skipRequested || fight.settings.singleTeamStart) {
            skipRequested = false
            opposite.skipRequested = false
            fight.skipCountdowns()
        }
    }

    /**
     * Prepares the team for the next fight: the members stay, the schematic and the ready state are gone.
     */
    internal fun reset() {
        skipRequested = false
        ready = false
        schematic.reset()

        val previousLeader = leader?.takeIf { it.online }
        val remaining = members.filter { it.online && it != previousLeader }.map { it.player }
        members.filter { !it.online }.forEach { scoreboardTeam.removeEntry(it.name) }
        clearMembers()

        previousLeader?.let { addMember(it.player, silent = true) }
        remaining.forEach { addMember(it, silent = true) }

        if (fight.variableTeams && leader == null) {
            Bukkit.getOnlinePlayers().shuffled().firstOrNull { fight.team(it) == null && canBeLeader(it) }?.let { addMember(it) }
        }
    }

    fun teleportToSpawn() {
        members.filter { it.online }.forEach { it.player.teleport(spawn) }
    }

    fun broadcastActionBar(key: String, vararg params: Any) {
        members.filter { it.online }.forEach { fight.message.sendPrefixless(key, it.player, ChatMessageType.ACTION_BAR, *params) }
    }

    fun broadcastSystem(key: String, vararg params: Any) {
        members.filter { it.online }.forEach { fight.message.send(key, it.player, *params) }
    }
}
