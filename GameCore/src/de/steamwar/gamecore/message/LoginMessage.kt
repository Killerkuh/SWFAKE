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

package de.steamwar.gamecore.message

import de.steamwar.message.Message
import de.steamwar.sql.SteamwarUser
import org.bukkit.Bukkit
import org.bukkit.entity.Player

/**
 * Parses a message for a player that logs in. Players that are no SteamWar users yet have no language, they get the
 * default one.
 */
fun Message.parseForLogin(key: String, player: Player, vararg params: Any): String =
    parse(key, if (SteamwarUser.get(player.uniqueId) != null) player else Bukkit.getConsoleSender(), *params)
