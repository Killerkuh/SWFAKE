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

package de.steamwar.persistent;

import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.velocitypowered.api.proxy.server.ServerInfo;
import com.velocitypowered.api.scheduler.ScheduledTask;
import de.steamwar.result.Result;
import lombok.Getter;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

import java.io.*;
import java.net.InetSocketAddress;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.logging.Level;
import java.util.logging.Logger;

public class Subserver {

    public static boolean isArena(Subserver subserver) {
        return subserver instanceof Arenaserver;
    }

    public static boolean isBuild(Subserver subserver) {
        return subserver instanceof Bauserver;
    }

    public static boolean isBuilder(Subserver subserver) {
        return subserver instanceof Builderserver;
    }

    private static final Component PREFIX = Component
            .text("Steam").color(NamedTextColor.YELLOW)
            .append(Component.text("War» ").color(NamedTextColor.DARK_GRAY));

    private static final Logger logger = Persistent.getInstance().getLogger();

    @Getter
    private static final List<Subserver> serverList = new LinkedList<>();
    private static final Map<ServerInfo, Subserver> infoToServer = new HashMap<>();

    public static Subserver getSubserver(Player p) {
        synchronized (serverList) {
            for (int i = serverList.size() - 1; i >= 0; i--) {
                if (serverList.get(i).onServer(p)) return serverList.get(i);
            }
        }
        return null;
    }

    public static Subserver getSubserver(ServerInfo server) {
        synchronized (serverList) {
            return infoToServer.get(server);
        }
    }

    static void shutdown() {
        while (!serverList.isEmpty()) {
            Subserver server = serverList.get(0);
            server.sleep();
        }
    }

    private final String serverName;
    private final boolean checkpoint;
    private final Runnable shutdownCallback;
    private final Consumer<Exception> failureCallback;
    private final Process process;
    private final PrintWriter writer;
    @Getter
    private final ServerInfo server;
    @Getter
    private RegisteredServer registeredServer;
    private final Thread thread;
    @Getter
    private boolean started;

    private static final int MAX_PROGRESS = 10;
    private static final Pattern PLUGIN_COUNT = Pattern.compile("Bukkit plugins \\((\\d+)\\)");

    private final List<Player> cachedPlayers = new CopyOnWriteArrayList<>();
    private volatile int progress = 0;
    private int pluginCount = 0;
    private int enabledPlugins = 0;
    @Getter
    private final Map<Player, String> tablistNames = new HashMap<>();

    /**
     * @param process    the already started server process
     * @param checkpoint if the process restores a checkpoint with criu
     */
    protected Subserver(String serverName, int port, Process process, boolean checkpoint, Runnable shutdownCallback, Consumer<Exception> failureCallback) {
        this.started = false;
        this.serverName = serverName;
        this.shutdownCallback = shutdownCallback;
        this.failureCallback = failureCallback == null ? this::fatalError : failureCallback;
        this.checkpoint = checkpoint;
        this.thread = new Thread(this::run, "Subserver " + serverName);
        this.process = process;

        InetSocketAddress address = new InetSocketAddress("127.0.0.1", port);
        this.server = new ServerInfo(serverName, address);
        this.writer = new PrintWriter(process.getOutputStream(), true);
    }

    /**
     * Registers the server with the proxy and starts watching its process.
     *
     * @return false if a server with the same name is already registered.
     * The process is then stopped and the failure callback is called.
     */
    public boolean start() {
        if (!register()) return false;

        thread.start();
        return true;
    }

    public void sendPlayer(Player p) {
        if (!started) {
            p.sendActionBar(generateBar(progress));
            cachedPlayers.add(p);
        } else {
            p.createConnectionRequest(registeredServer).connect();
        }
    }

    public void execute(String command) {
        writer.println(command);
    }

    private ProcessHandle serverProcess() {
        if (checkpoint) {
            return process.children().findAny().orElseGet(process::toHandle);
        }
        return process.toHandle();
    }

    public void sleep() {
        Result.catching(IOException.class, () -> Runtime.getRuntime().exec(new String[]{"kill", "-SIGUSR1", Long.toString(serverProcess().pid())}))
                .onErr(e -> logger.log(Level.SEVERE, "Failed to send SIGUSR1 to subserver.", e));

        // Result.catching restores the interrupt flag
        Result.catching(InterruptedException.class, () -> process.waitFor(1, TimeUnit.MINUTES))
                .onOk(stopped -> {
                    if (!stopped) forceStop();
                })
                .onErr(this::logInterrupt);
    }

    public void stop() {
        serverProcess().destroy();
        Result.catching(InterruptedException.class, () -> process.waitFor(1, TimeUnit.MINUTES))
                .flatMap(stopped -> Result.catchingVoid(InterruptedException.class, () -> {
                    if (!stopped) {
                        forceStop();
                    } else if (thread.isAlive()) {
                        thread.join();
                    }
                }))
                .onErr(this::logInterrupt);
    }

    public void forceStop() {
        logger.log(Level.SEVERE, () -> serverName + " did not stop correctly, forcibly stopping!");
        serverProcess().destroyForcibly();
        process.destroyForcibly();

        Result.catchingVoid(InterruptedException.class, () -> {
            if (thread.isAlive()) thread.join();
        }).onErr(this::logInterrupt);
    }

