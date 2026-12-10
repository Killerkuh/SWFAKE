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

import de.steamwar.sql.ErrorLog;
import de.steamwar.sql.ErrorReport;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.AbstractConfiguration;
import org.apache.logging.log4j.core.config.Property;

import java.util.Set;
import java.util.regex.Pattern;

public class ErrorLogger extends AbstractAppender {

    private static final String STDERR_LOGGER = "com.velocitypowered.proxy.console.VelocityConsole";
    private static final Pattern STACK_TRACE_LINE = Pattern.compile("^\\s*(at |\\.\\.\\. \\d+ more|Caused by: |Suppressed: )");
    // Without a throwable these only report a single connection ending: read timeouts, kicks and disconnects while
    // switching servers. The player name is part of the message, so every player would open a new error group.
    private static final Set<String> CONNECTION_LOGGERS = Set.of(
            "com.velocitypowered.proxy.connection.MinecraftConnection",
            "com.velocitypowered.proxy.connection.client.ConnectedPlayer"
    );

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
        ErrorLog.stop();
    }

    @Override
    public void append(LogEvent event) {
        if (event.getLevel().intLevel() > Level.WARN.intLevel()) return;
        if (event.getThrown() == null && event.getLevel().intLevel() > Level.ERROR.intLevel()) return;
        if (event.getThrown() == null && CONNECTION_LOGGERS.contains(event.getLoggerName())) return;

        String message = event.getMessage().getFormattedMessage();
        // Velocity redirects System.err line by line to this logger, so printed stack traces would become one row per line
        if (STDERR_LOGGER.equals(event.getLoggerName()) && STACK_TRACE_LINE.matcher(message).find()) return;

        ErrorLog.report(new ErrorReport(event.getLevel().name(), event.getLoggerName(), message, event.getThrown()));
    }
}
