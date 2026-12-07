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
import de.steamwar.network.packets.common.FightInfoPacket;
import de.steamwar.network.packets.server.ChatRecordPacket;
import de.steamwar.sql.AuditLog;
import de.steamwar.sql.SteamwarUser;
import de.steamwar.sql.UserPerm;
import de.steamwar.velocitycore.network.NetworkSender;
import lombok.Getter;
import net.kyori.adventure.text.Component;

import java.util.stream.Stream;

/**
 * The chat of all players on one server. On arenas this is the fight chat.
 */
public class LocalChannel extends ChatChannel {

    @Getter
    private final RegisteredServer server;

    LocalChannel(RegisteredServer server) {
        this.server = server;
    }

    public boolean isArena() {
        return ChatManager.isArena(server);
    }

    @Override
    public String persistId() {
        return "local";
    }

    @Override
    public Message tag(Chatter receiver) {
        if (isArena()) {
            return new Message("CHAT_CHANNEL_ARENA");
        }
        return new Message("CHAT_CHANNEL_LOCAL");
    }

    @Override
    public Message hover(Chatter receiver) {
        return new Message("CHAT_HOVER_LOCAL", tag(receiver), server.getServerInfo().getName());
    }

    @Override
    protected String iconColor() {
        if (isArena()) {
            return super.iconColor();
        }
        return "§6";
    }

    @Override
    protected Message icon(Chatter receiver) {
        if (!isArena()) return new Message("CHAT_ICON_LOCAL");

        // Moderators reading an arena they are not on need to know which arena it is
        if (ChatManager.onServer(receiver, server)) {
            return new Message("CHAT_ICON_FIGHT");
        }
        return new Message("CHAT_ICON_FIGHT_FOREIGN", server.getServerInfo().getName());
    }

    @Override
    protected String suggestion(Chatter receiver) {
        // Moderators reading a foreign arena write into it directly
        if (isArena() && !ChatManager.onServer(receiver, server)) {
            return "/chat " + server.getServerInfo().getName() + " ";
        }
        return super.suggestion(receiver);
    }

    @Override
    public Stream<Chatter> readers() {
        Stream<Chatter> players = server.getPlayersConnected().stream().map(Chatter::of).filter(chatter -> ChatManager.reads(chatter, persistId())).map(Chatter.class::cast);
        if (isArena()) {
            players = Stream.concat(players, ChatManager.spies(server));
        }
        return players;
    }

    @Override
    public boolean canWrite(Chatter sender) {
        // Moderators can write into fight chats they are not on (/chat <arena> msg)
        if (!ChatManager.onServer(sender, server) && !(isArena() && sender.user().hasPerm(UserPerm.MODERATION))) {
            sender.system("CHAT_NO_WRITE");
            return false;
        }
        return true;
    }

    @Override
    protected Component format(Chatter receiver, Chatter sender, String message) {
        if (!isArena()) {
            return ChatFormat.player("CHAT_GLOBAL", receiver, sender, null, message);
        }

        String highlighted = ChatFormat.highlightMentions(message, "§7", receiver);
        FightInfoPacket info = ChatManager.getFightInfo(server);
        int id = sender.user().getId();
        if (info != null && info.getBluePlayers().contains(id)) {
            return ChatFormat.fight(receiver, server, sender, info.getBlueName(), "CHAT_FIGHT_PARTICIPANT_SENDER", "CHAT_FIGHT_PARTICIPANT", highlighted);
        } else if (info != null && info.getRedPlayers().contains(id)) {
            return ChatFormat.fight(receiver, server, sender, info.getRedName(), "CHAT_FIGHT_PARTICIPANT_SENDER", "CHAT_FIGHT_PARTICIPANT", highlighted);
        } else if (ChatManager.isReferee(server, id)) {
            return ChatFormat.fight(receiver, server, sender, null, "CHAT_FIGHT_REFEREE_SENDER", "CHAT_FIGHT_REFEREE", highlighted);
        }
        return ChatFormat.fight(receiver, server, sender, null, "CHAT_FIGHT_SPECTATOR_SENDER", "CHAT_FIGHT_SPECTATOR", highlighted);
    }

    @Override
    protected boolean delivered(Chatter sender, String message, boolean mirror) {
        if (isArena()) {
            // Arenas never display chat from Velocity, they only record it for replays
            NetworkSender.send(server, new ChatRecordPacket(sender.user().getId(), message));
        }
        return false;
    }

    @Override
    public void audit(SteamwarUser sender, String message) {
        AuditLog.createChat(server.getServerInfo().getName(), null, sender, message);
    }
}
