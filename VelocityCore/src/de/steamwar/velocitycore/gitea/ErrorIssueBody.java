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

package de.steamwar.velocitycore.gitea;

import de.steamwar.sql.ErrorEvent;
import de.steamwar.sql.ErrorGroup;
import de.steamwar.sql.SteamwarUser;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Markdown of the Gitea issues for error groups. Contains everything needed to investigate the error without database access.
 */
public final class ErrorIssueBody {

    private static final int MAX_TITLE = 255;
    private static final int MAX_MESSAGE = 5000;
    private static final int MAX_STACK_TRACE = 20000;
    private static final int MAX_CONTEXT = 5000;
    private static final int MAX_CODE_LOCATIONS = 20;
    private static final Pattern STEAMWAR_FRAME = Pattern.compile("^\\s*at (de\\.steamwar\\..*)$", Pattern.MULTILINE);
    private static final Pattern BACKTICKS = Pattern.compile("`+");

    private ErrorIssueBody() {
    }

    public static String title(ErrorGroup group) {
        String title = group.getModule() == null ? group.getTitle() : "[" + group.getModule() + "] " + group.getTitle();
        return title.length() <= MAX_TITLE ? title : title.substring(0, MAX_TITLE);
    }

    public static String issue(ErrorGroup group, List<ErrorEvent> events) {
        StringBuilder body = new StringBuilder();
        body.append("Automatically created from error group ").append(group.getId()).append(", this description is updated while the error keeps occurring.\n\n")
                .append("Closing this issue with a merged pull request marks the group resolved, it is reopened if the error still occurs one day after closing. ")
                .append("Closing it without a merged pull request ignores the group.\n\n");

        body.append("## Error group\n\n")
                .append("| Field | Value |\n")
                .append("|---|---|\n")
                .append(row("Title", group.getTitle()))
                .append(row("Exception", group.getExceptionClass()))
                .append(row("Module", group.getModule()))
                .append(row("Occurrences", String.valueOf(group.getCount())))
                .append(row("First seen", group.getFirstSeen().toString()))
                .append(row("Last seen", group.getLastSeen().toString()))
                .append(row("Fingerprint", group.getFingerprint()))
                .append(row("ErrorGroupId", String.valueOf(group.getId())))
                .append('\n');

        appendDetails(body, group, events);
        return body.toString();
    }

    public static String reopened(ErrorGroup group, List<ErrorEvent> events) {
        StringBuilder body = new StringBuilder();
        body.append("The error occurred again more than one day after this issue was closed, so the fix did not work or the error came back.\n\n")
                .append("Occurrences in total: ").append(group.getCount()).append(", last seen: ").append(group.getLastSeen()).append("\n\n");

        appendDetails(body, group, events);
        return body.toString();
    }

    private static void appendDetails(StringBuilder body, ErrorGroup group, List<ErrorEvent> events) {
        if (events.isEmpty()) {
            body.append("No sampled occurrences are stored for this group.\n");
            return;
        }

        body.append("## Affected (newest ").append(events.size()).append(" occurrences)\n\n")
                .append("- Servers: ").append(summary(events, ErrorEvent::getServer)).append('\n')
                .append("- Versions: ").append(summary(events, ErrorEvent::getVersion)).append('\n')
                .append("- Sources: ").append(summary(events, event -> event.getSource().name())).append('\n')
                .append("- Loggers: ").append(summary(events, ErrorEvent::getLogger)).append("\n\n");

        List<String> locations = codeLocations(events.get(0).getStackTrace());
        if (!locations.isEmpty()) {
            body.append("## SteamWar code locations\n\n")
                    .append("Frames of the newest stack trace inside `de.steamwar`, innermost first:\n\n")
                    .append(codeBlock(String.join("\n", locations), ""));
        }

        body.append("## Occurrences\n\n");
        for (int i = 0; i < events.size(); i++) {
            ErrorEvent event = events.get(i);
            if (i == 0) {
                body.append("### Newest: ").append(event.getTime()).append(" on ").append(inlineCode(event.getServer())).append("\n\n");
                appendEvent(body, event);
            } else {
                body.append("<details>\n<summary>").append(event.getTime()).append(" on ").append(escapeHtml(event.getServer())).append("</summary>\n\n");
                appendEvent(body, event);
                body.append("</details>\n\n");
            }
        }

        body.append("## Investigate further\n\n")
                .append("The database keeps the newest 50 occurrences of each group for 30 days:\n\n")
                .append(codeBlock("SELECT * FROM ErrorEvent WHERE ErrorGroupId = " + group.getId() + " ORDER BY Time DESC;", "sql"));
    }

