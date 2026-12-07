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

package de.steamwar.velocitycore;

import de.steamwar.sql.SWException;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.AbstractConfiguration;
import org.apache.logging.log4j.core.config.Property;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.util.List;
import java.util.regex.Pattern;

public class ErrorLogger extends AbstractAppender {

    private static final String STDERR_LOGGER = "com.velocitypowered.proxy.console.VelocityConsole";
    private static final Pattern STACK_TRACE_LINE = Pattern.compile("^\\s*(at |\\.\\.\\. \\d+ more|Caused by: |Suppressed: )");
    private volatile long pausedUntil = 0;

    ErrorLogger() {
        super("SW ErrorLogger", null, null, true, Property.EMPTY_ARRAY);
        start();

        LoggerContext context = (LoggerContext) LogManager.getContext(false);
        context.getConfiguration().addAppender(this);
        context.getRootLogger().addAppender(this);
        context.updateLoggers();
    }

    void unregister() {
        LoggerContext context = (LoggerContext) LogManager.getContext(false);
        ((AbstractConfiguration) context.getConfiguration()).removeAppender(getName());
        context.getRootLogger().removeAppender(this);
        context.updateLoggers();
    }

    @Override
    public void append(LogEvent event) {
        if (event.getLevel().intLevel() > Level.WARN.intLevel()) return;
        if (event.getThrown() == null && event.getLevel().intLevel() > Level.ERROR.intLevel()) return;
        if (System.currentTimeMillis() < pausedUntil) return;

        String message = event.getMessage().getFormattedMessage();
        // Velocity redirects System.err line by line to this logger, so printed stack traces would become one row per line
        if (STDERR_LOGGER.equals(event.getLoggerName()) && STACK_TRACE_LINE.matcher(message).find()) return;

        for (String reason : filteredMessages) {
            if (message.contains(reason)) return;
        }

        ByteArrayOutputStream stacktraceOutput = new ByteArrayOutputStream();
        if (event.getThrown() != null)
            event.getThrown().printStackTrace(new PrintStream(stacktraceOutput));
        String stacktrace = stacktraceOutput.toString();
        for (String reason : filteredStacktraces) {
            if (stacktrace.contains(reason)) return;
        }

        try {
            SWException.logError(message, stacktrace);
        } catch (Exception e) {
            // INFO is not appended to the database, so this cannot loop back here
            pausedUntil = System.currentTimeMillis() + 30_000;
            LogManager.getLogger(ErrorLogger.class).info("Could not log error in database, pausing database error logging for 30s", e);
        }
    }

    private static final List<String> filteredMessages = List.of(
            "read timed out",
            "disconnected while connecting to Lobby"
    );
    private static final List<String> filteredStacktraces = List.of(
            "ErrorLogger",
            "Connection reset by peer"
    );
}
