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

package de.steamwar.gamecore.countdown

import de.steamwar.gamecore.phase.PhaseFeature
import org.bukkit.Bukkit
import org.bukkit.plugin.Plugin
import org.bukkit.scheduler.BukkitTask

/**
 * Counts down once per second. The game shows the remaining time in [announce], which runs right after the start and on
 * every second, also on the last one. [onFinish] runs once the time is up.
 */
open class Countdown(
    private val plugin: Plugin,
    val duration: Int,
    private val onTick: (countdown: Countdown) -> Unit = {},
    private val onFinish: () -> Unit,
) : PhaseFeature {

    var remaining: Int = duration
        private set

    val elapsed: Int
        get() = duration - remaining

    private var task: BukkitTask? = null

    val running: Boolean
        get() = task != null

    fun start(seconds: Int = duration) {
        stop()
        remaining = seconds
        task = Bukkit.getScheduler().runTaskTimer(plugin, Runnable { count() }, 20, 20)
        started()
        show()
    }

    fun stop() {
        val task = task ?: return
        task.cancel()
        this.task = null
        stopped()
    }

    /**
     * Takes the seconds off the remaining time, the countdown finishes if no time is left.
     */
    fun skip(seconds: Int) {
        if (!running) return
        remaining = (remaining - seconds).coerceAtLeast(0)
        show()
    }

    override fun enable() = start()

    override fun disable() = stop()

    /**
     * Shows the remaining time, runs after the start and every second.
     */
    protected open fun announce() = onTick(this)

    protected open fun started() {
        // For subclasses
    }

    protected open fun stopped() {
        // For subclasses
    }

    private fun count() {
        remaining--
        show()
    }

    private fun show() {
        announce()
        if (remaining <= 0 && running) {
            stop()
            onFinish()
        }
    }

    companion object {
        private val minuteMarks = setOf(900, 600, 300, 180, 120)
        private val secondMarks = setOf(60, 30, 20, 15, 10, 5, 4, 3, 2, 1)

        /**
         * How the remaining time is announced at the usual marks: in minutes, seconds or not at all.
         */
        fun announcement(remaining: Int): Announcement? = when (remaining) {
            in minuteMarks -> Announcement.MINUTES
            1 -> Announcement.SECOND
            in secondMarks -> Announcement.SECONDS
            else -> null
        }
    }

    enum class Announcement(val divisor: Int) {
        MINUTES(60),
        SECONDS(1),
        SECOND(1);
    }
}
