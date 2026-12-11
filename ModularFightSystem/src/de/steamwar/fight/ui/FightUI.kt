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

package de.steamwar.fight.ui

import de.steamwar.core.TPSWatcher
import de.steamwar.fight.fight.Fight
import de.steamwar.fight.fight.FightPhase
import de.steamwar.fight.fight.FightTeam
import de.steamwar.gamecore.message.LocalizedMessage
import de.steamwar.gamecore.phase.phases
import org.bukkit.Bukkit
import org.bukkit.ChatColor
import org.bukkit.boss.BarColor
import org.bukkit.boss.BarStyle
import org.bukkit.boss.BossBar
import org.bukkit.craftbukkit.entity.CraftEntity
import org.bukkit.entity.Player
import java.util.ArrayDeque
import java.util.UUID

/**
 * What the fight shows: a boss bar with the state of the team the player looks at, subtitles one after another and the
 * result as title.
 */
class FightUI(private val fight: Fight) {

    private class BarState(var progress: Double, var text: LocalizedMessage)

    private val blueLeft = BarState(0.5, LocalizedMessage("OLD_STRING", "§7"))
    private val redLeft = BarState(0.5, LocalizedMessage("OLD_STRING", "§7"))
    private val bars = HashMap<UUID, BossBar>()

    private val subtitles = ArrayDeque<LocalizedMessage>()
    private var subtitleScheduled = false

    init {
        if (fight.settings.runsItself) {
            fight.phases.task(FightPhase.ALL, 20, 20) { update() }
            fight.phases.onEnter(phases(FightPhase.PRE_RUNNING)) { subtitle(LocalizedMessage("UI_PRE_RUNNING")) }
            fight.phases.onEnter(phases(FightPhase.RUNNING)) { subtitle(LocalizedMessage("UI_RUNNING")) }
        }
        fight.phases.task(FightPhase.ALL, 5, 5) { sendBars() }
        fight.phases.task(FightPhase.ALL, 20, 20) { watchTps() }
    }

    /**
     * Shows the subtitle to everyone after the ones before it. No subtitles after the fight.
     */
    fun subtitle(message: LocalizedMessage) {
        if (fight.phase == FightPhase.SPECTATE) return

        subtitles += message
        fight.observers.forEach { it.subtitle(message) }
        fight.plugin.logger.info(message.render(fight.message, null))
        if (!subtitleScheduled) nextSubtitle()
    }

    private fun nextSubtitle() {
        val message = subtitles.poll()
        if (message == null) {
            subtitleScheduled = false
            return
        }

        Bukkit.getOnlinePlayers().forEach { it.sendTitle(" ", message.render(fight.message, it), 5, 40, 5) }
        subtitleScheduled = true
        Bukkit.getScheduler().runTaskLater(fight.plugin, Runnable { nextSubtitle() }, 50)
    }

    /**
     * Shows the result as title.
     *
     * @param winner the winning team, null for a draw
     */
    fun showWin(winner: FightTeam?, subtitle: LocalizedMessage) {
        subtitles.clear()
        fight.observers.forEach { it.win(winner, subtitle) }
        fight.plugin.logger.info("${winner ?: "Draw"} ${subtitle.render(fight.message, null)}")

        Bukkit.getOnlinePlayers().forEach {
            it.resetTitle()
            val title = if (winner != null) fight.message.parse("UI_WIN", it, winner.color, winner.name) else fight.message.parse("UI_DRAW", it)
            it.sendTitle(title, subtitle.render(fight.message, it), 5, 40, 5)
        }
    }

    /**
     * Sets the boss bar: the progress and text for players looking from blue to red and from red to blue.
     */
    fun bossBar(leftBlueProgress: Double, leftRedProgress: Double, leftBlueText: LocalizedMessage, leftRedText: LocalizedMessage) {
        fight.observers.forEach { it.bossBar(leftBlueProgress, leftRedProgress, leftBlueText, leftRedText) }
        blueLeft.progress = leftBlueProgress
        blueLeft.text = leftBlueText
        redLeft.progress = leftRedProgress
        redLeft.text = leftRedText
    }

