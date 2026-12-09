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

package de.steamwar.fightsystem.commands;

import de.steamwar.command.PreviousArguments;
import de.steamwar.command.TypeMapper;
import de.steamwar.fightsystem.Config;
import de.steamwar.fightsystem.FightSystem;
import de.steamwar.fightsystem.record.ScrubbableReplay;
import de.steamwar.fightsystem.states.FightState;
import de.steamwar.linkage.Linked;
import de.steamwar.sql.SteamwarUser;
import de.steamwar.sql.UserPerm;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.Collection;
import java.util.List;
import java.util.Locale;

@Linked
public class ScrubCommand extends FightSWCommand {

    private static final List<String> SPEED_SUGGESTIONS = List.of("-4", "-2", "-1", "-0.5", "0", "0.25", "0.5", "1", "2", "4", "8");
    private static final List<String> SEEK_SUGGESTIONS = List.of("start", "end", "-30s", "-10s", "-5s", "+5s", "+10s", "+30s", "25%", "50%", "75%");
    private static final double[] SPEED_PRESETS = {-4.0, -2.0, -1.0, -0.5, 0.5, 1.0, 2.0, 4.0};
    private static final int[] PERCENT_PRESETS = {0, 25, 50, 75, 100};
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();

    public ScrubCommand() {
        super(Config.adminReplay(), FightState.All, "scrub");
    }

    @Override
    protected boolean hasPerm(Player player, SteamwarUser user) {
        return user.hasPerm(UserPerm.MODERATION);
    }

    @Register(description = "SCRUB_HELP")
    public void controls(@Validator Player player) {
        ScrubbableReplay replay = ScrubbableReplay.current();
        if (replay == null) {
            return;
        }
        sendControlPanel(player, replay);
    }

    @Register(value = "pause", description = "SCRUB_PAUSE_HELP")
    public void pause(@Validator Player player) {
        ScrubbableReplay replay = ScrubbableReplay.current();
        if (replay == null) {
            return;
        }
        replay.togglePause();
    }

    @Register(value = "reverse", description = "SCRUB_REVERSE_HELP")
    public void reverse(@Validator Player player) {
        ScrubbableReplay replay = ScrubbableReplay.current();
        if (replay == null) {
            return;
        }
        replay.toggleReverse();
    }

    @Register(value = "speed", description = "SCRUB_SPEED_HELP")
    public void speed(@Validator Player player, @ErrorMessage("SCRUB_INVALID_SPEED") ScrubSpeed speed) {
        ScrubbableReplay replay = ScrubbableReplay.current();
        if (replay == null) {
            return;
        }
        replay.setSpeed(speed.value());
    }

    @Register(value = "seek", description = "SCRUB_SEEK_HELP")
    public void seek(@Validator Player player, @ErrorMessage("SCRUB_INVALID_SEEK") SeekTarget target) {
        ScrubbableReplay replay = ScrubbableReplay.current();
        if (replay == null) {
            return;
        }
        target.apply(replay);
    }

    @Register(value = "step", description = "SCRUB_STEP_HELP")
    public void step(@Validator Player player, @OptionalValue(value = "1", onlyUINIG = true) int ticks) {
        ScrubbableReplay replay = ScrubbableReplay.current();
        if (replay == null) {
            return;
        }
        replay.step(ticks);
    }

    @Register(value = "hotbar", description = "SCRUB_HOTBAR_HELP")
    public void hotbar(@Validator Player player) {
        ScrubbableReplay replay = ScrubbableReplay.current();
        if (replay == null) {
            return;
        }
        boolean enabled = replay.getHotbar().toggle(player);
        FightSystem.getMessage().send(enabled ? "SCRUB_HOTBAR_ON" : "SCRUB_HOTBAR_OFF", player);
    }

