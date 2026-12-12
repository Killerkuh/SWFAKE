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

package de.steamwar.bausystem;

import de.steamwar.bausystem.config.BauServer;
import de.steamwar.bausystem.config.ConfigStore;
import de.steamwar.bausystem.features.gui.BauGUI;
import de.steamwar.bausystem.features.script.lua.SteamWarLuaPlugin;
import de.steamwar.bausystem.features.script.lua.libs.LuaLib;
import de.steamwar.bausystem.features.slaves.panzern.Panzern;
import de.steamwar.bausystem.features.slaves.panzern.PanzernAlgorithm;
import de.steamwar.bausystem.features.tracer.TraceManager;
import de.steamwar.bausystem.features.tracer.TraceRecorder;
import de.steamwar.bausystem.features.world.BauScoreboard;
import de.steamwar.bausystem.linkage.BauGuiItem;
import de.steamwar.bausystem.region.Point;
import de.steamwar.bausystem.region.Region;
import de.steamwar.bausystem.region.RegionSystem;
import de.steamwar.bausystem.utils.ScoreboardElement;
import de.steamwar.bausystem.utils.StderrLogger;
import de.steamwar.bausystem.utils.TickManager;
import de.steamwar.command.AbstractValidator;
import de.steamwar.command.SWCommandUtils;
import de.steamwar.core.CRIUSleepEvent;
import de.steamwar.core.Core;
import de.steamwar.core.WorldIdentifier;
import de.steamwar.core.worldedit.SteamEdit;
import de.steamwar.linkage.AbstractLinker;
import de.steamwar.linkage.SpigotLinker;
import de.steamwar.message.Message;
import de.steamwar.providers.BauServerInfo;
import lombok.Getter;
import org.bukkit.Bukkit;
import org.bukkit.GameRule;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.logging.Level;

public class BauSystem extends JavaPlugin implements Listener {

    // This should be treated as final!
    public static Message MESSAGE;
    public static final boolean DEV_SERVER = !System.getProperty("user.home").endsWith("minecraft");

    @Getter
    private static BauSystem instance;

    private SpigotLinker linker;
    private boolean regionsLoaded = false;
    private final StderrLogger stderrLogger = new StderrLogger();
    private PrintStream originalStderr;
    private PrintStream stderr;

    @Override
    public void onEnable() {
        // LOGGER
        fixLogging();

        MESSAGE = new Message("BauSystem", getClassLoader());

        instance = this;
        SWUtils.setBausystem(instance);

        RegionSystem.INSTANCE.load();
        regionsLoaded = true;

        SWCommandUtils.addValidator(Player.class, validator(Permission.BUILD));
        SWCommandUtils.addValidator(CommandSender.class, validator(Permission.BUILD));
        SWCommandUtils.addValidator("supervisor", validator(Permission.SUPERVISOR));
        SWCommandUtils.addValidator("owner", validator(Permission.OWNER));

        linker = new SpigotLinker(BauSystem.getInstance(), BauSystem.MESSAGE) {
            @Override
            protected void linkObject(Object any) {
                super.linkObject(any);
                if (any instanceof LuaLib) {
                    SteamWarLuaPlugin.add((LuaLib) any);
                }
                if (any instanceof ScoreboardElement) {
                    BauScoreboard.addElement((ScoreboardElement) any);
                }
                if (any instanceof BauGuiItem) {
                    BauGUI.addItem((BauGuiItem) any);
                }
                if (any instanceof PanzernAlgorithm) {
                    Panzern.add((PanzernAlgorithm) any);
                }
                // if (any instanceof BoundingBoxLoader) {
                //     ((BoundingBoxLoader) any).load();
                // }
            }
        };
        try {
            linker.addLinkableInstance(BauServer.getInstance());
            linker.link();
        } catch (AbstractLinker.LinkException e) {
            getLogger().log(Level.SEVERE, "Could not link a class.", e);
            Bukkit.shutdown();
            return;
        }

        TraceManager.instance.init();
        TraceRecorder.instance.init();

        SteamEdit.init();
        SteamEdit.ADJACENT_FILTERS = location -> {
            Region region = Region.getRegion(location);
            Region.Area area;
            if (region.getBuildArea().inRegion(location, true)) {
                area = region.getBuildArea();
            } else if (region.getTestblockArea().inRegion(location, true)) {
                area = region.getTestblockArea();
            } else {
                return SteamEdit.AdjacentFilter.ALWAYS;
            }
            Point min = area.getMinPoint(true);
            Point max = area.getMaxPoint(true);
            return new SteamEdit.BoxFilter(min.getX(), min.getY(), min.getZ(), max.getX(), max.getY(), max.getZ());
        };

        Bukkit.getWorlds().get(0).setGameRule(GameRule.SEND_COMMAND_FEEDBACK, false);

        String identifier = BauServerInfo.getOwnerUser().getUUID().toString().replace("-", "");
        WorldIdentifier.set("bau/" + Core.getVersion() + "/" + identifier);
    }

