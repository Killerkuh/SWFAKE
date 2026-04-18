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
import org.bukkit.util.Consumer;

import java.util.ArrayList;
import java.util.List;

@Getter
public class WarMachine {

    private int schematicId = 0;
    private Bridge bridge = new Bridge();
    private List<Cannon> cannons = new ArrayList<>();
    private List<LocalCoordinate> tntChests = new ArrayList<>();

    public WarMachine setSchematicId(int schematicId) {
        this.schematicId = schematicId;
        return this;
    }

    public WarMachine editBridge(Consumer<Bridge> initializer) {
        initializer.accept(bridge);
        return this;
    }

    public WarMachine addCannon(Consumer<Cannon> initializer) {
        Cannon cannon = new Cannon();
        initializer.accept(cannon);
        cannons.add(cannon);
        return this;
    }

    public WarMachine addTnTChest(LocalCoordinate chest) {
        tntChests.add(chest);
        return this;
    }

    public WarMachine finish(List<WarMachine> list) {
        list.add(this);
        return this;
    }
}