    private void sendControlPanel(Player player, ScrubbableReplay replay) {
        int current = replay.getCurrentTick();
        int total = Math.max(1, replay.getTotalTicks() - 1);

        String headerText = FightSystem.getMessage().parse(
                "SCRUB_CONTROLS_HEADER",
                player,
                ScrubbableReplay.formatTime(current),
                ScrubbableReplay.formatTime(total)
        );
        player.sendMessage(LEGACY.deserialize(headerText));

        Component transport = Component.empty()
                .append(button("[⏮]", NamedTextColor.GRAY, "/scrub seek start", msg(player, "SCRUB_JUMP_START")))
                .append(Component.space())
                .append(button("[«30s]", NamedTextColor.RED, "/scrub seek -30s", msg(player, "SCRUB_SEEK_OFFSET", "-30s")))
                .append(Component.space())
                .append(button("[‹10s]", NamedTextColor.RED, "/scrub seek -10s", msg(player, "SCRUB_SEEK_OFFSET", "-10s")))
                .append(Component.space())
                .append(button("[◀1t]", NamedTextColor.GOLD, "/scrub step -1", msg(player, "SCRUB_STEP_OFFSET", "-1")))
                .append(Component.space())
                .append(button(replay.isPaused() ? "[▶]" : "[⏸]", NamedTextColor.YELLOW, "/scrub pause", msg(player, "SCRUB_TOGGLE_PAUSE")))
                .append(Component.space())
                .append(button("[1t▶]", NamedTextColor.GOLD, "/scrub step 1", msg(player, "SCRUB_STEP_OFFSET", "+1")))
                .append(Component.space())
                .append(button("[10s›]", NamedTextColor.GREEN, "/scrub seek +10s", msg(player, "SCRUB_SEEK_OFFSET", "+10s")))
                .append(Component.space())
                .append(button("[30s»]", NamedTextColor.GREEN, "/scrub seek +30s", msg(player, "SCRUB_SEEK_OFFSET", "+30s")))
                .append(Component.space())
                .append(button("[⏭]", NamedTextColor.GRAY, "/scrub seek end", msg(player, "SCRUB_JUMP_END")));
        player.sendMessage(transport);

        Component speeds = Component.empty();
        for (int i = 0; i < SPEED_PRESETS.length; i++) {
            double preset = SPEED_PRESETS[i];
            if (i > 0) {
                speeds = speeds.append(Component.space());
            }
            boolean active = Math.abs(replay.getSpeed() - preset) < 0.01;
            String label = ScrubbableReplay.formatSpeed(preset);
            NamedTextColor color = active ? NamedTextColor.YELLOW : (preset < 0 ? NamedTextColor.RED : NamedTextColor.AQUA);
            Component btn = button("[" + label + "]", color, "/scrub speed " + (preset == Math.rint(preset) ? (int) preset : preset), msg(player, "SCRUB_SET_SPEED", label));
            if (active) {
                btn = btn.decorate(TextDecoration.BOLD);
            }
            speeds = speeds.append(btn);
        }
        player.sendMessage(speeds);

        Component timeline = Component.empty();
        for (int i = 0; i < PERCENT_PRESETS.length; i++) {
            int pct = PERCENT_PRESETS[i];
            if (i > 0) {
                timeline = timeline.append(Component.space());
            }
            timeline = timeline.append(button("[" + pct + "%]", NamedTextColor.GRAY, "/scrub seek " + pct + "%", msg(player, "SCRUB_JUMP_PERCENT", pct)));
        }
        timeline = timeline.append(Component.space())
                .append(button("[" + msg(player, "SCRUB_HOTBAR_BUTTON") + "]", replay.getHotbar().isEnabled(player) ? NamedTextColor.YELLOW : NamedTextColor.GRAY, "/scrub hotbar", msg(player, "SCRUB_HOTBAR_TOGGLE")));
        player.sendMessage(timeline);
    }

    private Component button(String label, NamedTextColor color, String command, String hover) {
        return Component.text(label, color)
                .clickEvent(ClickEvent.runCommand(command))
                .hoverEvent(HoverEvent.showText(Component.text(hover, NamedTextColor.GRAY)));
    }

    private String msg(Player player, String key, Object... params) {
        return FightSystem.getMessage().parse(key, player, params);
    }

