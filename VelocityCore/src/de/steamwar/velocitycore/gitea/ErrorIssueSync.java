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

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import de.steamwar.sql.ErrorGroup;
import de.steamwar.sql.ErrorIssue;
import de.steamwar.sql.ErrorStatus;
import de.steamwar.velocitycore.VelocityCore;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.regex.Pattern;

/**
 * Syncs error groups with Gitea issues in both directions:
 * <ul>
 *     <li>Open error groups without issue get an issue with the configured label.</li>
 *     <li>The body of an open issue follows the count and newest occurrences of its group, at most every {@link #BODY_UPDATE_INTERVAL}.</li>
 *     <li>A closed issue resolves its group. If a comment since the last reopen contains the {@code //ignore} command, the group is ignored instead.</li>
 *     <li>A reopened issue reopens its group.</li>
 *     <li>A resolved group that occurs again after {@link #DEPLOY_DELAY} reopens its issue.</li>
 * </ul>
 */
public class ErrorIssueSync {

    private static final int PAGE_SIZE = 50;
    private static final int NEW_ISSUES_PER_RUN = 10;
    private static final int EVENTS_PER_ISSUE = 5;
    /**
     * Only groups that occurred within this window get a new issue, so old groups don't flood the issue tracker.
     */
    private static final Duration NEW_ISSUE_WINDOW = Duration.ofDays(7);
    /**
     * Occurrences within this time after the issue was closed are expected, as the fix still has to be deployed.
     */
    private static final Duration DEPLOY_DELAY = Duration.ofDays(1);
    /**
     * Limits edits of the issue body, as Gitea keeps every version in the edit history.
     */
    private static final Duration BODY_UPDATE_INTERVAL = Duration.ofMinutes(10);
    private static final Pattern IGNORE_COMMAND = Pattern.compile("^\\s*//ignore\\b", Pattern.MULTILINE);

    private final GiteaConfig config;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final AtomicBoolean running = new AtomicBoolean();
    private final Map<Integer, Instant> bodyChecked = new HashMap<>();
    private Long labelId;

    public ErrorIssueSync(GiteaConfig config) {
        this.config = config;
        VelocityCore.schedule(this::sync).delay(1, TimeUnit.MINUTES).repeat(1, TimeUnit.MINUTES).schedule();
    }

