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

package de.steamwar.fightsystem.ai;

import de.steamwar.fightsystem.fight.Fight;
import de.steamwar.fightsystem.fight.FightTeam;
import de.steamwar.fightsystem.utils.Region;
import lombok.AllArgsConstructor;
import lombok.Getter;
import org.bukkit.util.NumberConversions;

@Getter
@AllArgsConstructor
public class LocalCoordinate {
    private double x;
    private double y;
    private double z;

    public int getBlockX() {
        return NumberConversions.floor(x);
    }

    public int getBlockY() {
        return NumberConversions.floor(y);
    }

    public int getBlockZ() {
        return NumberConversions.floor(z);
    }

    public double distanceSquared(LocalCoordinate coordinate) {
        return NumberConversions.square(x - coordinate.x) + NumberConversions.square(y - coordinate.y) + NumberConversions.square(z - coordinate.z);
    }

    public WorldCoordinate toWorld(FightTeam team) {
        // TODO: Fix the of by one blue/red
        // Team Red is not correct!
        // NightTown is team blue unrotated!
        Region extend = team.getExtendRegion();
        if(Fight.getUnrotated() == team) {
            return new WorldCoordinate(
                    x + extend.getMinX(),
                    y + team.getSchemRegion().getMinY(),
                    z + extend.getMinZ()
            );
        } else {
            return new WorldCoordinate(
                    extend.getMaxX() - x - 1,
                    y + team.getSchemRegion().getMinY(),
                    extend.getMaxZ() - z - 1
            );
        }
    }

    public LocalCoordinate add(LocalCoordinate localCoordinate) {
        this.x += localCoordinate.x;
        this.y += localCoordinate.y;
        this.z += localCoordinate.z;
        return this;
    }

    public LocalCoordinate add(double x, double y, double z) {
        this.x += x;
        this.y += y;
        this.z += z;
        return this;
    }

    @Override
    public String toString() {
        return "Local{" + x + "," + y + "," + z + "}";
    }
}
