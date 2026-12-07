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

import com.google.gson.JsonParseException;
import de.steamwar.bausystem.features.simulator.data.Simulator;
import de.steamwar.bausystem.features.simulator.data.SimulatorElement;
import de.steamwar.bausystem.features.simulator.data.SimulatorGroup;
import de.steamwar.bausystem.features.simulator.data.SimulatorPhase;
import de.steamwar.bausystem.features.simulator.data.observer.ObserverElement;
import de.steamwar.bausystem.features.simulator.data.observer.ObserverPhase;
import de.steamwar.bausystem.features.simulator.data.redstone.RedstoneElement;
import de.steamwar.bausystem.features.simulator.data.redstone.RedstonePhase;
import de.steamwar.bausystem.features.simulator.data.tnt.TNTElement;
import de.steamwar.bausystem.features.simulator.data.tnt.TNTPhase;
import de.steamwar.result.Result;
import org.bukkit.util.Vector;

import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

public class SimFormatSimulatorLoader implements SimulatorLoader {

    @Override
    public Optional<List<Simulator>> load(File file) {
        if (!file.getName().endsWith(".sim")) {
            return Optional.empty();
        }

        if (!(Result.<SimulatorConfig, Exception>catching(JsonParseException.class, IllegalStateException.class, IOException.class, () -> SimulatorConfig.STORE.load(file)) instanceof Result.Ok(var config))) {
            return Optional.empty();
        }

        String name = file.getName().substring(0, file.getName().length() - ".sim".length());

        Simulator simulator = new Simulator(name);
        loadSimulator(config, simulator);
        return Optional.of(Collections.singletonList(simulator));
    }

    private void loadSimulator(SimulatorConfig config, Simulator simulator) {
        if (config.getMaterial() != null) simulator.setMaterial(config.getMaterial());
        simulator.setAutoTrace(config.isAutoTrace());
        simulator.setAutoTestblock(config.isAutoTestblock());

        config.getGroups().forEach(groupConfig -> {
            SimulatorGroup simulatorGroup = new SimulatorGroup();
            loadGroup(groupConfig, simulatorGroup);
            simulator.add(simulatorGroup);
        });
    }

    private void loadGroup(SimulatorConfig.Group groupConfig, SimulatorGroup group) {
        if (groupConfig.getMaterial() != null) group.setMaterial(groupConfig.getMaterial());
        group.setDisabled(groupConfig.isDisabled());

        groupConfig.getElements().forEach(elementConfig -> {
            SimulatorElement<?> element;
            Supplier<SimulatorPhase> phaseConstructor;
            Vector position = new Vector(elementConfig.getX(), elementConfig.getY(), elementConfig.getZ());
            switch (String.valueOf(elementConfig.getType())) {
                case "TNT":
                    element = new TNTElement(position);
                    phaseConstructor = TNTPhase::new;
                    break;
                case "Redstone":
                    element = new RedstoneElement(position);
                    phaseConstructor = RedstonePhase::new;
                    break;
                case "Observer":
                    element = new ObserverElement(position);
                    phaseConstructor = ObserverPhase::new;
                    break;
                default:
                    element = null;
                    phaseConstructor = null;
                    break;
            }
            if (element == null) {
                return;
            }
            loadElement(elementConfig, element, phaseConstructor);
            group.add(element);
        });
    }

    private void loadElement(SimulatorConfig.Element elementConfig, SimulatorElement<?> element, Supplier<SimulatorPhase> phaseConstructor) {
        if (elementConfig.getMaterial() != null) element.setMaterial(elementConfig.getMaterial());
        element.setDisabled(elementConfig.isDisabled());
        element.loadExtra(elementConfig);

        elementConfig.getPhases().forEach(phaseConfig -> {
            SimulatorPhase phase = phaseConstructor.get();
            loadPhase(phaseConfig, phase);
            ((SimulatorElement) element).add(phase);
        });
    }

    private void loadPhase(SimulatorConfig.Phase phaseConfig, SimulatorPhase phase) {
        phase.setTickOffset(phaseConfig.getTickOffset());
        phase.setLifetime(phaseConfig.getLifetime());
        phase.setOrder(phaseConfig.getOrder());
        phase.loadExtra(phaseConfig);
    }
}