    private void logInterrupt(InterruptedException e) {
        logger.log(Level.SEVERE, "Subserver stop interrupted!", e);
    }

    private boolean onServer(Player p) {
        return cachedPlayers.contains(p) || (registeredServer != null && registeredServer.getPlayersConnected().contains(p));
    }

    private void fatalError(Exception e) {
        logger.log(Level.SEVERE, e, () -> serverName + " did not run correctly!");

        for (Player cached : cachedPlayers) {
            cached.sendMessage(PREFIX.append(Component.text("Unexpected error during server startup.").color(NamedTextColor.RED)));
        }
        if (registeredServer != null) {
            for (Player player : registeredServer.getPlayersConnected()) {
                player.sendMessage(PREFIX.append(Component.text("Lost connection to server.").color(NamedTextColor.RED)));
            }
        }
    }

    private void start(InputStream stream, Predicate<String> test) throws IOException {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream))) {
            String line = "";
            while (!started && (line = reader.readLine()) != null) {
                started = test.test(line);
            }

            if (line == null) {
                throw new IOException(serverName + " did not start correctly!");
            }
        }
    }

    /**
     * @return false if a server with the same name is already registered
     */
    protected boolean register() {
        if (Persistent.getInstance().getProxy().getServer(serverName).isPresent()) {
            sleep();
            failureCallback.accept(new IllegalStateException("Server already registered: " + serverName));
            return false;
        }

        synchronized (serverList) {
            registeredServer = Persistent.getInstance().getProxy().registerServer(server);
            serverList.add(this);
            infoToServer.put(server, this);
        }
        return true;
    }

    protected void unregister() {
        synchronized (serverList) {
            infoToServer.remove(server);
            serverList.remove(this);
            Persistent.getInstance().getProxy().unregisterServer(server);
            registeredServer = null;
        }
    }

    private void run() {
        ScheduledTask refresh = Persistent.getInstance().getProxy().getScheduler()
                .buildTask(Persistent.getInstance(), () -> sendProgress(progress))
                .repeat(2, TimeUnit.SECONDS).schedule();

        // Catching every Exception keeps the server from staying registered after an unexpected error.
        // Result.catching restores the interrupt flag.
        Result<Void, Exception> startup = Result.catchingVoid(Exception.class, this::awaitStart);
        refresh.cancel();
        Result<Void, Exception> result = startup.flatMap(ignored -> Result.catchingVoid(Exception.class, () -> {
            if (started) process.waitFor();
        }));

        unregister();
        shutdownCallback.run();
        result.onErr(failureCallback::accept);
    }

    private void awaitStart() throws IOException, InterruptedException {
        if (checkpoint) {
            start(process.getErrorStream(), line -> line.contains("Restore finished successfully."));
            start(process.getInputStream(), line -> line.contains("Checkpoint restored"));
            Thread.sleep(100);
        } else {
            start(process.getInputStream(), line -> {
                updateProgress(line);
                return line.contains("Done (");
            });
        }

        if (!started) return;

        setProgress(MAX_PROGRESS);
        for (Player cachedPlayer : cachedPlayers) {
            sendPlayer(cachedPlayer);
        }
        cachedPlayers.clear();
    }

    private void updateProgress(String line) {
        if (line.startsWith("Loading Paper")) {
            setProgress(1);
        } else if (line.startsWith("Bukkit plugins (")) {
            Matcher matcher = PLUGIN_COUNT.matcher(line);
            if (matcher.find()) pluginCount = Integer.parseInt(matcher.group(1));
        } else if (line.startsWith("Starting minecraft server version")) {
            setProgress(2);
        } else if (line.contains("Starting Minecraft server on")) {
            setProgress(3);
        } else if (line.contains("libraries... please wait")) {
            setProgress(4);
        } else if (line.startsWith("Loading server plugin")) {
            setProgress(5);
        } else if (line.startsWith("Preparing level")) {
            setProgress(6);
        } else if (line.startsWith("Preparing start region")) {
            setProgress(7);
        } else if (line.startsWith("Enabling ")) {
            enabledPlugins++;
            // 7 -> 9 over all plugins, 9 is reached with the last plugin
            setProgress(7 + (pluginCount > 0 ? Math.min(2, 2 * enabledPlugins / pluginCount) : 0));
        } else if (line.startsWith("Done preparing level")) {
            setProgress(9);
        }
    }

    private void setProgress(int newProgress) {
        if (newProgress <= progress) return;
        progress = newProgress;
        sendProgress(newProgress);
    }

    private Component generateBar(int progress) {
        return Component.text("⬛".repeat(Math.max(0, progress))).color(NamedTextColor.YELLOW)
                .append(Component.text("⬛".repeat(Math.max(0, 10 - progress))).color(NamedTextColor.DARK_GRAY));
    }

    private void sendProgress(int progress) {
        Component tc = generateBar(progress);
        for (Player cached : cachedPlayers) {
            cached.sendActionBar(tc);
        }
    }
}
