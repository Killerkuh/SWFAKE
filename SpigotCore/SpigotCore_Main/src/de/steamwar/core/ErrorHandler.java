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
import org.spigotmc.WatchdogThread;

import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

public class ErrorHandler extends Handler {

    private final long watchdogThreadId;

    public ErrorHandler() {
        Logger.getLogger("").addHandler(this);
        watchdogThreadId = WatchdogThread.instance.threadId();
    }

    void unregister() {
        Logger.getLogger("").removeHandler(this);
        ErrorLog.stop();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void publish(LogRecord logRecord) {
        if (logRecord.getLevel().intValue() < Level.WARNING.intValue()) return;
        if (logRecord.getThrown() == null && logRecord.getLevel().intValue() < Level.SEVERE.intValue()) return;
        if (watchdogThreadId == logRecord.getThreadID()) return;

        String message = logRecord.getMessage() != null ? logRecord.getMessage() : "";
        if (message.isEmpty() && logRecord.getThrown() == null) return;

        ErrorLog.report(new ErrorReport(logRecord.getLevel().getName(), logRecord.getLoggerName(), message, logRecord.getThrown()));
    }

    @Override
    public void flush() {
        //This is task of the database
    }

    @Override
    public void close() throws SecurityException {
        //Done in the database
    }
}
