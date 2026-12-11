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

import de.steamwar.fight.FightSettings
import de.steamwar.fight.ModularFightSystem
import de.steamwar.fight.arena.Arena
import de.steamwar.fight.command.KitCommand
import de.steamwar.fight.command.LeaveCommand
import de.steamwar.fight.command.PlayerActions
import de.steamwar.fight.command.ReadyCommand
import de.steamwar.fight.command.RemoveCommand
import de.steamwar.fight.command.RequestsCommand
import de.steamwar.fight.command.SkipCommand
import de.steamwar.fight.command.WinCommand
import de.steamwar.fight.countdown.FightCountdown
import de.steamwar.fight.countdown.PhaseFlow
import de.steamwar.fight.event.FightObserver
import de.steamwar.fight.hider.FightHiders
import de.steamwar.fight.kit.FightHotbars
import de.steamwar.fight.join.JoinRequests
import de.steamwar.fight.join.Joining
import de.steamwar.fight.kit.KitRepository
import de.steamwar.fight.rules.ArenaPhysics
import de.steamwar.fight.rules.Borders
import de.steamwar.fight.rules.FightRules
import de.steamwar.fight.rules.Spectators
import de.steamwar.fight.statistics.FightStatistics
import de.steamwar.fight.ui.FightUI
import de.steamwar.fight.wincondition.WinConditions
import de.steamwar.gamecore.countdown.Countdown
import de.steamwar.gamecore.info.FightInfoReporter
import de.steamwar.gamecore.info.GameInfo
import de.steamwar.gamecore.lifecycle.ServerLifecycle
import de.steamwar.gamecore.message.LocalizedMessage
import de.steamwar.gamecore.phase.PhaseMachine
import de.steamwar.gamecore.phase.phases
import de.steamwar.gamecore.team.GameTeam
import de.steamwar.gamecore.team.TeamPair
import de.steamwar.gamecore.team.TeamSide
import de.steamwar.message.Message
import de.steamwar.sql.GameModeConfig
import org.bukkit.Bukkit
import org.bukkit.GameRule
import org.bukkit.Material
import org.bukkit.Sound
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import org.bukkit.scoreboard.Team
import java.io.File
import java.util.UUID

/**
 * The fight of the server: its phases, teams and what runs in them. The parts of the fight (rules, countdowns, win
 * conditions, ...) bind themselves to the phases.
 */
