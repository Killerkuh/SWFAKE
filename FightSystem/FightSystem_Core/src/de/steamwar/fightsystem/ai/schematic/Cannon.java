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

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Getter
public class Cannon {

    private final List<LocalCoordinate> tntPositions = new ArrayList<>();
    private final Set<LocalCoordinate> triggerPositions = new HashSet<>();

    public Cannon addTnt(LocalCoordinate tnt) {
        tntPositions.add(tnt);
        return this;
    }

    public Cannon addTrigger(LocalCoordinate trigger) {
        triggerPositions.add(trigger);
        return this;
    }
}
