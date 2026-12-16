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

package de.steamwar.bausystem.features.slopwarp;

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
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.logging.Level;

/**
 * /tick slopwarp: runs a region forward in the SlopStone service and loads the result on request
 * (BauSystem/SLOPWARP.md). The region keeps ticking normally while the service works.
 */
@Linked
@AbstractSWCommand.PartOf(TPSSystem.TickBaseCommand.class)
public class Slopwarp extends SWCommand implements Enable, Disable {

    private static final String BOSSBAR = "Slopwarp";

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
    private BukkitTask pollTask;

    public Slopwarp() {
        super("");
    }

    @Override
    public void enable() {
        pollTask = Bukkit.getScheduler().runTaskTimer(BauSystem.getInstance(), this::poll, 20, 20);
    }

    @Override
    public void disable() {
        pollTask.cancel();
        jobs.values().forEach(this::removeBossbar);
        jobs.clear();
    }

    @Register(value = "slopwarp", description = "TICK_SLOPWARP_HELP")
    public void submit(@Validator Player player, @Mapper("slopwarpTicks") long ticks) {
        Region region = Region.getRegion(player.getLocation());
        if (region.getType().isGlobal() || region.getArea().isEmpty()) {
            BauSystem.MESSAGE.send("SLOPWARP_GLOBAL_REGION", player);
            return;
        }
        Job old = jobs.get(region.getID());
        if (old != null && old.state != State.DONE) {
            BauSystem.MESSAGE.send("SLOPWARP_ALREADY_RUNNING", player);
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
            send(job.owner, "SLOPWARP_SUBMITTED", ticks);
        });
    }

    @Register(value = {"slopwarp", "load"}, description = "TICK_SLOPWARP_LOAD_HELP")
    public void load(@Validator Player player) {
        Job job = regionJob(player);
        if (job != null) load(player, job);
    }

    // Target of the [Load] button
    @Register(value = {"slopwarp", "load"}, noTabComplete = true)
    public void load(@Validator Player player, String id) {
        Job job = jobById(id);
        if (job == null) {
            BauSystem.MESSAGE.send("SLOPWARP_EXPIRED", player);
            return;
        }
        load(player, job);
    }

    @Register(value = {"slopwarp", "discard"}, description = "TICK_SLOPWARP_DISCARD_HELP")
    public void discard(@Validator Player player) {
        Job job = regionJob(player);
        if (job != null) discard(player, job);
    }

    // Target of the [Discard] button
    @Register(value = {"slopwarp", "discard"}, noTabComplete = true)
    public void discard(@Validator Player player, String id) {
        Job job = jobById(id);
        if (job == null) {
            BauSystem.MESSAGE.send("SLOPWARP_EXPIRED", player);
            return;
        }
        discard(player, job);
    }

    @Register(value = {"slopwarp", "cancel"}, description = "TICK_SLOPWARP_CANCEL_HELP")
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
                BauSystem.MESSAGE.send("SLOPWARP_NOT_RUNNING", player);
                return;
            }
            case LOADING -> {
                BauSystem.MESSAGE.send("SLOPWARP_LOADING", player);
                return;
            }
        }
        BauSystem.MESSAGE.send("SLOPWARP_CANCELLED", player);
    }

    @Mapper(value = "slopwarpTicks", local = true)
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

    /** Plain numbers or with a k (thousand) or M (million) suffix, null if invalid */
    static Long parseTicks(String s) {
        long factor = 1;
        String digits = s;
        if (s.endsWith("k") || s.endsWith("K")) {
            factor = 1_000;
            digits = s.substring(0, s.length() - 1);
        } else if (s.endsWith("M") || s.endsWith("m")) {
            factor = 1_000_000;
            digits = s.substring(0, s.length() - 1);
        }
        if (digits.isEmpty() || digits.length() > 12 || !digits.chars().allMatch(c -> c >= '0' && c <= '9')) return null;
        long ticks = Long.parseLong(digits) * factor;
        return ticks > 0 ? ticks : null;
    }

    private void load(Player player, Job job) {
        switch (job.state) {
            case SUBMITTING, RUNNING -> BauSystem.MESSAGE.send("SLOPWARP_STILL_RUNNING", player);
            case LOADING -> BauSystem.MESSAGE.send("SLOPWARP_LOADING", player);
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
                        send(loader, "SLOPWARP_EXPIRED");
                        return;
                    }
                    try {
                        SnapshotLoader.load(job.level, box(job.region), result.get().snapshot());
                    } catch (RuntimeException e) {
                        Bukkit.getLogger().log(Level.WARNING, "Could not load a slopwarp result", e);
                        send(loader, "SLOPWARP_LOAD_FAILED", e.getMessage());
                        return;
                    }
                    send(loader, "SLOPWARP_LOADED", result.get().ticksRun());
                });
            }
        }
    }

    private void discard(Player player, Job job) {
        switch (job.state) {
            case SUBMITTING, RUNNING -> BauSystem.MESSAGE.send("SLOPWARP_STILL_RUNNING", player);
            case LOADING -> BauSystem.MESSAGE.send("SLOPWARP_LOADING", player);
            case DONE -> {
                discard(job);
                BauSystem.MESSAGE.send("SLOPWARP_DISCARDED", player);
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
            if (error != null) Bukkit.getLogger().log(Level.INFO, "Could not cancel slopwarp job " + job.id + ": " + error.getMessage());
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
                    sendError(job.owner, error);
                } else if (status.isEmpty()) {
                    end(job);
                    send(job.owner, "SLOPWARP_LOST");
                } else if (status.get().state() == SlopstoneClient.STATE_FAILED) {
                    end(job);
                    send(job.owner, "SLOPWARP_FAILED", status.get().error());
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

    private void updateBossbar(Job job, SlopstoneClient.Status status) {
        Player player = Bukkit.getPlayer(job.owner);
        if (player == null) return;
        BauSystemBossbar bossbar = BossBarService.instance.get(player, job.region, BOSSBAR);
        bossbar.setColor(BarColor.YELLOW);
        bossbar.setTitle(BauSystem.MESSAGE.parse("SLOPWARP_BOSSBAR", player, status.ticksDone(), status.ticksTotal()));
        bossbar.setProgress(status.ticksTotal() <= 0 ? 0 : Math.clamp(status.ticksDone() / (double) status.ticksTotal(), 0, 1));
    }

    private void removeBossbar(Job job) {
        Player player = Bukkit.getPlayer(job.owner);
        if (player != null) BossBarService.instance.remove(player, job.region, BOSSBAR);
    }

    private void sendDone(Job job) {
        Player player = Bukkit.getPlayer(job.owner);
        if (player == null) return;
        TextComponent message = BauSystem.MESSAGE.parseToComponent("SLOPWARP_DONE", true, player, job.ticks);
        message.addExtra(" ");
        message.addExtra(button(player, "SLOPWARP_LOAD", "SLOPWARP_LOAD_HOVER", "/tick slopwarp load " + job.id));
        message.addExtra(" ");
        message.addExtra(button(player, "SLOPWARP_DISCARD", "SLOPWARP_DISCARD_HOVER", "/tick slopwarp discard " + job.id));
        player.spigot().sendMessage(message);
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
            BauSystem.MESSAGE.send("SLOPWARP_GLOBAL_REGION", player);
            return null;
        }
        Job job = jobs.get(region.getID());
        if (job == null) BauSystem.MESSAGE.send("SLOPWARP_NO_JOB", player);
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

    private static void send(UUID playerId, String message, Object... params) {
        Player player = Bukkit.getPlayer(playerId);
        if (player != null) BauSystem.MESSAGE.send(message, player, params);
    }

    private static void sendError(UUID playerId, IOException error) {
        if (error instanceof SlopstoneClient.ServiceException) {
            send(playerId, "SLOPWARP_SERVICE_ERROR", error.getMessage());
        } else {
            Bukkit.getLogger().log(Level.INFO, "SlopStone service not reachable: " + error);
            send(playerId, "SLOPWARP_UNREACHABLE");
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
