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

package de.steamwar.velocitycore.commands;

import de.steamwar.sql.Fight;
import de.steamwar.sql.GameModeConfig;
import de.steamwar.sql.SteamwarUser;

import java.time.Instant;
import java.util.List;

public record ReplayFilter(SteamwarUser player, GameModeConfig<String, String> mode, Instant since, Instant until) {

    public static final ReplayFilter NONE = new ReplayFilter(null, null, null, null);

    public ReplayFilter withPlayer(SteamwarUser player) {
        return new ReplayFilter(player, mode, since, until);
    }

    public ReplayFilter withMode(GameModeConfig<String, String> mode) {
        return new ReplayFilter(player, mode, since, until);
    }

    public ReplayFilter withSince(Instant since) {
        return new ReplayFilter(player, mode, since, until);
    }

    public ReplayFilter withUntil(Instant until) {
        return new ReplayFilter(player, mode, since, until);
    }

    public List<Fight> getPage(int page, int pageSize) {
        return Fight.getPage(page, pageSize, player != null ? player.getId() : null, mode != null ? mode.Schematic.Type.toDB() : null, since, until);
    }
}
