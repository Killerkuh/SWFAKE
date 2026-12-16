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

package de.steamwar.bausystem.features.transwarp;

import de.steamwar.bausystem.BauSystem;
import de.steamwar.bausystem.features.tpslimit.TPSSystem;
import de.steamwar.bausystem.region.Point;
import de.steamwar.bausystem.region.Region;
import de.steamwar.bausystem.utils.bossbar.BauSystemBossbar;
import de.steamwar.bausystem.utils.bossbar.BossBarService;
import de.steamwar.command.AbstractSWCommand;
import de.steamwar.command.PreviousArguments;
import de.steamwar.command.SWCommand;
import de.steamwar.command.TypeMapper;
import de.steamwar.linkage.Linked;
import de.steamwar.linkage.api.Disable;
import de.steamwar.linkage.api.Enable;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.bukkit.Bukkit;
import org.bukkit.boss.BarColor;
import org.bukkit.command.CommandSender;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.logging.Level;

/**
 * /tick transwarp: runs a region forward in the SlopStone service and loads the result on request
 * (TRANSWARP.md). The region keeps ticking normally while the service works.
 */
@Linked
@AbstractSWCommand.PartOf(TPSSystem.TickBaseCommand.class)
public class Transwarp extends SWCommand implements Enable, Disable {

    private static final String BOSSBAR = "Transwarp";

    private enum State {
        SUBMITTING,
        RUNNING,
        DONE,
        LOADING
    }

    private static final class Job {

        private final Region region;
        private final ServerLevel level;
        private final UUID owner;
        private final long ticks;
        // The service's job id, null while submitting
        private UUID id;
        private State state = State.SUBMITTING;
        private boolean cancelled;
        private boolean polling;

        private Job(Region region, ServerLevel level, UUID owner, long ticks) {
            this.region = region;
            this.level = level;
            this.owner = owner;
            this.ticks = ticks;
        }
    }

    // One job per region, by region id. Only touched on the main thread.
    private final Map<UUID, Job> jobs = new HashMap<>();
    private static final long POLL_INTERVAL_NANOS = 500_000_000L;

    private BukkitTask pollTask;
    // Polls by real time: the timer runs every tick, so polling every n ticks would go faster on high TPS
    private long lastPoll = System.nanoTime();

    public Transwarp() {
        super("");
    }

    @Override
    public void enable() {
        pollTask = Bukkit.getScheduler().runTaskTimer(BauSystem.getInstance(), () -> {
            long now = System.nanoTime();
            if (now - lastPoll < POLL_INTERVAL_NANOS) return;
            lastPoll = now;
            poll();
        }, 1, 1);
    }

    @Override
    public void disable() {
        pollTask.cancel();
        jobs.values().forEach(this::removeBossbar);
        jobs.clear();
    }

    @Register(value = "transwarp", description = "TICK_TRANSWARP_HELP")
    public void submit(@Validator Player player, @Mapper("transwarpTicks") long ticks) {
        Region region = Region.getRegion(player.getLocation());
        if (region.getType().isGlobal() || region.getArea().isEmpty()) {
            BauSystem.MESSAGE.send("TRANSWARP_GLOBAL_REGION", player);
            return;
        }
        Job old = jobs.get(region.getID());
        if (old != null && old.state != State.DONE) {
            BauSystem.MESSAGE.send("TRANSWARP_ALREADY_RUNNING", player);
            return;
        }

        ServerLevel level = ((CraftWorld) player.getWorld()).getHandle();
        BoundingBox box = box(region);
        SnapshotCapture.Refusal refusal = SnapshotCapture.refusal(level, box);
        if (refusal != null) {
            BauSystem.MESSAGE.send(refusal.message(), player, refusal.params());
            return;
        }
        if (old != null) discard(old);

        // Commands run between two ticks, so this is a tick boundary
        Snapshot snapshot = SnapshotCapture.capture(level, box);
        Job job = new Job(region, level, player.getUniqueId(), ticks);
        jobs.put(region.getID(), job);
        request(() -> SlopstoneClient.submit(ticks, snapshot), (id, error) -> {
            if (error != null) {
                jobs.remove(region.getID(), job);
                sendError(job.owner, error);
                return;
            }
            job.id = id;
            if (job.cancelled) {
                cancelInService(job);
                return;
            }
            job.state = State.RUNNING;
            sendPlot(job, "TRANSWARP_SUBMITTED", formatTicks(ticks));
        });
    }

