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

package de.steamwar.core

import de.chaoscaot.assayer.PaperSpec
import de.chaoscaot.assayer.shouldBe
import de.chaoscaot.assayer.shouldContain
import de.steamwar.test.TestDatabase

class SpigotCoreSpec : PaperSpec({
    beforeAll { TestDatabase.install() }

    test("SpigotCore and KotlinCore enable") {
        plugin("KotlinCore").isEnabled shouldBe true
        plugin("SpigotCore").isEnabled shouldBe true
    }

    test("Core reads the 26.x version") {
        Core.getVersion() shouldBe 26
    }

    test("the mixin agent added the world key to ServerPlayer") {
        WorldIdentifier.set("test")
        Class.forName("net.minecraft.server.level.ServerPlayer").getField("steamwar\$worldKey").get(null).toString() shouldContain "steamwar:test"
    }

    test("a player joins") {
        val player = player()
        player.isOnline shouldBe true
    }
})
