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

package de.steamwar.bausystem.features.simulator.storage;

import de.steamwar.bausystem.config.legacy.YapionReader;
import de.steamwar.bausystem.features.simulator.data.Simulator;
import de.steamwar.bausystem.features.simulator.data.SimulatorGroup;
import de.steamwar.bausystem.features.simulator.data.tnt.TNTElement;
import de.steamwar.bausystem.features.simulator.data.tnt.TNTPhase;
import de.steamwar.result.Result;
import org.bukkit.Material;
import org.bukkit.util.Vector;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static de.steamwar.bausystem.config.legacy.YapionReader.*;

/**
 * Loads the legacy .simulator files stored as YAPION, they are deleted after loading
 * and saved in the current format by the {@link SimulatorSaver}.
 */
@Deprecated
public class SimulatorFormatSimulatorLoader implements SimulatorLoader {

    @Override
    public Optional<List<Simulator>> load(File file) {
        if (!file.getName().endsWith(".simulator")) {
            return Optional.empty();
        }

        if (!(Result.<Map<String, Object>, Exception>catching(IllegalArgumentException.class, IOException.class, () -> YapionReader.parse(Files.readString(file.toPath(), StandardCharsets.UTF_8))) instanceof Result.Ok(var yapionObject))) {
            return Optional.empty();
        }

        String name = file.getName().substring(0, file.getName().length() - ".simulator".length());

        Simulator simulator = new Simulator(name);
        simulator.setMaterial(Material.valueOf(getString(yapionObject, "material", "BARREL")));

        for (Map<?, ?> element : getObjects(yapionObject, "tntElements")) {
            if (element.containsKey("elements")) {
                simulator.add(loadGroup(element));
            } else {
                simulator.add(loadElement(element));
            }
        }

        file.delete();
        return Optional.of(Collections.singletonList(simulator));
    }

    private SimulatorGroup loadGroup(Map<?, ?> element) {
        double x = getDouble(element, "x", 0);
        double y = getDouble(element, "y", 0);
        double z = getDouble(element, "z", 0);
        int tickOffset = getInt(element, "tickOffset", 0);

        SimulatorGroup simulatorGroup = new SimulatorGroup();
        simulatorGroup.setDisabled(getBoolean(element, "disabled", false));

        for (Map<?, ?> e : getObjects(element, "elements")) {
            simulatorGroup.add(loadElement(e, x, y, z, tickOffset));
        }

        return simulatorGroup;
    }

    private TNTElement loadElement(Map<?, ?> element, double dx, double dy, double dz, int dTickOffset) {
        TNTElement tntElement = new TNTElement(new Vector(requireDouble(element, "x") + dx, requireDouble(element, "y") + dy, requireDouble(element, "z") + dz));
        tntElement.setDisabled(getBoolean(element, "disabled", false));
        tntElement.setMaterial(Material.valueOf(getString(element, "material", "TNT")));

        TNTPhase tntPhase = loadPhase(element);
        tntPhase.setTickOffset(tntPhase.getTickOffset() + dTickOffset);
        tntElement.add(tntPhase);

        return tntElement;
    }

    private SimulatorGroup loadElement(Map<?, ?> element) {
        SimulatorGroup simulatorGroup = new SimulatorGroup();

        TNTElement tntElement = new TNTElement(new Vector(requireDouble(element, "x"), requireDouble(element, "y"), requireDouble(element, "z")));
        tntElement.setDisabled(getBoolean(element, "disabled", false));
        tntElement.setMaterial(Material.valueOf(getString(element, "material", "TNT")));
        simulatorGroup.add(tntElement);

        tntElement.add(loadPhase(element));

        return simulatorGroup;
    }

    private TNTPhase loadPhase(Map<?, ?> element) {
        TNTPhase tntPhase = new TNTPhase();
        tntPhase.setLifetime(getInt(element, "fuseTicks", 80));
        tntPhase.setCount(getInt(element, "count", 1));
        tntPhase.setTickOffset(getInt(element, "tickOffset", 0));
        tntPhase.setXJump(getBoolean(element, "xVelocity", false));
        tntPhase.setYJump(getBoolean(element, "yVelocity", false));
        tntPhase.setZJump(getBoolean(element, "zVelocity", false));
        switch (getString(element, "order", "REPEATER")) {
            case "REPEATER":
                tntPhase.setOrder(0);
                break;
            case "OBSERVER":
                tntPhase.setOrder(1);
                break;
            case "COMPARATOR":
                tntPhase.setOrder(2);
                break;
        }
        return tntPhase;
    }

    private double requireDouble(Map<?, ?> element, String key) {
        return ((Number) element.get(key)).doubleValue();
    }
}
