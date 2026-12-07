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


package de.steamwar.velocitycore.chat;

import com.velocitypowered.api.proxy.server.RegisteredServer;
import de.steamwar.messages.Chatter;
import de.steamwar.messages.Message;
import de.steamwar.network.packets.server.PingPacket;
import de.steamwar.sql.SteamwarUser;
import de.steamwar.sql.Team;
import de.steamwar.sql.UserPerm;
import de.steamwar.velocitycore.network.NetworkSender;
import de.steamwar.velocitycore.util.SteamwarPrefix;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.TextReplacementConfig;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;

import java.util.Arrays;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public class ChatFormat {

    private static final Pattern MENTION = Pattern.compile("@(\\w{1,16})");

    // Formats that show the team prefix in front of the sender name
    private static final Set<String> TEAM_PREFIX_FORMATS = Set.of("CHAT_GLOBAL");

    private ChatFormat() {}

    /**
     * Formats a message with the rank and team prefixes of the sender. The sender part ({@code <format>_SENDER})
     * shows the team of the sender on hover.
     */
    public static Component player(String format, Chatter receiver, Chatter sender, Chatter msgReceiver, String message) {
        SteamwarUser user = sender.user();
        UserPerm.Prefix prefix = user.prefix();

        // The team prefix is its own component, so that clicking it suggests /team info
        Component teamPrefix = Component.empty();
        if (TEAM_PREFIX_FORMATS.contains(format)) {
            if (useSwPrefix(user)) {
                teamPrefix = Chatter.SERIALIZER.deserialize("§eS§8W")
                        .hoverEvent(HoverEvent.showText(receiver.parse(new Message("CHAT_HOVER_TEAM_CLICK", "SteamWar", "§e", "S§8W"))))
                        .clickEvent(ClickEvent.suggestCommand("/team info SW"))
                        .append(Component.text(" "));
            } else if (user.getTeam() != 0) {
                Team team = Team.byId(user.getTeam());
                teamPrefix = clickableTeam(receiver, team, Chatter.SERIALIZER.deserialize("§" + team.getTeamColor() + team.getTeamKuerzel())).append(Component.text(" "));
            }
        }

        String chatColorCode = user.hasPerm(UserPerm.TEAM) ? "§f" : "§7";
        Object[] params = {
                user,
                msgReceiver == null ? receiver : msgReceiver,
                highlightMentions(message, chatColorCode, receiver),
                "",
                "",
                prefix == UserPerm.emptyPrefix ? "§f" : prefix.getColorCode(),
                prefix.getChatPrefix().length() == 0 ? "§f" : prefix.getChatPrefix() + " ",
                chatColorCode};

        Component senderPart = withPlayerInfo(receiver, user, receiver.parse(new Message(format + "_SENDER", params)));
        return Component.text().append(teamPrefix).append(senderPart).append(receiver.parse(new Message(format, params))).build();
    }

    /**
     * Formats a fight chat message. The fight team name is only hoverable in event fights, where it is the actual team.
     *
     * @param coloredTeamName the fight team of the sender, null if the sender is not in a fight team
     */
    public static Component fight(Chatter receiver, RegisteredServer server, Chatter sender, String coloredTeamName, String senderFormat, String format, String message) {
        TextComponent.Builder line = Component.text();
        String nameColor = "";
        if (coloredTeamName != null) {
            Component team = Chatter.SERIALIZER.deserialize(coloredTeamName);
            Team eventTeam = ChatManager.eventTeam(server, coloredTeamName);
            if (eventTeam != null) {
                team = clickableTeam(receiver, eventTeam, team);
            }
            line.append(team).append(Component.text(" "));
            nameColor = coloredTeamName.length() >= 2 && coloredTeamName.charAt(0) == '§' ? coloredTeamName.substring(0, 2) : "";
        }

        line.append(withPlayerInfo(receiver, sender.user(), receiver.parse(new Message(senderFormat, nameColor, sender.user()))));
        line.append(receiver.parse(new Message(format, message)));
        return line.build();
    }

    /**
     * Makes a player name suggest {@code /whois} on click and show the team of the player on hover,
     * the SteamWar team for server team members using the SW prefix. The hover also explains the click.
     */
    public static Component withPlayerInfo(Chatter receiver, SteamwarUser user, Component component) {
        Component hover = receiver.parse(new Message("CHAT_HOVER_WHOIS"));
        // Players of the public team (id 0) show no team
        if (useSwPrefix(user) && user.getTeam() != 0) {
            hover = Component.text().append(receiver.parse(new Message("CHAT_HOVER_TEAM", "SteamWar", "§e", "S§8W"))).append(Component.newline()).append(hover).build();
        } else if (user.getTeam() != 0) {
            hover = Component.text().append(teamHover(receiver, Team.byId(user.getTeam()))).append(Component.newline()).append(hover).build();
        }

        return component
                .hoverEvent(HoverEvent.showText(hover))
                .clickEvent(ClickEvent.suggestCommand("/whois " + user.getUserName()));
    }

    /**
     * Shows the team on hover and suggests {@code /team info} for it on click.
     */
    private static Component clickableTeam(Chatter receiver, Team team, Component component) {
        String arg = team.getTeamKuerzel().contains("§") ? "#" + team.getTeamId() : team.getTeamKuerzel();
        return component
                .hoverEvent(HoverEvent.showText(receiver.parse(new Message("CHAT_HOVER_TEAM_CLICK", team.getTeamName(), "§" + team.getTeamColor(), team.getTeamKuerzel()))))
                .clickEvent(ClickEvent.suggestCommand("/team info " + arg));
    }

    private static Component teamHover(Chatter receiver, Team team) {
        return receiver.parse(new Message("CHAT_HOVER_TEAM", team.getTeamName(), "§" + team.getTeamColor(), team.getTeamKuerzel()));
    }

    private static boolean useSwPrefix(SteamwarUser user) {
        if (!user.hasPerm(UserPerm.TEAM)) {
            return false;
        }

        UserPerm.Prefix prefix = user.prefix();

        boolean hasTeamPrefix = user.getTeam() != 0;
        boolean hasSwPrefix = prefix != UserPerm.emptyPrefix;

        if (!hasSwPrefix) return false;
        if (!hasTeamPrefix) return true;

        return SteamwarPrefix.usesSWPrefix(user);
    }

    /**
     * Gives every mentioned player ({@code @name}) the same hover and click as the sender name.
     */
    public static Component withMentionHovers(Chatter receiver, Component component) {
        return component.replaceText(TextReplacementConfig.builder()
                .match(MENTION)
                .replacement((match, builder) -> {
                    SteamwarUser user = SteamwarUser.get(match.group(1));
                    return user == null ? builder : withPlayerInfo(receiver, user, builder.build());
                })
                .build());
    }

    public static String highlightMentions(String message, String returnColor, Chatter player) {
        if (!message.contains("@")) return message;

        String mark = "@" + player.user().getUserName();
        return Arrays.stream(message.split(" ")).map(cur -> {
            if (cur.equalsIgnoreCase(mark) && player.getPlayer() != null) {
                NetworkSender.send(player.getPlayer(), new PingPacket(player.user().getId()));
                return "§e" + cur + returnColor;
            }
            return cur;
        }).collect(Collectors.joining(" "));
    }
}