    @EventHandler
    public void onCRIUSleep(CRIUSleepEvent event) {
        RegionSystem.INSTANCE.save();
    }

    @Override
    public void onDisable() {
        // onEnable may have failed part way, so a failing step must not skip the ones after it.
        if (linker != null) {
            runDisableStep("unlink", () -> linker.unlink());
        }
        if (regionsLoaded) {
            runDisableStep("save the regions", () -> RegionSystem.INSTANCE.save());
        }
        runDisableStep("save the configs", () -> ConfigStore.saveAll());
        // Later writes must not load classes from the closed plugin class loader
        if (System.err == stderr) {
            System.setErr(originalStderr);
        }
        stderrLogger.logFinished(true);
    }

    private void runDisableStep(String step, Runnable runnable) {
        try {
            runnable.run();
        } catch (Exception | LinkageError e) {
            getLogger().log(Level.SEVERE, "Could not " + step + " while disabling", e);
        }
    }

    private <T extends CommandSender> AbstractValidator<T, ?> validator(Permission permission) {
        return (commandSender, object, messageSender) -> {
            if (commandSender instanceof Player) {
                if (permission.hasPermission((Player) commandSender)) {
                    return true;
                }
                messageSender.send("NO_PERMISSION");
                return false;
            }
            return true;
        };
    }

    private void fixLogging() {
        originalStderr = System.err;
        stderr = new PrintStream(stderrLogger, false, StandardCharsets.UTF_8);
        System.setErr(stderr);
        Bukkit.getScheduler().runTaskTimerAsynchronously(this, () -> stderrLogger.logFinished(false), 20, 20);
    }

    public static BukkitTask runTaskLater(Plugin plugin, Runnable runnable, long delay) {
        return new BukkitRunnable() {
            private int counter = 1;

            @Override
            public void run() {
                if (!TickManager.impl.isGameRunning()) return;
                if (counter >= delay) {
                    runnable.run();
                    cancel();
                    return;
                }
                counter++;
            }
        }.runTaskTimer(plugin, 0, 1);
    }

    public static BukkitTask runTaskTimer(Plugin plugin, Runnable runnable, long delay, long period) {
        return new BukkitRunnable() {
            private int counter = 1;
            private boolean first = true;

            @Override
            public void run() {
                if (!TickManager.impl.isGameRunning()) return;
                if (counter >= (first ? delay : period)) {
                    first = false;
                    runnable.run();
                    counter = 1;
                    return;
                }
                counter++;
            }
        }.runTaskTimer(plugin, 0, 1);
    }

    public static void runTaskTimer(Plugin plugin, Consumer<BukkitTask> consumer, long delay, long period) {
        AtomicReference<BukkitTask> task = new AtomicReference<>();
        task.set(runTaskTimer(plugin, () -> consumer.accept(task.get()), delay, period));
    }
}