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

package de.steamwar.gamecore.phase

import org.bukkit.Bukkit
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.plugin.Plugin
import org.bukkit.scheduler.BukkitTask

/**
 * Something a game only runs in some of its phases: a listener, a timer, a countdown.
 */
interface PhaseFeature {

    fun enable()

    fun disable()
}

/**
 * The phases of a game and the features bound to them. Switching the phase disables the features of the old phase
 * that are not part of the new one, then enables the features of the new phase. Features bound later are enabled
 * right away if the game is in one of their phases.
 *
 * A switch requested while a switch is running (a countdown ending in the enable of another feature) runs after it.
 */
class PhaseMachine<P : Enum<P>>(val plugin: Plugin, initial: P) {

    var current: P = initial
        private set

    private val bindings = mutableListOf<Binding>()
    private val changeListeners = mutableListOf<(old: P, new: P) -> Unit>()
    private var switching = false
    private var pending: P? = null

    fun switchTo(phase: P) {
        if (switching) {
            pending = phase
            return
        }

        switching = true
        try {
            var next: P? = phase
            while (next != null && next != current) {
                pending = null
                apply(next)
                next = pending
            }
        } finally {
            switching = false
        }
    }

    private fun apply(phase: P) {
        val old = current
        current = phase
        bindings.asReversed().filter { it.active && phase !in it.phases }.forEach { it.deactivate() }
        bindings.toList().filter { !it.active && phase in it.phases }.forEach { it.activate() }
        changeListeners.toList().forEach { it(old, phase) }
    }

    fun isIn(phases: Set<P>) = current in phases

    /**
     * Binds the feature to the phases, it runs whenever the game is in one of them.
     */
    fun <F : PhaseFeature> bind(phases: Set<P>, feature: F): F {
        val binding = Binding(phases, feature)
        bindings += binding
        if (current in phases) binding.activate()
        return feature
    }

    fun unbind(feature: PhaseFeature) {
        bindings.filter { it.feature == feature }.forEach {
            if (it.active) it.deactivate()
            bindings -= it
        }
    }

    fun listener(phases: Set<P>, listener: Listener): Listener {
        bind(phases, ListenerFeature(plugin, listener))
        return listener
    }

    fun task(phases: Set<P>, delay: Long, period: Long, action: () -> Unit) {
        bind(phases, TaskFeature(plugin, delay, period, action))
    }

    /**
     * Runs the action whenever the game enters one of the phases from a phase outside of them. Being in one of the
     * phases when binding is no entering.
     */
    fun onEnter(phases: Set<P>, action: () -> Unit) {
        val alreadyIn = current in phases
        bind(phases, object : PhaseFeature {
            private var skip = alreadyIn

            override fun enable() {
                if (skip) skip = false else action()
            }

            override fun disable() {
                // Runs once on entering
            }
        })
    }

    /**
     * Runs the action whenever the game leaves the phases for a phase outside of them.
     */
    fun onLeave(phases: Set<P>, action: () -> Unit) {
        bind(phases, object : PhaseFeature {
            override fun enable() {
                // Runs once on leaving
            }

            override fun disable() = action()
        })
    }

    fun onChange(listener: (old: P, new: P) -> Unit) {
        changeListeners += listener
    }

    private inner class Binding(val phases: Set<P>, val feature: PhaseFeature) {
        var active = false

        fun activate() {
            active = true
            feature.enable()
        }

        fun deactivate() {
            active = false
            feature.disable()
        }
    }
}

class ListenerFeature(private val plugin: Plugin, private val listener: Listener) : PhaseFeature {

    override fun enable() {
        Bukkit.getPluginManager().registerEvents(listener, plugin)
    }

    override fun disable() {
        HandlerList.unregisterAll(listener)
    }
}

class TaskFeature(private val plugin: Plugin, private val delay: Long, private val period: Long, private val action: () -> Unit) : PhaseFeature {

    private var task: BukkitTask? = null

    override fun enable() {
        task = Bukkit.getScheduler().runTaskTimer(plugin, Runnable { action() }, delay, period)
    }

    override fun disable() {
        task?.cancel()
        task = null
    }
}

/**
 * Phase sets of an enum, for the phase bindings.
 */
inline fun <reified P : Enum<P>> phases(vararg phases: P): Set<P> = java.util.EnumSet.noneOf(P::class.java).apply { addAll(phases) }

inline fun <reified P : Enum<P>> allPhases(): Set<P> = java.util.EnumSet.allOf(P::class.java)

inline fun <reified P : Enum<P>> allPhasesExcept(vararg phases: P): Set<P> = java.util.EnumSet.complementOf(java.util.EnumSet.noneOf(P::class.java).apply { addAll(phases) })