    @Register(value = {"transwarp", "load"}, description = "TICK_TRANSWARP_LOAD_HELP")
    public void load(@Validator Player player) {
        Job job = regionJob(player);
        if (job != null) load(player, job);
    }

    // Target of the [Load] button
    @Register(value = {"transwarp", "load"}, noTabComplete = true)
    public void load(@Validator Player player, String id) {
        Job job = jobById(id);
        if (job == null) {
            BauSystem.MESSAGE.send("TRANSWARP_EXPIRED", player);
            return;
        }
        load(player, job);
    }

    @Register(value = {"transwarp", "discard"}, description = "TICK_TRANSWARP_DISCARD_HELP")
    public void discard(@Validator Player player) {
        Job job = regionJob(player);
        if (job != null) discard(player, job);
    }

    // Target of the [Discard] button
    @Register(value = {"transwarp", "discard"}, noTabComplete = true)
    public void discard(@Validator Player player, String id) {
        Job job = jobById(id);
        if (job == null) {
            BauSystem.MESSAGE.send("TRANSWARP_EXPIRED", player);
            return;
        }
        discard(player, job);
    }

    @Register(value = {"transwarp", "cancel"}, description = "TICK_TRANSWARP_CANCEL_HELP")
    public void cancel(@Validator Player player) {
        Job job = regionJob(player);
        if (job == null) return;
        switch (job.state) {
            case SUBMITTING -> {
                // The id is not known yet, the submit callback cancels it
                job.cancelled = true;
                end(job);
            }
            case RUNNING -> {
                end(job);
                cancelInService(job);
            }
            case DONE -> {
                BauSystem.MESSAGE.send("TRANSWARP_NOT_RUNNING", player);
                return;
            }
            case LOADING -> {
                BauSystem.MESSAGE.send("TRANSWARP_LOADING", player);
                return;
            }
        }
        BauSystem.MESSAGE.send("TRANSWARP_CANCELLED", player);
    }

    @Mapper(value = "transwarpTicks", local = true)
    public TypeMapper<Long> ticksMapper() {
        return new TypeMapper<>() {
            @Override
            public Long map(CommandSender commandSender, String[] previousArguments, String s) {
                return parseTicks(s);
            }

            @Override
            public Collection<String> tabCompletes(CommandSender sender, PreviousArguments previousArguments, String s) {
                return List.of("100k", "1M", "4M");
            }
        };
    }

    /**
     * Plain numbers, or with a k (thousand) or M (million) suffix and digits after a dot as long as they give whole
     * ticks (2.55M, 12.345k), null if invalid
     */
    static Long parseTicks(String s) {
        long factor = 1;
        int maxDecimals = 0;
        String number = s;
        if (s.endsWith("k") || s.endsWith("K")) {
            factor = 1_000;
            maxDecimals = 3;
            number = s.substring(0, s.length() - 1);
        } else if (s.endsWith("M") || s.endsWith("m")) {
            factor = 1_000_000;
            maxDecimals = 6;
            number = s.substring(0, s.length() - 1);
        }
        String whole = number;
        String decimals = "";
        int dot = number.indexOf('.');
        if (dot >= 0) {
            whole = number.substring(0, dot);
            decimals = number.substring(dot + 1);
            if (decimals.isEmpty() || decimals.length() > maxDecimals || !isDigits(decimals)) return null;
            if (whole.isEmpty()) whole = "0";
        }
        if (!isDigits(whole) || whole.length() > 12) return null;
        long ticks = Long.parseLong(whole) * factor;
        if (!decimals.isEmpty()) {
            ticks += Long.parseLong(decimals) * (factor / (long) Math.pow(10, decimals.length()));
        }
        return ticks > 0 ? ticks : null;
    }

    private static boolean isDigits(String s) {
        return !s.isEmpty() && s.chars().allMatch(c -> c >= '0' && c <= '9');
    }

    /** 950, 12.5k, 2M, 2.5M: one digit after the dot at most, cut off rather than rounded so progress never shows more than is done */
    static String formatTicks(long ticks) {
        if (ticks < 1_000) return Long.toString(ticks);
        long unit = ticks < 1_000_000 ? 1_000 : 1_000_000;
        long tenths = ticks / (unit / 10);
        return (tenths / 10) + (tenths % 10 == 0 ? "" : "." + tenths % 10) + (unit == 1_000 ? "k" : "M");
    }

