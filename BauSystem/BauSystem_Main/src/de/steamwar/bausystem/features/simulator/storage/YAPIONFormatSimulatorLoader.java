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
import de.steamwar.sql.SteamwarUser;
import org.bukkit.Material;
import org.bukkit.util.Vector;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static de.steamwar.bausystem.config.legacy.YapionReader.*;

/**
 * Loads the legacy per player .yapion files containing multiple simulators, they are
 * deleted after loading and saved in the current format by the {@link SimulatorSaver}.
 */
@Deprecated
public class YAPIONFormatSimulatorLoader implements SimulatorLoader {

    @Override
    public Optional<List<Simulator>> load(File file) {
        if (!file.getName().endsWith(".yapion")) {
            return Optional.empty();
        }

        if (!(Result.<Map<String, Object>, Exception>catching(IllegalArgumentException.class, IOException.class, () -> YapionReader.parse(Files.readString(file.toPath(), StandardCharsets.UTF_8))) instanceof Result.Ok(var yapionObject))) {
            return Optional.empty();
        }

        String name = file.getName().substring(0, file.getName().length() - 7);
        SteamwarUser steamwarUser = SteamwarUser.byId(Integer.parseInt(name));

        List<Simulator> simulators = new ArrayList<>();
        for (String s : yapionObject.keySet()) {
            String newName = steamwarUser.getUserName() + (s.isEmpty() ? "" : "_" + s);
            List<Map<?, ?>> content = getObjects(yapionObject, s);
            if (content.isEmpty()) continue;
            Simulator simulator = new Simulator(newName);
            for (Map<?, ?> element : content) {
                SimulatorGroup simulatorGroup = new SimulatorGroup();
                simulator.add(simulatorGroup);

                TNTElement tntElement = new TNTElement(new Vector(requireDouble(element, "positionX"), requireDouble(element, "positionY"), requireDouble(element, "positionZ")));
                tntElement.setDisabled(getBoolean(element, "disabled", false)); // IDK if this existed back then?
                tntElement.setMaterial(Material.valueOf(getString(element, "material", "TNT")));
                simulatorGroup.add(tntElement);

                TNTPhase tntPhase = new TNTPhase();
                tntPhase.setLifetime(getInt(element, "fuseTicks", 80));
                tntPhase.setCount(getInt(element, "count", 1));
                tntPhase.setTickOffset(getInt(element, "tickOffset", 0));
                tntPhase.setXJump(getBoolean(element, "xVelocity", false));
                tntPhase.setYJump(getBoolean(element, "yVelocity", false));
                tntPhase.setZJump(getBoolean(element, "zVelocity", false));
                tntPhase.setOrder(getBoolean(element, "comparator", false) ? 2 : 0);
                tntElement.add(tntPhase);
            }
            simulators.add(simulator);
        }

        file.delete();
        return Optional.of(simulators);
    }

    private double requireDouble(Map<?, ?> element, String key) {
        return ((Number) element.get(key)).doubleValue();
    }
}
