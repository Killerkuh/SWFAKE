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
import org.bukkit.command.CommandSender

/**
 * A message key with its parameters, translated for each player when it is shown. Parameters may be localized messages
 * themselves.
 */
class LocalizedMessage(val key: String, vararg val params: Any) {

    fun render(message: Message, sender: CommandSender?): String =
        message.parse(key, sender, *params.map { if (it is LocalizedMessage) it.render(message, sender) else it }.toTypedArray())

    override fun toString() = "$key${params.contentToString()}"
}
