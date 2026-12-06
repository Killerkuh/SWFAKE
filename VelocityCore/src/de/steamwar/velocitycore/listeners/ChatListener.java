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

package de.steamwar.velocitycore.listeners;

import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.event.PostOrder;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.command.CommandExecuteEvent;
import com.velocitypowered.api.event.player.PlayerChatEvent;
import com.velocitypowered.api.event.player.TabCompleteEvent;
import com.velocitypowered.api.proxy.ConsoleCommandSource;
import com.velocitypowered.api.proxy.Player;
import de.steamwar.linkage.Linked;
import de.steamwar.messages.Chatter;
import de.steamwar.sql.*;
import de.steamwar.velocitycore.ArenaMode;
import de.steamwar.velocitycore.VelocityCore;
import de.steamwar.velocitycore.chat.ChatManager;
import de.steamwar.velocitycore.commands.PunishmentCommand;

import java.util.List;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;

@Linked
public class ChatListener extends BasicListener {

    private static final Logger cmdLogger = Logger.getLogger("Command logger");

    private static final Set<String> noLogCommands = Set.of("webpw", "webpassword", "web");

    @Subscribe(order = PostOrder.FIRST)
    public void fixCommands(CommandExecuteEvent e) {
        String command = e.getCommand();

        int space = command.indexOf(' ');
        String cmd = space != -1 ? command.substring(0, space) : command;
        if (cmd.contains(":")) {
            e.setResult(CommandExecuteEvent.CommandResult.denied());
            return;
        }

        if (command.startsWith("7")) {
            command = "/" + command.substring(1);

            CommandExecuteEvent.CommandResult result = e.getResult();
            if (result.isForwardToServer()) {
                result = CommandExecuteEvent.CommandResult.forwardToServer(command);
            } else if (result.isAllowed()) {
                result = CommandExecuteEvent.CommandResult.command(command);
            }

            e.setResult(result);
        }
    }

    @Subscribe(order = PostOrder.LAST)
    public void logCommands(CommandExecuteEvent e) {
        String command = e.getCommand();
        int space = command.indexOf(' ');
        String cmd = space != -1 ? command.substring(0, space) : command;
        if (VelocityCore.getProxy().getCommandManager().hasCommand(cmd)) {
            CommandSource source = e.getCommandSource();
            String name;
            SteamwarUser user = null;
            if (source instanceof Player player) {
                user = SteamwarUser.get(player.getUniqueId());
                name = player.getUsername();
            } else if (source instanceof ConsoleCommandSource) {
                user = SteamwarUser.byId(-1);
                name = "«CONSOLE»";
            } else {
                name = source.toString();
            }

            if (noLogCommands.contains(cmd)) {
                return;
            }

            switch (cmd) {
                case "msg":
                case "r":
                case "tc":
                    AuditLog.createSensitiveCommand(AuditLog.SERVER_NAME_VELOCITY, null, user, "/" + command);
                    break;
                default:
                    AuditLog.createCommand(AuditLog.SERVER_NAME_VELOCITY, null, user, "/" + command);
                    break;
            }

            cmdLogger.log(Level.INFO, "%s -> executed command /%s".formatted(name, command));
        } else if (e.getCommandSource() instanceof Player player) {
            // System.out.println("spoofChatInput " + e);
            player.spoofChatInput("/" + command);
            e.setResult(CommandExecuteEvent.CommandResult.denied());
        }
    }

    @Subscribe
    public void onChatEvent(PlayerChatEvent e) {
        Player player = e.getPlayer();
        String message = e.getMessage();

        e.setResult(PlayerChatEvent.ChatResult.denied());

        SteamwarUser user = SteamwarUser.get(player.getUniqueId());
        if (message.contains("jndi:ldap")) {
            PunishmentCommand.ban(user, Punishment.PERMA_TIME, "Versuchte Exploit-Ausnutzung", SteamwarUser.byId(-1), true);
            VelocityCore.getLogger().log(Level.SEVERE, "%s %s wurde automatisch wegen jndi:ldap gebannt.".formatted(user.getUserName(), user.getId()));
            return;
        }

        if (isMistypedCommand(player, message)) {
            return;
        }

        ChatManager.chat(Chatter.of(player), message);
    }

    private static boolean isMistypedCommand(Player player, String message) {
        String command = message.substring(1);
        boolean isCommand = message.startsWith("7") && command.matches("^[7/]?[A-Za-z]+");
        if (isCommand && Boolean.FALSE.equals(VelocityCore.getProxy().getCommandManager().executeAsync(player, command).join())) {
            if (command.startsWith("7")) {
                command = "/" + command.substring(1);
            }
            message = "/" + command;

            if (filteredCommand(Chatter.of(player), message)) return true;

            player.spoofChatInput(message);
        }

        return isCommand;
    }

    private static boolean filteredCommand(Chatter sender, String message) {
        String command = message.split(" ", 2)[0];
        if (command.startsWith("/") && command.contains(":")) {
            sender.system("UNKNOWN_COMMAND");
            return true;
        }
        return false;
    }

    @Subscribe
    public void onTabCompleteResponseEvent(TabCompleteEvent e) {
        List<String> suggestions = e.getSuggestions();
        int i = 0;
        while (i < suggestions.size()) {
            String suggestion = suggestions.get(i);
            if (suggestion.startsWith("/") && suggestion.contains(":")) {
                suggestions.remove(i);
            } else {
                i++;
            }
        }
    }
}
