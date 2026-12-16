/*
 *   This file is a part of the SteamWar software.
 *
 *   Copyright (C) 2026 SteamWar.de-Serverteam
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
package de.steamwar.realtime

import de.chaoscaot.assayer.PaperSpec
import de.chaoscaot.assayer.shouldBe
import org.bukkit.Bukkit
import org.bukkit.World
import java.time.LocalTime
import kotlin.math.abs
import kotlin.math.min

class RealtimeSpec : PaperSpec({
    // The minecraft time of the wall clock: a day has 24000 ticks and starts at 6 o'clock
    fun wallClockTime(): Long {
        val now = LocalTime.now()
        val time = now.hour * 1000L + (now.minute * 16.66666666666667).toLong() + (now.second * 0.1666666666666667).toLong() - 6000
        return Math.floorMod(time, 24000L)
    }

    fun distance(a: Long, b: Long): Long {
        val d = abs(a - b)
        return min(d, 24000 - d)
    }

    test("RealTime enables") {
        plugin("RealTime").isEnabled shouldBe true
    }

    test("the overworld follows the wall clock") {
        val overworld = Bukkit.getWorlds().first { it.environment == World.Environment.NORMAL }
        // The time is set every 30 seconds and the daylight cycle moves on in between
        (distance(overworld.time, wallClockTime()) <= 700) shouldBe true
    }

    test("the nether has no world clock to set") {
        val nether = Bukkit.getWorlds().firstOrNull { it.environment == World.Environment.NETHER }
        (nether != null) shouldBe true
        nether!!.defaultClock shouldBe null
        plugin("RealTime").isEnabled shouldBe true
    }
})
