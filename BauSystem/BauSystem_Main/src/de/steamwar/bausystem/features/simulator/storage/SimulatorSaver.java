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

import de.steamwar.bausystem.features.simulator.data.Simulator;
import de.steamwar.result.Result;
import lombok.experimental.UtilityClass;

import java.io.File;
import java.io.IOException;

@UtilityClass
public class SimulatorSaver {

    public void saveSimulator(File directory, Simulator simulator) {
        if (!directory.exists()) {
            directory.mkdirs();
        }

        SimulatorConfig config = new SimulatorConfig();
        config.setMaterial(simulator.getMaterial());
        config.setAutoTrace(simulator.isAutoTrace());
        config.setAutoTestblock(simulator.isAutoTestblock());

        simulator.getGroups().forEach(group -> {
            SimulatorConfig.Group groupConfig = new SimulatorConfig.Group();
            groupConfig.setMaterial(group.getMaterial());
            groupConfig.setDisabled(group.isDisabled());

            group.getElements().forEach(element -> {
                SimulatorConfig.Element elementConfig = new SimulatorConfig.Element();
                elementConfig.setType(element.getType());
                elementConfig.setMaterial(element.getMaterial());
                elementConfig.setDisabled(element.isDisabled());
                elementConfig.setX(element.getPosition().getX());
                elementConfig.setY(element.getPosition().getY());
                elementConfig.setZ(element.getPosition().getZ());
                element.saveExtra(elementConfig);

                element.getPhases().forEach(phase -> {
                    SimulatorConfig.Phase phaseConfig = new SimulatorConfig.Phase();
                    phaseConfig.setTickOffset(phase.getTickOffset());
                    phaseConfig.setLifetime(phase.getLifetime());
                    phaseConfig.setOrder(phase.getOrder());
                    phase.saveExtra(phaseConfig);
                    elementConfig.getPhases().add(phaseConfig);
                });
                groupConfig.getElements().add(elementConfig);
            });
            config.getGroups().add(groupConfig);
        });

        File file = new File(directory, simulator.getName() + ".sim");
        // Ignore
        Result.catchingVoid(IOException.class, () -> SimulatorConfig.STORE.save(file, config));
    }
}