    private void load(Player player, Job job) {
        switch (job.state) {
            case SUBMITTING, RUNNING -> BauSystem.MESSAGE.send("TRANSWARP_STILL_RUNNING", player);
            case LOADING -> BauSystem.MESSAGE.send("TRANSWARP_LOADING", player);
            case DONE -> {
                job.state = State.LOADING;
                UUID loader = player.getUniqueId();
                request(() -> SlopstoneClient.fetch(job.id), (result, error) -> {
                    if (error != null) {
                        job.state = State.DONE;
                        sendError(loader, error);
                        return;
                    }
                    jobs.remove(job.region.getID(), job);
                    if (result.isEmpty()) {
                        send(loader, "TRANSWARP_EXPIRED");
                        return;
                    }
                    try {
                        SnapshotLoader.load(job.level, box(job.region), result.get().snapshot());
                    } catch (RuntimeException e) {
                        Bukkit.getLogger().log(Level.WARNING, "Could not load a transwarp result", e);
                        send(loader, "TRANSWARP_LOAD_FAILED", e.getMessage());
                        return;
                    }
                    send(loader, "TRANSWARP_LOADED", formatTicks(result.get().ticksRun()));
                });
            }
        }
    }

    private void discard(Player player, Job job) {
        switch (job.state) {
            case SUBMITTING, RUNNING -> BauSystem.MESSAGE.send("TRANSWARP_STILL_RUNNING", player);
            case LOADING -> BauSystem.MESSAGE.send("TRANSWARP_LOADING", player);
            case DONE -> {
                discard(job);
                BauSystem.MESSAGE.send("TRANSWARP_DISCARDED", player);
            }
        }
    }

    private void discard(Job job) {
        jobs.remove(job.region.getID(), job);
        cancelInService(job);
    }

    /** Removes the job and its result from the service, failures only matter to the log: the service drops it anyway */
    private void cancelInService(Job job) {
        request(() -> SlopstoneClient.cancel(job.id), (found, error) -> {
            if (error != null) Bukkit.getLogger().log(Level.INFO, "Could not cancel transwarp job " + job.id + ": " + error.getMessage());
        });
    }

    private void poll() {
        for (Job job : jobs.values()) {
            if (job.state != State.RUNNING || job.polling) continue;
            job.polling = true;
            request(() -> SlopstoneClient.status(job.id), (status, error) -> {
                job.polling = false;
                if (jobs.get(job.region.getID()) != job || job.state != State.RUNNING) return;
                if (error != null) {
                    end(job);
                    sendError(plot(job), error);
                } else if (status.isEmpty()) {
                    end(job);
                    sendPlot(job, "TRANSWARP_LOST");
                } else if (status.get().state() == SlopstoneClient.STATE_FAILED) {
                    end(job);
                    sendPlot(job, "TRANSWARP_FAILED", status.get().error());
                } else if (status.get().state() == SlopstoneClient.STATE_DONE) {
                    job.state = State.DONE;
                    removeBossbar(job);
                    sendDone(job);
                } else {
                    updateBossbar(job, status.get());
                }
            });
        }
    }

    private void end(Job job) {
        jobs.remove(job.region.getID(), job);
        removeBossbar(job);
    }

    // Every player gets the bar of the region, it shows while they are in it. Players joining later get it on the next poll.
    private void updateBossbar(Job job, SlopstoneClient.Status status) {
        double progress = status.ticksTotal() <= 0 ? 0 : Math.clamp(status.ticksDone() / (double) status.ticksTotal(), 0, 1);
        for (Player player : Bukkit.getOnlinePlayers()) {
            BauSystemBossbar bossbar = BossBarService.instance.get(player, job.region, BOSSBAR);
            bossbar.setColor(BarColor.YELLOW);
            if (status.state() == SlopstoneClient.STATE_QUEUED) {
                bossbar.setTitle(BauSystem.MESSAGE.parse("TRANSWARP_BOSSBAR_QUEUED", player, status.queuePosition()));
            } else {
                bossbar.setTitle(BauSystem.MESSAGE.parse("TRANSWARP_BOSSBAR", player, formatTicks(status.ticksDone()), formatTicks(status.ticksTotal())));
            }
            bossbar.setProgress(progress);
        }
    }

