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

package de.steamwar.fightsystem.commands;

import de.steamwar.command.SWCommand;
import de.steamwar.command.TypeValidator;
import de.steamwar.fightsystem.ArenaMode;
import de.steamwar.fightsystem.Config;
import de.steamwar.fightsystem.states.FightState;
import de.steamwar.fightsystem.states.StateDependent;
import de.steamwar.sql.SteamwarUser;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandSendEvent;

import java.util.Set;

public abstract class FightSWCommand extends SWCommand implements Listener {

    private final String command;
    private final String[] aliases;

    protected FightSWCommand(Set<ArenaMode> mode, Set<FightState> states, String command) {
        super(command);
        this.command = command;
        this.aliases = new String[0];
        stateDependant(mode, states);
    }

    protected FightSWCommand(Set<ArenaMode> mode, Set<FightState> states, String command, String... aliases) {
        super(command, aliases);
        this.command = command;
        this.aliases = aliases;
        stateDependant(mode, states);
    }

    protected FightSWCommand(boolean enabled, Set<FightState> states, String command, String... aliases) {
        super(command, aliases);
        this.command = command;
        this.aliases = aliases;
        stateDependant(enabled, states);
    }

    private void stateDependant(Set<ArenaMode> mode, Set<FightState> states) {
        stateDependant(mode.contains(Config.mode), states);
    }

    private void stateDependant(boolean enabled, Set<FightState> states) {
        FightSWCommand.this.unregister();
        new StateDependent(enabled, states) {
            @Override
            public void enable() {
                System.out.println("--- Enable: " + command);
                FightSWCommand.this.register();
            }

            @Override
            public void disable() {
                System.out.println("--- Disable: " + command);
                FightSWCommand.this.unregister();
            }
        }.register();
    }

    public static void postFightStateChange() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.updateCommands();
        }
    }

    protected boolean hasPerm(Player player, SteamwarUser user) {
        return true;
    }

    @EventHandler(ignoreCancelled = true)
    public final void onPlayerCommandSend(PlayerCommandSendEvent event) {
        if (hasPerm(event.getPlayer(), SteamwarUser.get(event.getPlayer().getUniqueId()))) return;
        event.getCommands().remove(command);
        for (String alias : aliases) {
            event.getCommands().remove(alias);
        }
    }

    @ClassValidator(value = Player.class, local = true)
    public final TypeValidator<Player> permissionCheck() {
        return (sender, value, messageSender) -> hasPerm(value, SteamwarUser.get(value.getUniqueId()));
    }
}