    private fun update() {
        val blue = fight.teams.blue
        val red = fight.teams.red

        var blueHearts = blue.currentHearts
        var redHearts = red.currentHearts
        if (blueHearts == 0.0 || redHearts == 0.0) {
            blueHearts = 0.5
            redHearts = 0.5
        }
        val totalHearts = blueHearts + redHearts

        bossBar(blueHearts / totalHearts, redHearts / totalHearts, barText(blue, red), barText(red, blue))
    }

    private fun players(team: FightTeam) = "${team.prefix}${team.alivePlayers}§8/§7${team.size}"

    private fun barText(left: FightTeam, right: FightTeam): LocalizedMessage {
        val timeLeft = fight.mainCountdown?.remaining ?: 0
        val time = "§7${timeLeft / 60}§8:§7${"%02d".format(timeLeft % 60)}"

        return when (fight.phase) {
            FightPhase.PRE_LEADER_SETUP -> LocalizedMessage("BAR_PRE_LEADER")
            FightPhase.PRE_SCHEM_SETUP -> LocalizedMessage("BAR_PRE_SCHEM", time, left.coloredName, right.coloredName)
            FightPhase.POST_SCHEM_SETUP -> LocalizedMessage("BAR_PREPARE", time, left.coloredName, right.coloredName, players(left), players(right))
            FightPhase.PRE_RUNNING -> LocalizedMessage("BAR_PRE_RUNNING", time, left.coloredName, right.coloredName, players(left), players(right))
            FightPhase.RUNNING -> {
                val leftDisplays = fight.winConditions.displays(left)
                val rightDisplays = fight.winConditions.displays(right)
                val params = mutableListOf<Any>(time, left.coloredName, right.coloredName, players(left), players(right))
                leftDisplays.zip(rightDisplays).forEach { (l, r) -> params += l; params += r }
                LocalizedMessage("BAR_RUNNING${leftDisplays.size}", *params.toTypedArray())
            }
            FightPhase.SPECTATE -> fight.winner?.let { LocalizedMessage("BAR_WIN", time, left.coloredName, right.coloredName, it.coloredName) }
                ?: LocalizedMessage("BAR_TIE", time, left.coloredName, right.coloredName)
        }
    }

    private fun sendBars() {
        bars.keys.removeIf { uuid -> (Bukkit.getPlayer(uuid) == null).also { offline -> if (offline) bars[uuid]?.removeAll() } }

        Bukkit.getOnlinePlayers().forEach { player ->
            val blueLeftView = looksBlueLeft(player)
            val state = if (blueLeftView) blueLeft else redLeft
            val team = if (blueLeftView) fight.teams.blue else fight.teams.red

            val bar = bars.getOrPut(player.uniqueId) {
                Bukkit.createBossBar(player.name, BarColor.WHITE, BarStyle.SOLID).also { it.addPlayer(player) }
            }
            val color = barColor(team.color)
            val text = state.text.render(fight.message, player)
            if (bar.color != color) bar.color = color
            if (bar.progress != state.progress) bar.progress = state.progress.coerceIn(0.0, 1.0)
            if (bar.title != text) bar.setTitle(text)
        }
    }

    /**
     * The player looks along the arena from the blue side, the blue team is on the left of the boss bar.
     */
    private fun looksBlueLeft(player: Player): Boolean {
        var angle = (player as CraftEntity).handle.yHeadRot.toDouble()
        if (fight.arena.blueNegativeZ) angle += 180
        angle = ((angle % 360) + 360) % 360
        return angle >= 345 || angle < 165
    }

    private fun barColor(color: ChatColor) = when (color) {
        ChatColor.DARK_BLUE, ChatColor.DARK_AQUA, ChatColor.BLUE, ChatColor.AQUA -> BarColor.BLUE
        ChatColor.GREEN, ChatColor.DARK_GREEN -> BarColor.GREEN
        ChatColor.DARK_RED, ChatColor.RED -> BarColor.RED
        ChatColor.DARK_PURPLE -> BarColor.PURPLE
        ChatColor.GOLD, ChatColor.YELLOW -> BarColor.YELLOW
        ChatColor.LIGHT_PURPLE -> BarColor.PINK
        else -> BarColor.WHITE
    }

    private fun watchTps() {
        val tps = TPSWatcher.getTPS()
        if (tps < 15.0) fight.message.broadcastActionbar("TPS_WARNING", tps)
    }
}
