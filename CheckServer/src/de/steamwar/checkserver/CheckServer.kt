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

package de.steamwar.checkserver

import de.steamwar.fight.ModularFightSystem
import de.steamwar.fight.event.FightObserver
import de.steamwar.fight.fight.Fight
import de.steamwar.fight.fight.FightPhase
import de.steamwar.fight.fight.FightTeam
import de.steamwar.gamecore.config.WorldConfig
import de.steamwar.gamecore.message.parseForLogin
import de.steamwar.gamecore.world.ArenaReset
import de.steamwar.message.Message
import de.steamwar.sql.GameModeConfig
import de.steamwar.sql.NodeData
import de.steamwar.sql.SchematicNode
import de.steamwar.sql.SteamwarUser
import de.steamwar.sql.UserPerm
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerCommandPreprocessEvent
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerLoginEvent
import org.bukkit.plugin.java.JavaPlugin

/**
 * Runs the fight as check server: the schematic of `-DcheckSchemID` is pasted for blue, the revision before it for red
 * if it was checked before. Only checkers and the owner of the schematic may join, they test the schematic alone.
 */
class CheckServer : JavaPlugin(), Listener {

    private val schematicId = WorldConfig.intArgument("checkSchemID")
    private lateinit var message: Message
    private lateinit var fight: Fight
    private lateinit var schematic: SchematicNode

    override fun onLoad() {
        ModularFightSystem.configure {
            automaticTeams = false
            singleTeamStart = true
            publicSchematicFallback = false
            limitedSetup = false
            spectateDuration = 3600
            teamAreaBorders = false
            techHider = false
            restartAfterFight = false
            saveStatistics = false
            reportToLobby = false
        }
        ModularFightSystem.onStart(::start)
    }

    private fun start(fight: Fight) {
        this.fight = fight
        message = Message("de.steamwar.checkserver.CheckServer", classLoader)
        schematic = SchematicNode.getSchematicNode(schematicId) ?: error("The schematic $schematicId to check does not exist")

        fight.teams.blue.schematic.load(schematic)
        if (schematic.isPrepared()) fight.teams.red.schematic.load(schematic, NodeData.getRevisions(schematic) - 1)

        fight.observers += object : FightObserver {
            override fun schematicPasted(team: FightTeam, schematicId: Int, changedRotation: Boolean) {
                // The schematic is pasted the tick after
                if (team == fight.teams.red && schematicId != 0) Bukkit.getScheduler().runTaskLater(this@CheckServer, Runnable { disarmRed() }, 2)
            }
        }
        fight.phases.listener(FightPhase.ALL, this)

        ResetArenaCommand(this, message).register()
        ResetRedCommand(this, message).register()
        TechAreaCommand(fight, message).register()
        StateCommand(fight, message).register()
        HiderHighlightCommand(fight, message).register()
    }

    /**
     * The former revision only shows how the schematic changed, it can not explode.
     */
    private fun disarmRed() = fight.teams.red.schematic.replace(Material.TNT, Material.RED_WOOL)

    fun pasteRed() {
        fight.teams.red.schematic.paste()
        disarmRed()
    }

    fun resetArena() {
        ArenaReset.reset(fight.world, fight.arena.region, beforeResend = fight.hiders::arenaReset)
        fight.teams.blue.schematic.paste()
        pasteRed()
    }

    private fun mayCheck(user: SteamwarUser): Boolean {
        if (user.getId() == schematic.owner) return true
        if (user.hasPerm(UserPerm.ADMINISTRATION)) return true

        val gameMode = GameModeConfig.getAll<Any>().firstOrNull { it.Schematic.Type?.checkType()?.name() == schematic.schemtype.name() }
            ?: GameModeConfig.getDefaults<Any>()
        if (gameMode.Checkers.isEmpty() && user.hasPerm(UserPerm.CHECK)) return true
        return user.getId() in gameMode.Checkers
    }

    @EventHandler
    fun onLogin(event: PlayerLoginEvent) {
        val user = SteamwarUser.get(event.player.uniqueId)
        if (user != null && mayCheck(user)) return

        @Suppress("DEPRECATION")
        event.disallow(PlayerLoginEvent.Result.KICK_OTHER, message.parseForLogin("CHECK_JOIN_DENIED", event.player))
    }

    /**
     * The checker tests the schematic on their own: they lead blue and the fight starts as soon as they are ready.
     */
    @EventHandler(priority = EventPriority.HIGH)
    fun onJoin(event: PlayerJoinEvent) {
        val player = event.player
        player.isOp = true
        if (fight.phase != FightPhase.SPECTATE && fight.team(player) == null) fight.teams.blue.addMember(player)

        if (fight.phase == FightPhase.PRE_LEADER_SETUP) {
            fight.phases.switchTo(FightPhase.PRE_SCHEM_SETUP)
            fight.phases.switchTo(FightPhase.POST_SCHEM_SETUP)
        }
    }

    @EventHandler
    fun onCommand(event: PlayerCommandPreprocessEvent) {
        if (!event.message.contains("copy") && !event.message.contains("cut")) return

        event.isCancelled = true
        message.send("CHECK_COMMAND_LOCKED", event.player)
        logger.severe("${event.player.name} tried to use a copy command!")
    }
}
