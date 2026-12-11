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

package de.steamwar.fight.countdown

import de.steamwar.fight.fight.Fight
import de.steamwar.gamecore.countdown.Countdown
import de.steamwar.gamecore.message.LocalizedMessage
import net.md_5.bungee.api.ChatMessageType
import org.bukkit.Bukkit
import org.bukkit.Sound
import org.bukkit.entity.Player

/**
 * A countdown of the fight, announced in the action bar of its audience.
 *
 * @param appendix what happens when the time is up, shown after the time
 * @param showLevel the remaining seconds are also shown as the level of the players
 * @param audience who sees the countdown, everyone if null. Countdowns for everyone are recorded.
 * @param mainCountdown the countdown is the one shown in the boss bar and reported to the lobby while it runs
 */
class FightCountdown(
    private val fight: Fight,
    duration: Int,
    private val appendix: LocalizedMessage,
    private val sound: Sound?,
    private val showLevel: Boolean = false,
    private val audience: (() -> Collection<Player>)? = null,
    private val mainCountdown: Boolean = true,
    onFinish: () -> Unit,
) : Countdown(fight.plugin, duration, onTick = {}, onFinish = onFinish) {

    private val players: Collection<Player>
        get() = audience?.invoke() ?: Bukkit.getOnlinePlayers()

    override fun started() {
        fight.countdowns += this
        if (mainCountdown) fight.mainCountdown = this
    }

    override fun stopped() {
        fight.countdowns -= this
        if (fight.mainCountdown == this) fight.mainCountdown = null
    }

    override fun announce() {
        if (showLevel) players.forEach { it.level = remaining }

        if (remaining == 0) {
            sound?.let { playSound(it, 2.0f) }
            return
        }

        val announcement = Countdown.announcement(remaining) ?: return
        if (sound != null && announcement.divisor == 1) playSound(sound, 1.0f)

        val key = "COUNTDOWN_${announcement.name}"
        val displayTime = remaining / announcement.divisor
        if (audience == null) fight.observers.forEach { it.countdown(key, displayTime, appendix) }
        players.forEach { fight.message.sendPrefixless(key, it, ChatMessageType.ACTION_BAR, displayTime, appendix.render(fight.message, it)) }
    }

    private fun playSound(sound: Sound, pitch: Float) {
        if (audience == null) {
            fight.playSound(sound, 100.0f, pitch)
        } else {
            players.forEach { it.playSound(it.location, sound, 100.0f, pitch) }
        }
    }
}
