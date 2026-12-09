/*
 * This file is a part of the SteamWar software.
 *
 * Copyright (C) 2026 SteamWar.de-Serverteam
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU Affero General Public License as published by the Free Software Foundation, either version 3
 * of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without
 * even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU
 * Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License along with this program.
 * If not, see <https://www.gnu.org/licenses/>.
 */

package de.steamwar.fightsystem.commands;

import de.steamwar.fightsystem.ArenaMode;
import de.steamwar.fightsystem.FightSystem;
import de.steamwar.fightsystem.states.FightState;
import de.steamwar.linkage.Linked;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.entity.EntityExplodeEvent;

@Linked
public class TNTCommand extends FightSWCommand {

    private final Listener explosionDamageBlocker = new Listener() {
        @EventHandler(priority = EventPriority.LOWEST)
        public void onEntityExplode(EntityExplodeEvent event) {
            event.blockList().clear();
        }

        @EventHandler(priority = EventPriority.LOWEST)
        public void onBlockExplode(BlockExplodeEvent event) {
            event.blockList().clear();
        }
    };
    private boolean tntDamageDisabled = false;

    public TNTCommand() {
        super(ArenaMode.Test, FightState.All, "tnt");
    }

    @Register(description = "TNT_HELP")
    public void toggle(Player player) {
        tntDamageDisabled = !tntDamageDisabled;
        if (tntDamageDisabled) {
            Bukkit.getPluginManager().registerEvents(explosionDamageBlocker, FightSystem.getPlugin());
            FightSystem.getMessage().broadcastActionbar("TNT_OFF");
        } else {
            HandlerList.unregisterAll(explosionDamageBlocker);
            FightSystem.getMessage().broadcastActionbar("TNT_ON");
        }
    }
}
