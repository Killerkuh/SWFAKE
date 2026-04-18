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

package de.steamwar.fightsystem.ai.schematic;

import de.steamwar.fightsystem.ai.LocalCoordinate;
import lombok.Getter;

import java.util.HashSet;
import java.util.Set;

@Getter
public class Bridge {

    private final Set<LocalCoordinate> shieldActivators = new HashSet<>();
    private LocalCoordinate automaticActivator = null;
    private int automaticActivatorTime = 0;

    public Bridge addShieldActivator(LocalCoordinate shieldActivator) {
        this.shieldActivators.add(shieldActivator);
        return this;
    }

    public Bridge addAutomaticActivator(LocalCoordinate automaticActivator, int automaticActivatorTime) {
        this.automaticActivator = automaticActivator;
        this.automaticActivatorTime = automaticActivatorTime;
        return this;
    }
}
