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

import de.steamwar.fightsystem.ai.LocalCoordinate;
import de.steamwar.fightsystem.ai.schematic.WarMachine;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public class MiniWarGear20 {

    private static final Random RANDOM = new Random();
    private static final List<WarMachine> MiniWarGear20 = new ArrayList<>();

    public static WarMachine select() {
        return MiniWarGear20.get(RANDOM.nextInt(MiniWarGear20.size()));
    }

    public static WarMachine select(int schematicId) {
        return MiniWarGear20.stream()
                .filter(warMachine -> warMachine.getSchematicId() == schematicId)
                .findFirst()
                .orElse(null);
    }

    public static final WarMachine DPR_PV1_Reaper = new WarMachine()
            .setSchematicId(135745)
            .editBridge(bridge -> {
                bridge.addShieldActivator(new LocalCoordinate(22, 15, 18));
                bridge.addShieldActivator(new LocalCoordinate(31, 3, 12));
                bridge.addShieldActivator(new LocalCoordinate(19, 3, 12));
            })
            .addCannon(cannon -> {
                cannon.addTnt(new LocalCoordinate(29, 1, 21));
                cannon.addTnt(new LocalCoordinate(29, 1, 22));
                cannon.addTnt(new LocalCoordinate(29, 1, 23));
                cannon.addTnt(new LocalCoordinate(30, 1, 22));
                cannon.addTnt(new LocalCoordinate(30, 1, 23));
                cannon.addTnt(new LocalCoordinate(29, 2, 24));
                cannon.addTnt(new LocalCoordinate(30, 2, 24));
                cannon.addTnt(new LocalCoordinate(29, 2, 25));
                cannon.addTnt(new LocalCoordinate(30, 2, 25));
                cannon.addTnt(new LocalCoordinate(29, 3, 24));
                cannon.addTnt(new LocalCoordinate(30, 3, 24));
                cannon.addTnt(new LocalCoordinate(29, 3, 25));
                cannon.addTnt(new LocalCoordinate(30, 3, 25));
                cannon.addTrigger(new LocalCoordinate(30, 3, 19));
                cannon.addTrigger(new LocalCoordinate(31, 3, 18));
                cannon.addTrigger(new LocalCoordinate(31, 3, 20));
            })
            .finish(MiniWarGear20);
}
