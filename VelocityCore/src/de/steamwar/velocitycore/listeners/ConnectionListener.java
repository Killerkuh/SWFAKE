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

import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.DisconnectEvent;
import com.velocitypowered.api.event.connection.PostLoginEvent;
import com.velocitypowered.api.event.permission.PermissionsSetupEvent;
import com.velocitypowered.api.event.player.KickedFromServerEvent;
import com.velocitypowered.api.event.player.PlayerChooseInitialServerEvent;
import com.velocitypowered.api.event.player.ServerPostConnectEvent;
import com.velocitypowered.api.network.ProtocolVersion;
import com.velocitypowered.api.permission.Tristate;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.velocitypowered.api.util.ServerLink;
import de.steamwar.linkage.Linked;
import de.steamwar.messages.Chatter;
import de.steamwar.messages.Message;
import de.steamwar.persistent.Subserver;
import de.steamwar.sql.CheckedSchematic;
import de.steamwar.sql.SchematicType;
import de.steamwar.sql.SteamwarUser;
import de.steamwar.sql.UserPerm;
import de.steamwar.velocitycore.LobbyManager;
import de.steamwar.velocitycore.commands.*;
import de.steamwar.velocitycore.discord.DiscordBot;
import de.steamwar.velocitycore.discord.util.DiscordRanks;
import de.steamwar.velocitycore.mods.ModUtils;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;

import java.util.*;

@Linked
public class ConnectionListener extends BasicListener {

    private static final Set<UUID> newPlayers = new HashSet<>();

    public static void newPlayer(UUID player) {
        newPlayers.add(player);
    }

    private static final Set<String> TEAM_PERMISSIONS = Set.of("velocity.command.glist");

    @Subscribe
    public void onPermissionSetup(PermissionsSetupEvent event) {
        event.setProvider(subject -> {
            if (!(subject instanceof Player player)) {
                return perm -> Tristate.TRUE;
            }

            Set<UserPerm> perms = SteamwarUser.getOrCreate(player.getUniqueId(), player.getUsername(), ConnectionListener::newPlayer).perms();
            if (perms.contains(UserPerm.ADMINISTRATION)) {
                return perm -> Tristate.TRUE;
            } else if (perms.contains(UserPerm.TEAM)) {
                return perm -> Tristate.fromBoolean(TEAM_PERMISSIONS.contains(perm));
            } else {
                return perm -> Tristate.FALSE;
            }
        });
    }

    private static final List<ServerLink> SERVER_LINKS = getServerLinks();

    private static List<ServerLink> getServerLinks() {
        List<ServerLink> serverLinks = new ArrayList<>();
        serverLinks.add(ServerLink.serverLink(ServerLink.Type.BUG_REPORT, "https://git.steamwar.de/SteamWar/SteamWar/issues/new"));
        serverLinks.add(ServerLink.serverLink(ServerLink.Type.COMMUNITY_GUIDELINES, "https://steamwar.de/verhaltensrichtlinien/"));
        serverLinks.add(ServerLink.serverLink(ServerLink.Type.SUPPORT, "https://discord.com/channels/690530484920385586/870028487455571999"));
        serverLinks.add(ServerLink.serverLink(ServerLink.Type.COMMUNITY, "https://steamwar.de/discord"));
        serverLinks.add(ServerLink.serverLink(ServerLink.Type.WEBSITE, "https://steamwar.de/"));
        serverLinks.add(ServerLink.serverLink(ServerLink.Type.NEWS, "https://discord.com/channels/690530484920385586/690535200865910794"));
        serverLinks.add(ServerLink.serverLink(ServerLink.Type.ANNOUNCEMENTS, "https://discord.com/channels/690530484920385586/690535200865910794"));
        return serverLinks;
    }

    @Subscribe
    public void onPostLogin(PostLoginEvent event) {
        Player player = event.getPlayer();
        if (player.getProtocolVersion().noLessThan(ProtocolVersion.MINECRAFT_1_21)) {
            player.setServerLinks(SERVER_LINKS);
        }

        SteamwarUser user = SteamwarUser.get(player.getUniqueId());
        Chatter chatter = Chatter.of(player);
        CheckCommand.sendReminder(chatter);

        for (Subserver subserver : Subserver.getServerList()) {
            if (Subserver.isArena(subserver)) {
                chatter.system("JOIN_ARENA", new Message("JOIN_ARENA_HOVER"), ClickEvent.runCommand("/arena " + subserver.getServer().getName()), subserver.getServer().getName());
            }
        }

        for (CheckedSchematic checkedSchematic : CheckedSchematic.getUnseen(user)) {
            SchematicType type = SchematicType.fromDB(checkedSchematic.getNodeType());
            if (type == null) continue;
            if (checkedSchematic.getDeclineReason().equals("freigegeben")) {
                chatter.system("CHECK_ACCEPTED", type.name(), checkedSchematic.getSchemName());
            } else {
                chatter.system("CHECK_DECLINED", type.name(), checkedSchematic.getSchemName(), checkedSchematic.getDeclineReason());
            }

            checkedSchematic.setSeen(true);
        }

        if (newPlayers.contains(player.getUniqueId())) {
            Chatter.broadcast().system("JOIN_FIRST", player);
            newPlayers.remove(player.getUniqueId());
        }

        if (!StreamingCommand.isNotStreaming(user)) {
            chatter.system("JOIN_STREAMING");
        }

        DiscordBot.withBot(bot -> DiscordRanks.update(user));

        if (player.getProtocolVersion().noLessThan(ProtocolVersion.MINECRAFT_1_20_5)) {
            player.requestCookie(EventModeListener.EVENT_TO_SPECTATE_KEY);
        }
    }

    @Subscribe
    public void onChooseInitialServer(PlayerChooseInitialServerEvent event) {
        RegisteredServer lobby = LobbyManager.getLobby();
        if (lobby != null) {
            event.setInitialServer(lobby);
        }
    }

    @Subscribe
    public void onServerConnected(ServerPostConnectEvent event) {
        if (event.getPreviousServer() == null) return;

        event.getPlayer().getCurrentServer().ifPresent(connection -> LobbyManager.restoreLocation(event.getPlayer(), connection.getServer()));
    }

    @Subscribe
    public void kickEvent(KickedFromServerEvent event) {
        if (event.getResult() instanceof KickedFromServerEvent.RedirectPlayer red) {
            event.setResult(KickedFromServerEvent.RedirectPlayer.create(red.getServer(), Component.empty()));
            return;
        }

        RegisteredServer lobby = LobbyManager.getLobby();
        if (event.getResult() instanceof KickedFromServerEvent.DisconnectPlayer && !event.kickedDuringServerConnect() && lobby != null && !lobby.equals(event.getServer())) {
            event.setResult(KickedFromServerEvent.RedirectPlayer.create(lobby, Component.empty()));
        }
    }

    @Subscribe
    public void onDisconnect(DisconnectEvent e) {
        ChallengeCommand.remove(e.getPlayer());
        MsgCommand.remove(e.getPlayer());
        ModUtils.getPlayerModMap().remove(e.getPlayer().getUniqueId());
        ModCommand.playerFilterType.remove(e.getPlayer().getUniqueId());
    }
}
