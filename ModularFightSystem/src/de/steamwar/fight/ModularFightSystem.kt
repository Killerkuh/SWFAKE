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

package de.steamwar.fight

import de.steamwar.data.GameModeConfigUtils
import de.steamwar.fight.arena.Arena
import de.steamwar.fight.fight.EventFightSetup
import de.steamwar.fight.fight.Fight
import de.steamwar.gamecore.config.WorldConfig
import de.steamwar.gamecore.lifecycle.ServerLifecycle
import de.steamwar.message.Message
import de.steamwar.sql.GameModeConfig
import de.steamwar.sql.SQLWrapper
import org.bukkit.Bukkit
import org.bukkit.plugin.java.JavaPlugin
import java.io.File

/**
 * Runs a fight between two teams in the arena of the server.
 *
 * Other plugins change how the fight runs (checks, replays, recordings): in their onLoad they change the settings with
 * [configure] and get the fight with [onStart] once it exists.
 *
 * Server arguments:
 * - `-Dconfig`: the game mode config in the plugin folder, `config.yml` by default
 * - `-DfightID`: the event fight of the server
 * - `-DblueLeader`, `-DredLeader`: the only players that may lead the teams
 * - `-DarenaMap`: the arena reported to the lobby
 */
class ModularFightSystem : JavaPlugin() {

    companion object {
        lateinit var plugin: ModularFightSystem
            private set

        lateinit var message: Message
            private set

        lateinit var fight: Fight
            private set

        private val settings = FightSettings()
        private val startActions = mutableListOf<(Fight) -> Unit>()

        /**
         * Changes how the fight runs. Only possible before the fight starts, in the onLoad of a plugin.
         */
        fun configure(change: FightSettings.() -> Unit) {
            check(!::fight.isInitialized) { "The fight already started" }
            settings.change()
        }

        /**
         * Runs the action once the fight exists, before players join.
         */
        fun onStart(action: (Fight) -> Unit) {
            if (::fight.isInitialized) action(fight) else startActions += action
        }
    }

    init {
        plugin = this
    }

    /**
     * The game mode configs and kits of all servers, shared with the schematic types.
     */
    val configFolder: File
        get() = SQLWrapper.impl.schemTypesFolder

    override fun onEnable() {
        message = Message("de.steamwar.fight.ModularFightSystem", classLoader)
        ServerLifecycle.applyArenaMap()

        val config = GameModeConfig(
            File(configFolder, System.getProperty("config", "config.yml")),
            GameModeConfigUtils.ToMaterial,
            GameModeConfig.ToString,
            GameModeConfig.ToStaticWarGear,
            false,
        )
        val world = Bukkit.getWorlds().first()
        val worldConfig = WorldConfig.load("config.yml") ?: error("The world ${world.name} has no config.yml")
        val fightId = WorldConfig.intArgument("fightID")
        val event = if (fightId >= 1) EventFightSetup.load(fightId) else null

        fight = Fight(
            this,
            config,
            Arena(world, config, worldConfig),
            settings,
            event,
            WorldConfig.uuidArgument("blueLeader"),
            WorldConfig.uuidArgument("redLeader"),
        )
        startActions.forEach { it(fight) }
        startActions.clear()
        fight.start()
    }
}
