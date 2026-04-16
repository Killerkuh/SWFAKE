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

package de.steamwar.fightsystem.ai.schematic.impl;

import de.steamwar.fightsystem.ai.schematic.WarMachine;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public class MiniWarGear20 {

    private static final Random RANDOM = new Random();
    private static final List<WarMachine> MiniWarGear20 = new ArrayList<>();

    public static WarMachine select() {
        return MiniWarGear20.get(RANDOM.nextInt(MiniWarGear20.size()));
    }

    public static final WarMachine DPR_PV1_Reaper = new WarMachine()
            .setSchematicId(135745)
            .editBridge(bridge -> {
                bridge.addShieldActivator(new Vector(23, 16, 19));
                bridge.addShieldActivator(new Vector(32, 4, 13));
                bridge.addShieldActivator(new Vector(20, 4, 13));
            })
            .addCannon(cannon -> {
                cannon.addTnt(new Vector(30, 2, 22));
                cannon.addTnt(new Vector(30, 2, 23));
                cannon.addTnt(new Vector(30, 2, 24));
                cannon.addTnt(new Vector(31, 2, 23));
                cannon.addTnt(new Vector(31, 2, 24));
                cannon.addTnt(new Vector(30, 3, 25));
                cannon.addTnt(new Vector(31, 3, 25));
                cannon.addTnt(new Vector(30, 3, 26));
                cannon.addTnt(new Vector(31, 3, 26));
                cannon.addTnt(new Vector(30, 4, 25));
                cannon.addTnt(new Vector(31, 4, 25));
                cannon.addTnt(new Vector(30, 4, 26));
                cannon.addTnt(new Vector(31, 4, 26));
                cannon.addTrigger(new Vector(31, 4, 20));
                cannon.addTrigger(new Vector(32, 4, 19));
                cannon.addTrigger(new Vector(32, 4, 21));
            })
            .finish(MiniWarGear20);
}
