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

package de.steamwar.fightsystem

import de.chaoscaot.assayer.PaperSpec
import de.chaoscaot.assayer.shouldBe
import org.bukkit.event.player.PlayerQuitEvent

class FightSystemSpec : PaperSpec({
    // FightSystem stops when the last player leaves, the specs need the server after their players left
    beforeAll { PlayerQuitEvent.getHandlerList().unregister(plugin("FightSystem")) }

    test("FightSystem enables") {
        plugin("FightSystem").isEnabled shouldBe true
    }

    test("a player joins") {
        val player = player()
        player.isOnline shouldBe true
    }
})
