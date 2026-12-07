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

package de.steamwar.sql

import java.io.File

const val WEBSITE_SERVER_NAME = "WebsiteApi"

class SQLWrapperImpl : SQLWrapper<String> {
    override fun getSchemTypesFolder(): File {
        return File("/configs/GameModes")
    }

    override fun loadGameModeConfig(file: File?): GameModeConfig<String, String> {
        return GameModeConfig(file, GameModeConfig.ToString, GameModeConfig.ToString, GameModeConfig.ToStaticWarGear, true)
    }

    override fun errorEnvironment() =
        ErrorEnvironment(ErrorSource.WEBSITE, WEBSITE_SERVER_NAME, null, null, null, emptyMap())
}