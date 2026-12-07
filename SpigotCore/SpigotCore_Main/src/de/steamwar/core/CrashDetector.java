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

package de.steamwar.core;

import de.steamwar.sql.ErrorLog;
import de.steamwar.sql.ErrorReport;
import de.steamwar.sql.internal.Statement;
import org.bukkit.Bukkit;

import java.util.concurrent.atomic.AtomicLong;

public class CrashDetector {

    private static final long TIMEOUT = 20_000_000_000L;
    private final AtomicLong lastTick = new AtomicLong(Long.MAX_VALUE);
    private final AtomicLong lastMessage = new AtomicLong(Long.MAX_VALUE);
    private final Thread mainThread = Thread.currentThread();
    private final Thread watchdog;

    private boolean run = true;

    public CrashDetector() {
        Bukkit.getScheduler().runTaskTimer(Core.getInstance(), () -> {
            lastTick.set(System.nanoTime());
            lastMessage.set(System.nanoTime());
        }, 0, 1);
        watchdog = new Thread(this::run, "SteamWar Watchdog");
        watchdog.setDaemon(true);
        watchdog.start();
    }

    public void stop() {
        run = false;
        watchdog.interrupt();
    }

    public boolean onMainThread() {
        return Thread.currentThread() == mainThread;
    }

    private void run() {
        ErrorLog.init();
        while (run) {
            long curTime = System.nanoTime();
            if (curTime - 4 * TIMEOUT >= lastTick.get()) {
                ErrorLog.reportNow(new ErrorReport("SEVERE", "CrashDetector", "Server did not recover in " + ((curTime - lastTick.get()) / 1000000.0) + "ms, unclean server stop", null));
                hardStop();
            } else if (curTime - TIMEOUT > lastMessage.get()) {
                if (mainThread.isAlive()) {
                    ServerHangException hang = new ServerHangException(curTime - lastTick.get());
                    hang.setStackTrace(mainThread.getStackTrace());
                    ErrorLog.report(new ErrorReport("SEVERE", "CrashDetector", hang.getMessage(), hang));
                } else {
                    ErrorLog.reportNow(new ErrorReport("SEVERE", "CrashDetector", "Server thread already dead, unclean server stop, core enabled: " + Core.getInstance().isEnabled(), null));
                    hardStop();
                }
                lastMessage.set(curTime);
            }
            try {
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static class ServerHangException extends RuntimeException {

        private ServerHangException(long hangNanos) {
            super("Server hung for " + (hangNanos / 1000000.0) + "ms");
        }
    }

    private void hardStop() {
        if (Core.getInstance().isEnabled()) {
            Core.getInstance().onDisable();
        }
        Statement.closeAll();
        //System.exit(0); Does freeze, potential freezing issues: ConsoleRestoreHook, ApplicationShutdownHooks or DeleteOnExitHook
        Runtime.getRuntime().halt(0);
    }
}
