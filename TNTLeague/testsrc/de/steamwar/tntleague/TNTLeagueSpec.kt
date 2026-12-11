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
package de.steamwar.tntleague

import de.chaoscaot.assayer.*
import de.steamwar.gamecore.lifecycle.ServerLifecycle
import de.steamwar.tntleague.config.TNTLeagueConfig
import de.steamwar.tntleague.config.TNTLeagueWorldConfig
import de.steamwar.tntleague.game.TNTLeagueGame
import org.bukkit.ChatColor
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.entity.Item
import org.bukkit.entity.Player
import org.bukkit.event.HandlerList
import org.bukkit.event.player.PlayerQuitEvent
import kotlin.time.Duration.Companion.seconds

class TNTLeagueSpec : PaperSpec({
    // The language of the messages depends on the locale of the server
    fun message(player: Player, key: String, vararg params: Any) =
        ChatColor.stripColor(de.steamwar.tntleague.message.parse(key, player, *params))!!

    beforeAll {
        // TNTLeague stops the server when the last player leaves, the specs need it after their players left
        val tntLeague = plugin("TNTLeague")
        PlayerQuitEvent.getHandlerList().registeredListeners
            .filter { it.plugin == tntLeague && it.listener is ServerLifecycle.ShutdownWhenEmpty }
            .also { it.size shouldBe 1 }
            .forEach { HandlerList.unregisterAll(it.listener) }
    }

    test("TNTLeague enables") {
        plugin("TNTLeague").isEnabled shouldBe true
    }

    test("the first two players lead the two teams") {
        val blue = player()
        val red = player()
        eventually {
            TNTLeagueGame.blueTeam.leaderPlayer shouldBe blue
            TNTLeagueGame.redTeam.leaderPlayer shouldBe red
        }
        for (leader in listOf(blue, red)) {
            leader.gameMode shouldBe GameMode.ADVENTURE
            leader.inventory.getItem(4)?.type shouldBe Material.RED_DYE
        }
        blue.location.distance(TNTLeagueWorldConfig.blueTeam.spawnLocation) shouldBe 0.0
    }

    test("a third player stays a spectator in the lobby") {
        player()
        player()
        val spectator = player()
        eventually {
            spectator.gameMode shouldBe GameMode.SPECTATOR
            TNTLeagueGame.getTeam(spectator) shouldBe null
        }
    }

    test("a leaving leader hands the team to the next free player") {
        val blue = player()
        player()
        val waiting = player()
        eventually { TNTLeagueGame.blueTeam.leaderPlayer shouldBe blue }

        blue.quit()
        eventually {
            TNTLeagueGame.blueTeam.leaderPlayer shouldBe waiting
            waiting.gameMode shouldBe GameMode.ADVENTURE
        }
    }

    test("a captain leaving during the start countdown stops it and the new captain readies again") {
        val blue = player()
        val red = player()
        eventually { TNTLeagueGame.redTeam.leaderPlayer shouldBe red }
        blue.command("ready")
        red.command("ready")
        eventually { TNTLeagueGame.state shouldBe TNTLeagueGame.GameState.STARTING }

        blue.quit()
        eventually {
            TNTLeagueGame.state shouldBe TNTLeagueGame.GameState.LOBBY
            TNTLeagueGame.blueTeam.isReady shouldBe false
        }
        val next = player()
        eventually { TNTLeagueGame.blueTeam.leaderPlayer shouldBe next }
        next.inventory.getItem(4)?.type shouldBe Material.RED_DYE
        red.inventory.getItem(4)?.type shouldBe Material.LIME_DYE
        TNTLeagueGame.state shouldBe TNTLeagueGame.GameState.LOBBY
    }

    // A finished round stops the server after 10 seconds and TNTLeague has no way back into the lobby, so this test is last
    test("a round starts when both leaders are ready and ends when a team leaves") {
        val blue = player()
        val red = player()
        eventually { TNTLeagueGame.redTeam.leaderPlayer shouldBe red }

        blue.command("ready")
        eventually { TNTLeagueGame.blueTeam.isReady shouldBe true }
        red.command("ready")
        eventually { TNTLeagueGame.state shouldBe TNTLeagueGame.GameState.STARTING }
        val startDelay = TNTLeagueConfig.config.startDelay
        eventually {
            blue.messages() shouldContainMessage message(blue, "GAME_STARTING", startDelay.toString())
            // The level shows the remaining seconds of the countdown
            (blue.level in 1 until startDelay) shouldBe true
        }

        awaitCondition(timeout = 20.seconds, message = "the start countdown ends") {
            TNTLeagueGame.state == TNTLeagueGame.GameState.RUNNING
        }
        eventually {
            blue.gameMode shouldBe GameMode.SURVIVAL
            red.gameMode shouldBe GameMode.SURVIVAL
            blue.messages() shouldContainMessage message(blue, "GAME_STARTED")
            blue.level shouldBe 0
        }
        eventually { (TNTLeagueGame.gameTimeRemaining < TNTLeagueConfig.config.gameTime) shouldBe true }
        // The coin spawner drops raw gold at the item spawns of both teams
        eventually {
            for (team in listOf(TNTLeagueWorldConfig.blueTeam, TNTLeagueWorldConfig.redTeam)) {
                val coins = team.itemSpawn.world.getNearbyEntitiesByType(Item::class.java, team.itemSpawn, 3.0)
                (coins.any { it.itemStack.type == Material.RAW_GOLD || it.itemStack.type == Material.GOLD_INGOT }) shouldBe true
            }
        }

        red.quit()
        eventually {
            TNTLeagueGame.state shouldBe TNTLeagueGame.GameState.END
            blue.gameMode shouldBe GameMode.SPECTATOR
            blue.messages() shouldContainMessage message(blue, "TEAM_WIN", TNTLeagueGame.blueTeam.localizedName)
        }
        // The shutdown is announced from one second after the end on
        eventually(5.seconds) { blue.messages() shouldContainMessage message(blue, "SHUTDOWN", 10) }
    }
})
