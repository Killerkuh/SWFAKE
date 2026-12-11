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

package de.steamwar.gamecore.config

import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.World
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.configuration.file.YamlConfiguration
import java.io.File
import java.util.UUID

/**
 * Configuration that comes with the world of a game, and the arguments the server was started with.
 */
object WorldConfig {

    /**
     * The file in the world folder. Since 26.1 the world folder is the dimension folder inside of the world, the
     * configs are in the world itself.
     */
    fun file(name: String) = File(Bukkit.getServer().levelDirectory.toFile(), name)

    fun load(name: String): YamlConfiguration? = file(name).takeIf { it.exists() }?.let { YamlConfiguration.loadConfiguration(it) }

    fun intArgument(name: String, default: Int = 0): Int = System.getProperty(name)?.toInt() ?: default

    fun uuidArgument(name: String): UUID? = System.getProperty(name)?.let(UUID::fromString)
}

/**
 * Reads a location with the keys x, y, z, yaw and pitch.
 */
fun ConfigurationSection.location(path: String, world: World): Location? {
    val section = getConfigurationSection(path) ?: return null
    return Location(
        world,
        section.getDouble("x"), section.getDouble("y"), section.getDouble("z"),
        section.getDouble("yaw").toFloat(), section.getDouble("pitch").toFloat(),
    )
}
