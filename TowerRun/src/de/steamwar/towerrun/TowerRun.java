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

package de.steamwar.towerrun;

import de.steamwar.command.SWCommand;
import de.steamwar.core.WorldIdentifier;
import de.steamwar.linkage.LinkedInstance;
import de.steamwar.linkage.SpigotLinker;
import de.steamwar.message.Message;
import de.steamwar.result.Result;
import de.steamwar.towerrun.config.WorldConfig;
import de.steamwar.towerrun.countdowns.GameCountdown;
import de.steamwar.towerrun.generator.TowerGenerator;
import lombok.Getter;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.logging.Level;

public class TowerRun extends JavaPlugin {

    @Getter
    private static TowerRun instance;

    @Getter
    private static Message message;

    @Getter
    private static TowerGenerator towerGenerator = null;

    @Getter
    @LinkedInstance
    private static GameCountdown gameCountdown;


    @Override
    public void onEnable() {
        instance = this;
        message = new Message("TowerRun", getClassLoader());

        if (WorldConfig.TOWER_GENERATOR_CONFIG != null) {
            switch (TowerGenerator.load(WorldConfig.TOWER_GENERATOR_CONFIG)) {
                case Result.Ok(var generator) -> towerGenerator = generator;
                case Result.Err(var e) -> {
                    getLogger().log(Level.SEVERE, "Could not load the tower generator", e);
                    Bukkit.shutdown();
                    return;
                }
            }
        }

        String arenaMap = System.getProperty("arenaMap");
        if (arenaMap != null) {
            WorldIdentifier.setArena(arenaMap);
        }

        SpigotLinker spigotLinker = new SpigotLinker(this, message) {
            @Override
            protected void linkObject(Object any) {
                if (any instanceof SWCommand) {
                    ((SWCommand) any).setMessage(message);
                }
            }
        };

        if (spigotLinker.link() instanceof Result.Err(var e)) {
            e.printStackTrace();
            Bukkit.shutdown();
            return;
        }
    }
}
