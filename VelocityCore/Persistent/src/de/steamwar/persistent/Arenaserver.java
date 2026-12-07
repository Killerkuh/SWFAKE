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

package de.steamwar.persistent;

import lombok.Getter;

@Getter
public class Arenaserver extends Subserver {

    private final String mode;
    private final String map;
    private final boolean allowMerge;

    public Arenaserver(String serverName, String mode, String map, boolean allowMerge, int port, Process process, boolean checkpoint, Runnable shutdownCallback) {
        super(serverName, port, process, checkpoint, shutdownCallback, null);
        this.mode = mode;
        this.map = map;
        this.allowMerge = allowMerge;
    }
}