    private static void appendEvent(StringBuilder body, ErrorEvent event) {
        body.append("| Field | Value |\n")
                .append("|---|---|\n")
                .append(row("Time", event.getTime().toString()))
                .append(row("Source", event.getSource().name()))
                .append(row("Server", event.getServer()))
                .append(row("Version", event.getVersion()))
                .append(row("Level", event.getLevel()))
                .append(row("Logger", event.getLogger()))
                .append(row("Thread", event.getThread()))
                .append(row("User", user(event.getUser())))
                .append(row("Players online", event.getPlayerCount() == null ? null : event.getPlayerCount().toString()))
                .append(row("TPS", event.getTps() == null ? null : String.format("%.2f", event.getTps())))
                .append('\n');

        body.append("Message:\n\n").append(codeBlock(truncate(event.getMessage(), MAX_MESSAGE), ""));
        if (!event.getStackTrace().isEmpty()) {
            body.append("Stack trace:\n\n").append(codeBlock(truncate(event.getStackTrace(), MAX_STACK_TRACE), "java"));
        }
        body.append("Context:\n\n").append(codeBlock(truncate(event.getContext(), MAX_CONTEXT), "json"));
    }

    private static String user(Integer id) {
        if (id == null) return null;

        SteamwarUser user = SteamwarUser.byId(id);
        return user == null ? "UserId " + id : user.getUserName() + " (UserId " + id + ")";
    }

    private static String summary(List<ErrorEvent> events, Function<ErrorEvent, String> property) {
        Map<String, Long> counts = events.stream()
                .collect(Collectors.groupingBy(event -> String.valueOf(property.apply(event)), TreeMap::new, Collectors.counting()));
        return counts.entrySet().stream()
                .map(entry -> inlineCode(entry.getKey()) + " (" + entry.getValue() + ")")
                .collect(Collectors.joining(", "));
    }

    private static List<String> codeLocations(String stackTrace) {
        Matcher matcher = STEAMWAR_FRAME.matcher(stackTrace);
        return matcher.results()
                .map(result -> result.group(1).trim())
                .distinct()
                .limit(MAX_CODE_LOCATIONS)
                .collect(Collectors.toList());
    }

    private static String row(String field, String value) {
        return "| " + field + " | " + (value == null ? "-" : inlineCode(value)) + " |\n";
    }

    /**
     * Code spans keep user content from being rendered as markdown or mentions.
     */
    private static String inlineCode(String text) {
        String fence = "`".repeat(longestBacktickRun(text) + 1);
        String padding = text.startsWith("`") || text.endsWith("`") ? " " : "";
        return fence + padding + text.replace("|", "\\|").replace('\n', ' ') + padding + fence;
    }

    private static String codeBlock(String text, String language) {
        String fence = "`".repeat(Math.max(3, longestBacktickRun(text) + 1));
        return fence + language + "\n" + text + (text.endsWith("\n") ? "" : "\n") + fence + "\n\n";
    }

    private static int longestBacktickRun(String text) {
        return BACKTICKS.matcher(text).results().mapToInt(result -> result.group().length()).max().orElse(0);
    }

    private static String escapeHtml(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static String truncate(String text, int length) {
        if (text.length() <= length) return text;

        String marker = "\n... truncated " + (text.length() - length) + " characters";
        return text.substring(0, Math.max(0, length - marker.length())) + marker;
    }
}