    private void removeBossbar(Job job) {
        for (Player player : Bukkit.getOnlinePlayers()) {
            BossBarService.instance.remove(player, job.region, BOSSBAR);
        }
    }

    private void sendDone(Job job) {
        for (Player player : plot(job)) {
            TextComponent message = BauSystem.MESSAGE.parseToComponent("TRANSWARP_DONE", true, player, formatTicks(job.ticks));
            message.addExtra(" ");
            message.addExtra(button(player, "TRANSWARP_LOAD", "TRANSWARP_LOAD_HOVER", "/tick transwarp load " + job.id));
            message.addExtra(" ");
            message.addExtra(button(player, "TRANSWARP_DISCARD", "TRANSWARP_DISCARD_HOVER", "/tick transwarp discard " + job.id));
            player.spigot().sendMessage(message);
        }
    }

    private static TextComponent button(Player player, String text, String hover, String command) {
        TextComponent button = new TextComponent(TextComponent.fromLegacyText(BauSystem.MESSAGE.parse(text, player)));
        button.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, TextComponent.fromLegacyText(BauSystem.MESSAGE.parse(hover, player))));
        button.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, command));
        return button;
    }

    private Job regionJob(Player player) {
        Region region = Region.getRegion(player.getLocation());
        if (region.getType().isGlobal()) {
            BauSystem.MESSAGE.send("TRANSWARP_GLOBAL_REGION", player);
            return null;
        }
        Job job = jobs.get(region.getID());
        if (job == null) BauSystem.MESSAGE.send("TRANSWARP_NO_JOB", player);
        return job;
    }

    private Job jobById(String id) {
        for (Job job : jobs.values()) {
            if (job.id != null && job.id.toString().equalsIgnoreCase(id)) return job;
        }
        return null;
    }

    private static BoundingBox box(Region region) {
        Point min = region.getArea().getMinPoint(false);
        Point max = region.getArea().getMaxPoint(false);
        return new BoundingBox(min.getX(), min.getY(), min.getZ(), max.getX(), max.getY(), max.getZ());
    }

    /** The players on the job's plot, and the player who started it wherever they are */
    private static List<Player> plot(Job job) {
        List<Player> players = new ArrayList<>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.getUniqueId().equals(job.owner) || Region.getRegion(player.getLocation()).getID().equals(job.region.getID())) {
                players.add(player);
            }
        }
        return players;
    }

    private static void sendPlot(Job job, String message, Object... params) {
        plot(job).forEach(player -> BauSystem.MESSAGE.send(message, player, params));
    }

    private static void send(UUID playerId, String message, Object... params) {
        Player player = Bukkit.getPlayer(playerId);
        if (player != null) BauSystem.MESSAGE.send(message, player, params);
    }

    private static void sendError(UUID playerId, IOException error) {
        Player player = Bukkit.getPlayer(playerId);
        sendError(player == null ? List.of() : List.of(player), error);
    }

    private static void sendError(Collection<Player> players, IOException error) {
        if (error instanceof SlopstoneClient.ServiceException) {
            players.forEach(player -> BauSystem.MESSAGE.send("TRANSWARP_SERVICE_ERROR", player, error.getMessage()));
        } else {
            Bukkit.getLogger().log(Level.INFO, "SlopStone service not reachable: " + error);
            players.forEach(player -> BauSystem.MESSAGE.send("TRANSWARP_UNREACHABLE", player));
        }
    }

    /** Runs a service request off the main thread and hands its result or error to the callback on the main thread */
    private static <T> void request(ServiceRequest<T> request, BiConsumer<T, IOException> callback) {
        BauSystem plugin = BauSystem.getInstance();
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            T result = null;
            IOException error = null;
            try {
                result = request.run();
            } catch (IOException e) {
                error = e;
            }
            T finalResult = result;
            IOException finalError = error;
            if (plugin.isEnabled()) Bukkit.getScheduler().runTask(plugin, () -> callback.accept(finalResult, finalError));
        });
    }

    @FunctionalInterface
    private interface ServiceRequest<T> {

        T run() throws IOException;
    }
}