    private void sync() {
        if (!running.compareAndSet(false, true)) return;

        try {
            if (labelId == null) {
                labelId = findLabel();
            }
            syncStatus();
            createIssues();
        } catch (IOException e) {
            VelocityCore.getLogger().log(Level.WARNING, "Could not sync error groups with Gitea", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            running.set(false);
        }
    }

    private long findLabel() throws IOException, InterruptedException {
        for (int page = 1; ; page++) {
            JsonArray labels = list("/labels?limit=" + PAGE_SIZE + "&page=" + page);
            if (labels.isEmpty()) throw new IOException("Label " + config.getLabel() + " does not exist in " + config.getRepository());

            for (JsonElement label : labels) {
                if (label.getAsJsonObject().get("name").getAsString().equals(config.getLabel())) {
                    return label.getAsJsonObject().get("id").getAsLong();
                }
            }
        }
    }

    private void syncStatus() throws IOException, InterruptedException {
        Map<Integer, String> openIssues = openIssues();
        for (ErrorGroup group : ErrorIssue.withIssue()) {
            int number = group.getGiteaIssue();
            if (openIssues.containsKey(number)) {
                if (group.getStatus() != ErrorStatus.OPEN) {
                    ErrorIssue.reopen(group.getId());
                }
                updateBody(group, number, openIssues.get(number));
                continue;
            }
            bodyChecked.remove(group.getId());
            if (group.getStatus() != ErrorStatus.OPEN) continue;

            JsonElement response = request("GET", "/issues/" + number, null);
            if (response == null) {
                // Deleted issue, a new one is created if the group still occurs
                ErrorIssue.setIssue(group.getId(), null);
                continue;
            }

            JsonObject issue = response.getAsJsonObject();
            // Open issues without the label are not in openIssues
            if (!issue.get("state").getAsString().equals("closed")) continue;

            if (ignoreCommanded(number)) {
                ErrorIssue.ignore(group.getId());
                continue;
            }

            Instant deployed = OffsetDateTime.parse(issue.get("closed_at").getAsString()).toInstant().plus(DEPLOY_DELAY);
            if (group.getLastSeen().isAfter(deployed)) {
                reopenIssue(group, number);
            } else {
                ErrorIssue.resolve(group.getId(), deployed);
            }
        }
    }

    /**
     * @return the body of each open issue with the label, by number
     */
    private Map<Integer, String> openIssues() throws IOException, InterruptedException {
        Map<Integer, String> issues = new HashMap<>();
        String label = URLEncoder.encode(config.getLabel(), StandardCharsets.UTF_8);
        for (int page = 1; ; page++) {
            JsonArray response = list("/issues?state=open&type=issues&labels=" + label + "&limit=" + PAGE_SIZE + "&page=" + page);
            if (response.isEmpty()) return issues;

            for (JsonElement issue : response) {
                JsonObject object = issue.getAsJsonObject();
                issues.put(object.get("number").getAsInt(), object.get("body").getAsString());
            }
        }
    }

    /**
     * @return whether a comment since the last reopen of the issue contains the {@code //ignore} command
     */
    private boolean ignoreCommanded(int number) throws IOException, InterruptedException {
        boolean ignore = false;
        for (int page = 1; ; page++) {
            JsonArray timeline = list("/issues/" + number + "/timeline?limit=" + PAGE_SIZE + "&page=" + page);
            if (timeline.isEmpty()) return ignore;

            for (JsonElement element : timeline) {
                JsonObject event = element.getAsJsonObject();
                String type = event.get("type").getAsString();
                if (type.equals("reopen")) {
                    ignore = false;
                } else if (type.equals("comment") && event.get("body").isJsonPrimitive() && IGNORE_COMMAND.matcher(event.get("body").getAsString()).find()) {
                    ignore = true;
                }
            }
        }
    }

    /**
     * Rewrites the body if the group occurred since the last check and the body changed.
     */
    private void updateBody(ErrorGroup group, int number, String currentBody) throws IOException, InterruptedException {
        Instant now = Instant.now();
        Instant checked = bodyChecked.get(group.getId());
        if (checked != null && (group.getLastSeen().isBefore(checked) || checked.plus(BODY_UPDATE_INTERVAL).isAfter(now))) return;

        bodyChecked.put(group.getId(), now);
        String body = ErrorIssueBody.issue(group, ErrorIssue.events(group.getId(), EVENTS_PER_ISSUE));
        if (body.equals(currentBody)) return;

        JsonObject issue = new JsonObject();
        issue.addProperty("body", body);
        request("PATCH", "/issues/" + number, issue);
    }

    private void reopenIssue(ErrorGroup group, int number) throws IOException, InterruptedException {
        JsonObject state = new JsonObject();
        state.addProperty("state", "open");
        request("PATCH", "/issues/" + number, state);

        JsonObject comment = new JsonObject();
        comment.addProperty("body", ErrorIssueBody.reopened(group, ErrorIssue.events(group.getId(), EVENTS_PER_ISSUE)));
        request("POST", "/issues/" + number + "/comments", comment);
    }

    private void createIssues() throws IOException, InterruptedException {
        for (ErrorGroup group : ErrorIssue.withoutIssue(Instant.now().minus(NEW_ISSUE_WINDOW), NEW_ISSUES_PER_RUN)) {
            JsonArray labels = new JsonArray();
            labels.add(labelId);

            JsonObject issue = new JsonObject();
            issue.addProperty("title", ErrorIssueBody.title(group));
            issue.addProperty("body", ErrorIssueBody.issue(group, ErrorIssue.events(group.getId(), EVENTS_PER_ISSUE)));
            issue.add("labels", labels);

            int number = request("POST", "/issues", issue).getAsJsonObject().get("number").getAsInt();
            ErrorIssue.setIssue(group.getId(), number);
            bodyChecked.put(group.getId(), Instant.now());
        }
    }

    private JsonArray list(String path) throws IOException, InterruptedException {
        JsonElement response = request("GET", path, null);
        if (response == null) throw new IOException("GET " + path + " returned 404");
        // The timeline returns null instead of an empty array after its last page
        if (response.isJsonNull()) return new JsonArray();

        return response.getAsJsonArray();
    }

    /**
     * @return the response, or {@code null} if the resource does not exist
     */
    private JsonElement request(String method, String path, JsonElement body) throws IOException, InterruptedException {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(config.getUrl() + "/api/v1/repos/" + config.getRepository() + path))
                .timeout(Duration.ofSeconds(30))
                .header("Authorization", "token " + config.getToken())
                .header("Accept", "application/json");
        if (body == null) {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            builder.header("Content-Type", "application/json").method(method, HttpRequest.BodyPublishers.ofString(body.toString()));
        }

        HttpResponse<String> response = client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() == 404) return null;
        if (response.statusCode() / 100 != 2) throw new IOException(method + " " + path + " returned " + response.statusCode() + ": " + response.body());

        return JsonParser.parseString(response.body());
    }
}