    @ClassMapper(value = ScrubSpeed.class, local = true)
    public TypeMapper<ScrubSpeed> speedMapper() {
        return new TypeMapper<>() {
            @Override
            public ScrubSpeed map(CommandSender sender, PreviousArguments previousArguments, String input) {
                String trimmed = input.toLowerCase(Locale.ROOT);
                if (trimmed.endsWith("x")) {
                    trimmed = trimmed.substring(0, trimmed.length() - 1);
                }
                try {
                    double parsed = Double.parseDouble(trimmed);
                    if (!Double.isFinite(parsed) || parsed < ScrubbableReplay.MIN_SPEED || parsed > ScrubbableReplay.MAX_SPEED) {
                        return null;
                    }
                    return new ScrubSpeed(parsed);
                } catch (NumberFormatException e) {
                    return null;
                }
            }

            @Override
            public Collection<String> tabCompletes(CommandSender sender, PreviousArguments previousArguments, String input) {
                return SPEED_SUGGESTIONS;
            }
        };
    }

    @ClassMapper(value = SeekTarget.class, local = true)
    public TypeMapper<SeekTarget> seekMapper() {
        return new TypeMapper<>() {
            @Override
            public SeekTarget map(CommandSender sender, PreviousArguments previousArguments, String input) {
                return parseSeekTarget(input);
            }

            @Override
            public Collection<String> tabCompletes(CommandSender sender, PreviousArguments previousArguments, String input) {
                return SEEK_SUGGESTIONS;
            }
        };
    }

    static SeekTarget parseSeekTarget(String raw) {
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        String input = raw.trim().toLowerCase(Locale.ROOT);

        if (input.equals("start")) {
            return new SeekTarget(SeekKind.ABSOLUTE_TICK, 0);
        }
        if (input.equals("end")) {
            return new SeekTarget(SeekKind.END, 0);
        }

        if (input.endsWith("%")) {
            String numberPart = input.substring(0, input.length() - 1);
            try {
                double percent = Double.parseDouble(numberPart);
                if (Double.isNaN(percent) || percent < 0.0 || percent > 100.0) {
                    return null;
                }
                return new SeekTarget(SeekKind.PERCENT, percent);
            } catch (NumberFormatException e) {
                return null;
            }
        }

        if (input.contains(":")) {
            String[] parts = input.split(":", -1);
            if (parts.length != 2) {
                return null;
            }
            try {
                int minutes = Integer.parseInt(parts[0]);
                double seconds = Double.parseDouble(parts[1]);
                if (minutes < 0 || seconds < 0 || !Double.isFinite(seconds)) {
                    return null;
                }
                double totalTicks = (minutes * 60.0 + seconds) * 20.0;
                if (totalTicks > Integer.MAX_VALUE) {
                    return null;
                }
                return new SeekTarget(SeekKind.ABSOLUTE_TICK, (int) Math.round(totalTicks));
            } catch (NumberFormatException e) {
                return null;
            }
        }

        boolean relative = input.startsWith("+") || input.startsWith("-");
        int multiplier = 20;
        String numberPart = input;
        if (input.endsWith("t")) {
            multiplier = 1;
            numberPart = input.substring(0, input.length() - 1);
        } else if (input.endsWith("s")) {
            multiplier = 20;
            numberPart = input.substring(0, input.length() - 1);
        } else if (input.endsWith("m")) {
            multiplier = 1200;
            numberPart = input.substring(0, input.length() - 1);
        }

        try {
            double value = Double.parseDouble(numberPart);
            if (!Double.isFinite(value)) {
                return null;
            }
            double scaled = value * multiplier;
            if (scaled < Integer.MIN_VALUE || scaled > Integer.MAX_VALUE) {
                return null;
            }
            int ticks = (int) Math.round(scaled);
            if (!relative && ticks < 0) {
                return null;
            }
            return new SeekTarget(relative ? SeekKind.RELATIVE_TICK : SeekKind.ABSOLUTE_TICK, ticks);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public record ScrubSpeed(double value) {
    }

    public enum SeekKind {
        ABSOLUTE_TICK,
        RELATIVE_TICK,
        PERCENT,
        END
    }

    public record SeekTarget(SeekKind kind, double value) {

        void apply(ScrubbableReplay replay) {
            switch (kind) {
                case ABSOLUTE_TICK -> replay.seekTo((int) Math.round(value));
                case RELATIVE_TICK -> replay.seekRelative((int) Math.round(value));
                case PERCENT -> {
                    int maxTick = Math.max(0, replay.getTotalTicks() - 1);
                    replay.seekTo((int) Math.round((value / 100.0) * maxTick));
                }
                case END -> replay.seekTo(Math.max(0, replay.getTotalTicks() - 1));
            }
        }
    }
}
