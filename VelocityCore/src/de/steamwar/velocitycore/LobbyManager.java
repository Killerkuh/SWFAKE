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


package de.steamwar.velocitycore;

import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.velocitypowered.api.proxy.server.ServerInfo;
import de.steamwar.linkage.EventMode;
import de.steamwar.linkage.Linked;
import de.steamwar.linkage.LinkedTimer;
import de.steamwar.messages.Chatter;
import de.steamwar.network.packets.common.PlayerLocationsPacket;
import de.steamwar.network.packets.server.ReportLocationsPacket;
import de.steamwar.persistent.Lobbyserver;
import de.steamwar.persistent.Subserver;
import de.steamwar.velocitycore.network.NetworkSender;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

@Linked
@EventMode(false)
public class LobbyManager {

    private static final int PLAYERS_PER_BATCH = 5;
    private static final long START_TIMEOUT = TimeUnit.MINUTES.toMillis(3);
    private static final long MOVE_TIMEOUT = TimeUnit.MINUTES.toMillis(1);

    private static long restartDeadline = 0;
    private static final Map<UUID, PlayerLocationsPacket.PlayerLocation> locations = new ConcurrentHashMap<>();

    /**
     * @return the lobby players are sent to, the static server named lobbyserver if no managed lobby runs (event mode), null if none is available
     */
    public static RegisteredServer getLobby() {
        Lobbyserver lobby = Lobbyserver.getActive();
        if (lobby != null && lobby.isStarted() && lobby.getRegisteredServer() != null) {
            return lobby.getRegisteredServer();
        }

        return VelocityCore.getProxy().getServer(VelocityCore.get().getConfig().getLobbyserver())
                .filter(server -> Subserver.getSubserver(server.getServerInfo()) == null)
                .orElse(null);
    }

    /**
     * @return the name shown to players, managed lobbies (LobbyA, LobbyB) are shown under the configured lobby name
     */
    public static String displayName(ServerInfo info) {
        if (Subserver.getSubserver(info) instanceof Lobbyserver) {
            return VelocityCore.get().getConfig().getLobbyserver();
        }

        return info.getName();
    }

    /**
     * @return false for managed lobbies that are not the active one, e.g. the old lobby during a restart
     */
    public static boolean isVisible(RegisteredServer server) {
        return !(Subserver.getSubserver(server.getServerInfo()) instanceof Lobbyserver) || server.equals(getLobby());
    }

    /**
     * Starts a new lobby, moves all players from the active lobby to it and stops the old lobby afterwards.
     *
     * @return false if a restart is already running or no server name is free
     */
    public static synchronized boolean restart(Chatter sender) {
        if (System.currentTimeMillis() < restartDeadline) return false;

        String serverName = freeServerName();
        if (serverName == null) return false;

        restartDeadline = System.currentTimeMillis() + START_TIMEOUT + MOVE_TIMEOUT + TimeUnit.MINUTES.toMillis(2);
        new ServerStarter().lobby(serverName)
                .callback(subserver -> awaitStart((Lobbyserver) subserver, sender))
                .failure(() -> finish(sender, false))
                .start();
        return true;
    }

    /**
     * Stores the last reported locations of players on the lobby that is being replaced.
     */
    public static void updateLocations(List<PlayerLocationsPacket.PlayerLocation> reported) {
        if (restartDeadline == 0) return;

        reported.forEach(location -> locations.put(location.player(), location));
    }

    /**
     * Sends the location a player had on the old lobby to the new lobby, which teleports the player there if it is free.
     */
    public static void restoreLocation(Player player, RegisteredServer server) {
        PlayerLocationsPacket.PlayerLocation location = locations.remove(player.getUniqueId());
        if (location == null || !server.equals(getLobby())) return;

        NetworkSender.send(player, new PlayerLocationsPacket(List.of(location)));
    }

    @LinkedTimer(delay = 5, period = 5, unit = LinkedTimer.Unit.SECONDS)
    private void ensureLobby() {
        if (Lobbyserver.getActive() != null) return;

        List<Subserver> servers;
        synchronized (Subserver.getServerList()) {
            servers = new ArrayList<>(Subserver.getServerList());
        }
        for (Subserver subserver : servers) {
            if (subserver instanceof Lobbyserver lobby && lobby.isStarted()) {
                lobby.activate();
                return;
            }
        }

        restart(null);
    }

    private static String freeServerName() {
        String base = VelocityCore.get().getConfig().getLobbyserver();
        for (String name : List.of(base + "A", base + "B")) {
            if (VelocityCore.getProxy().getServer(name).isEmpty()) return name;
        }

        VelocityCore.getLogger().log(Level.SEVERE, "Could not start lobby, {0}A and {0}B are already registered", base);
        return null;
    }

    private static void awaitStart(Lobbyserver lobby, Chatter sender) {
        long deadline = System.currentTimeMillis() + START_TIMEOUT;
        VelocityCore.getProxy().getScheduler().buildTask(VelocityCore.get(), task -> {
            if (lobby.isStarted()) {
                VelocityCore.schedule(() -> switchTo(lobby, sender)).schedule();
                task.cancel();
            } else if (lobby.getRegisteredServer() == null) {
                VelocityCore.schedule(() -> finish(sender, false)).schedule();
                task.cancel();
            } else if (System.currentTimeMillis() > deadline) {
                VelocityCore.schedule(() -> {
                    lobby.forceStop();
                    finish(sender, false);
                }).schedule();
                task.cancel();
            }
        }).repeat(1, TimeUnit.SECONDS).schedule();
    }

    private static void switchTo(Lobbyserver lobby, Chatter sender) {
        Lobbyserver old = Lobbyserver.getActive();
        lobby.activate();
        if (old == null || old == lobby) {
            finish(sender, true);
            return;
        }

        RegisteredServer oldServer = old.getRegisteredServer();
        if (oldServer != null) {
            NetworkSender.send(oldServer, new ReportLocationsPacket());
        }

        long deadline = System.currentTimeMillis() + MOVE_TIMEOUT;
        Set<Player> requested = new HashSet<>();
        VelocityCore.getProxy().getScheduler().buildTask(VelocityCore.get(), task -> {
            RegisteredServer from = old.getRegisteredServer();
            RegisteredServer to = lobby.getRegisteredServer();
            if (from != null && to != null && !from.getPlayersConnected().isEmpty() && System.currentTimeMillis() < deadline) {
                from.getPlayersConnected().stream()
                        .filter(requested::add)
                        .limit(PLAYERS_PER_BATCH)
                        .forEach(player -> player.createConnectionRequest(to).fireAndForget());
                return;
            }

            VelocityCore.schedule(() -> {
                old.stop();
                finish(sender, true);
            }).schedule();
            task.cancel();
        }).delay(1, TimeUnit.SECONDS).repeat(500, TimeUnit.MILLISECONDS).schedule();
    }

    private static synchronized void finish(Chatter sender, boolean success) {
        restartDeadline = 0;
        // Players still in the configuration phase of the new lobby have already left the old one, keep their locations until they arrive
        VelocityCore.schedule(locations::clear).delay(MOVE_TIMEOUT, TimeUnit.MILLISECONDS).schedule();
        if (!success) {
            VelocityCore.getLogger().log(Level.SEVERE, "Lobby restart failed, keeping the old lobby");
        }

        if (sender != null) {
            sender.system(success ? "LOBBY_RESTART_DONE" : "LOBBY_RESTART_FAILED");
        }
    }
}