class Fight internal constructor(
    val plugin: ModularFightSystem,
    val config: GameModeConfig<Material, String>,
    val arena: Arena,
    val settings: FightSettings,
    /** The event fight of the server, null outside of events */
    val event: EventFightSetup?,
    blueLeader: UUID?,
    redLeader: UUID?,
) {

    val message: Message
        get() = ModularFightSystem.message

    val phases = PhaseMachine(plugin, FightPhase.PRE_LEADER_SETUP)

    val phase: FightPhase
        get() = phases.current

    val world = arena.world

    val kits = KitRepository(File(plugin.configFolder, config.Kits.File))

    /** Plugins that pass on what the fight shows, like the recording */
    val observers = mutableListOf<FightObserver>()

    val spectatorTeam: Team = GameTeam.scoreboardTeam("Spectator").apply {
        setOption(Team.Option.NAME_TAG_VISIBILITY, Team.OptionStatus.NEVER)
    }

    val teams = TeamPair(
        createTeam(TeamSide.BLUE, config.Blue.Name, config.Blue.Prefix, blueLeader),
        createTeam(TeamSide.RED, config.Red.Name, config.Red.Prefix, redLeader),
    )

    /**
     * Players choose their teams themselves: they lead free teams and ask to join others. Event teams are fixed.
     */
    val variableTeams: Boolean
        get() = settings.automaticTeams && event == null

    val actions = PlayerActions(this)
    val joinRequests = JoinRequests(this)
    val hotbars = FightHotbars(this)
    val hiders = FightHiders(this)
    val ui = FightUI(this)
    val winConditions = WinConditions(this)

    /** The running countdowns of the fight, a skip shortens all of them */
    internal val countdowns = mutableSetOf<FightCountdown>()

    /** The countdown shown in the boss bar and reported to the lobby */
    var mainCountdown: Countdown? = null
        internal set

    /** The countdown that ends the fight when the time is up, null if the game mode has no time limit. It stays after
     * the fight with the time that was left. */
    var timeOverCountdown: Countdown? = null
        internal set

    var winner: FightTeam? = null
        private set

    /** Short name of the win condition that decided the fight, stored with the fight */
    var winReason = ""
        private set

    /** The decision that ends the fight in the next tick, see [decide] */
    private var pendingDecision: Any? = null

    /**
     * Starts the parts of the fight that run on their own.
     */
    internal fun start() {
        PhaseFlow(this)
        FightRules(this)
        ArenaPhysics(this)
        Borders(this)
        Spectators(this)
        Joining(this)
        FightStatistics(this)
        listOf(ReadyCommand(this), LeaveCommand(this), KitCommand(this), SkipCommand(this), WinCommand(this)).forEach { it.register() }
        if (variableTeams) listOf(RemoveCommand(this), RequestsCommand(this)).forEach { it.register() }
        phases.onChange { _, _ -> Bukkit.getOnlinePlayers().forEach { it.updateCommands() } }
        phases.onEnter(phases(FightPhase.PRE_LEADER_SETUP)) {
            winner = null
            winReason = ""
            pendingDecision = null
        }

        if (settings.reportToLobby) FightInfoReporter(plugin) { gameInfo() }.start()
        if (settings.shutdownWhenEmpty && event == null && !config.Arena.Leaveable) ServerLifecycle.shutdownWhenEmpty(plugin)

        // Coordinates would show where hidden tech is, checks show everything
        world.setGameRule(GameRule.REDUCED_DEBUG_INFO, settings.techHider)
        world.setGameRule(GameRule.LOCATOR_BAR, false)

        if (event != null && settings.runsItself) phases.switchTo(FightPhase.PRE_SCHEM_SETUP)
    }

    private fun gameInfo() = GameInfo(
        gameMode = config.Schematic.Type.toDB(),
        arena = "",
        blueName = teams.blue.coloredName,
        redName = teams.red.coloredName,
        state = phase.name,
        countdown = mainCountdown?.remaining ?: 0,
        blueLeader = teams.blue.leader?.userId ?: 0,
        redLeader = teams.red.leader?.userId ?: 0,
        blueSchematic = teams.blue.schematic.id,
        redSchematic = teams.red.schematic.id,
        bluePlayers = teams.blue.members.map { it.userId },
        redPlayers = teams.red.members.map { it.userId },
    )

    private fun createTeam(side: TeamSide, name: String, prefix: String, leader: UUID?): FightTeam {
        val eventTeam = event?.teamOf(side)
        val teamName = eventTeam?.teamKuerzel ?: name
        val colorCode = eventTeam?.teamColor?.firstOrNull() ?: GameTeam.colorCodeOf(prefix) ?: '7'
        return FightTeam(this, side, teamName, colorCode, arena[side], leader)
    }

    fun team(entity: Entity): FightTeam? = teams.of(entity)

    fun fightPlayer(entity: Entity): FightPlayer? = team(entity)?.get(entity)

    fun isFighting(entity: Entity) = team(entity) != null

    fun isReferee(player: Player) = event?.isReferee(player) ?: false

    /**
     * Ends the fight.
     *
     * @param winner the winning team, null for a draw
     * @param reason short name of the win condition, stored with the fight
     */
    fun win(winner: FightTeam?, reason: String, subtitle: LocalizedMessage) {
        if (phase == FightPhase.SPECTATE || pendingDecision != null) return
        this.winner = winner
        winReason = reason
        ui.showWin(winner, subtitle)
        phases.switchTo(FightPhase.SPECTATE)
    }

    /**
     * Decides the fight now and ends it in the next tick, so the recording and the other listeners still see the event
     * that decided it. Wins until then (like the timeout) do not replace the decision.
     */
    fun decide(winner: FightTeam?, reason: String, subtitle: LocalizedMessage) {
        if (phase == FightPhase.SPECTATE || pendingDecision != null) return
        val decision = Any()
        pendingDecision = decision
        Bukkit.getScheduler().runTask(plugin, Runnable {
            if (pendingDecision !== decision) return@Runnable
            pendingDecision = null
            win(winner, reason, subtitle)
        })
    }

    /**
     * Plays the sound for all players.
     */
    fun playSound(sound: Sound, volume: Float, pitch: Float) {
        observers.forEach { it.sound(sound, volume, pitch) }
        Bukkit.getOnlinePlayers().forEach { it.playSound(it, sound, volume, pitch) }
    }

    /**
     * Shortens all running countdowns by the time of the shortest one.
     */
    fun skipCountdowns() {
        val shortest = countdowns.minOfOrNull { it.remaining } ?: return
        countdowns.toList().forEach { it.skip(shortest) }
        ui.subtitle(LocalizedMessage("UI_SKIP"))
    }

    /**
     * Only public schematics may be chosen: the server or game mode wants it, or a leader has no schematic of their own.
     */
    fun publicSchematicsOnly(): Boolean {
        if (event?.publicSchematicsOnly == true || config.Schematic.OnlyPublicSchematics) return true
        if (config.Schematic.IgnorePublicOnly || event != null) return false
        if (teams.any { it.leader == null }) return false
        return teams.any { it.publicsOnly }
    }
}
