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

package de.steamwar.velocitycore.commands;

import com.velocitypowered.api.proxy.Player;
import de.steamwar.command.PreviousArguments;
import de.steamwar.command.SWCommand;
import de.steamwar.command.TypeMapper;
import de.steamwar.linkage.EventMode;
import de.steamwar.linkage.Linked;
import de.steamwar.messages.Chatter;
import de.steamwar.messages.Message;
import de.steamwar.messages.PlayerChatter;
import de.steamwar.sql.*;
import de.steamwar.velocitycore.ArenaMode;
import de.steamwar.velocitycore.ServerStarter;
import de.steamwar.velocitycore.VelocityCore;
import de.steamwar.velocitycore.inventory.SWAnvilInv;
import de.steamwar.velocitycore.inventory.SWInventory;
import de.steamwar.velocitycore.inventory.SWItem;
import de.steamwar.velocitycore.inventory.SWListInv;
import de.steamwar.velocitycore.inventory.SWStreamInv;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

@Linked
@EventMode(false)
public class ReplayCommand extends SWCommand {

    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final List<Duration> SINCE_PRESETS = List.of(Duration.ofDays(1), Duration.ofDays(7), Duration.ofDays(30), Duration.ofDays(365));
    private static final List<String> FILTER_KEYS = List.of("player:", "mode:", "since:", "until:");

    public ReplayCommand() {
        super("replay");
    }

    @Register(description = "REPLAY_ID_USAGE")
    public void genericCommand(PlayerChatter sender, int replayId, @StaticValue(value = {"", "-a"}, allowISE = true) @OptionalValue("") boolean isAdmin, @OptionalValue("") String optionalMap) {
        Fight fight = Fight.getById(replayId);

        if (fight == null) {
            sender.system("REPLAY_UNAVAILABLE");
            return;
        }

        startReplay(sender, isAdmin, optionalMap, fight);
    }

    @Register(description = "REPLAY_USAGE")
    public void listCommand(PlayerChatter sender, @ErrorMessage("REPLAY_FILTER_INVALID") FilterArgument... filters) {
        if (PunishmentCommand.isPunishedWithMessage(sender, Punishment.PunishmentType.NoFightServer)) return;

        ReplayFilter filter = ReplayFilter.NONE;
        for (FilterArgument argument : filters) {
            filter = argument.apply(filter);
        }
        openList(sender, filter);
    }

    @ClassMapper(value = FilterArgument.class, local = true)
    public TypeMapper<FilterArgument> filterArgumentMapper() {
        return new TypeMapper<>() {
            @Override
            public FilterArgument map(Chatter sender, PreviousArguments previousArguments, String s) {
                int separator = s.indexOf(':');
                if (separator == -1) return null;

                String value = s.substring(separator + 1);
                return switch (s.substring(0, separator).toLowerCase()) {
                    case "player" -> {
                        SteamwarUser user = SteamwarUser.get(value);
                        yield user == null ? null : filter -> filter.withPlayer(user);
                    }
                    case "mode" -> {
                        GameModeConfig<String, String> mode = getReplayMode(value);
                        yield mode == null ? null : filter -> filter.withMode(mode);
                    }
                    case "since" -> {
                        Instant since = parseTime(value, false);
                        yield since == null ? null : filter -> filter.withSince(since);
                    }
                    case "until" -> {
                        Instant until = parseTime(value, true);
                        yield until == null ? null : filter -> filter.withUntil(until);
                    }
                    default -> null;
                };
            }

            @Override
            public Collection<String> tabCompletes(Chatter sender, PreviousArguments previousArguments, String s) {
                int separator = s.indexOf(':');
                if (separator == -1) return FILTER_KEYS;

                String key = s.substring(0, separator + 1).toLowerCase();
                Collection<String> values = switch (key) {
                    case "player:" -> VelocityCore.getProxy().getAllPlayers().stream().map(Player::getUsername).toList();
                    case "mode:" -> getReplayModes().stream().flatMap(mode -> mode.Server.ChatNames.stream()).toList();
                    case "since:", "until:" -> List.of("1d", "7d", "30d", DATE_FORMAT.format(LocalDate.now()));
                    default -> List.of();
                };
                return values.stream().map(value -> key + value).toList();
            }
        };
    }

    private void openList(PlayerChatter sender, ReplayFilter filter) {
        SWStreamInv<Fight> inv = new SWStreamInv<>(sender, new Message("REPLAY_TITLE"), (click, fight) -> {
            if (click.isRightClick()) {
                openMapSelection(sender, click.isShiftClick(), fight);
            } else {
                startReplay(sender, click.isShiftClick(), "", fight);
            }
        }, page -> filter.getPage(page, 45).stream().map(fight -> new SWListInv.SWListEntry<>(getFightItem(fight), fight)).toList());

        SWItem playerItem = new SWItem("NAME_TAG", new Message("REPLAY_FILTER_PLAYER", filter.player() != null ? filter.player().getUserName() : new Message("REPLAY_FILTER_ALL")));
        playerItem.setLore(filterLore());
        inv.addItem(47, playerItem, click -> {
            if (click.isRightClick()) {
                openList(sender, filter.withPlayer(null));
            } else {
                openPlayerSearch(sender, filter);
            }
        });

        SchematicType modeType = filter.mode() != null ? filter.mode().Schematic.Type : null;
        SWItem modeItem = new SWItem(modeType != null ? modeType.getMaterial() : "BOOK", new Message("REPLAY_FILTER_MODE", modeType != null ? filter.mode().GameName : new Message("REPLAY_FILTER_ALL")));
        modeItem.setLore(filterLore());
        inv.addItem(49, modeItem, click -> {
            if (click.isRightClick()) {
                openList(sender, filter.withMode(null));
            } else {
                openModeSelection(sender, filter);
            }
        });

        SWItem timeItem = new SWItem("CLOCK", new Message("REPLAY_FILTER_TIME"));
        timeItem.setLore(List.of(
                new Message("REPLAY_FILTER_SINCE", filter.since() != null ? formatDate(filter.since()) : new Message("REPLAY_FILTER_ALL")),
                new Message("REPLAY_FILTER_UNTIL", filter.until() != null ? formatDate(filter.until()) : new Message("REPLAY_FILTER_ALL")),
                new Message("SPACER"),
                new Message("REPLAY_FILTER_TIME_CLICK"),
                new Message("REPLAY_FILTER_RESET")
        ));
        inv.addItem(51, timeItem, click -> {
            if (click.isRightClick()) {
                openList(sender, filter.withSince(null).withUntil(null));
            } else {
                openList(sender, filter.withSince(nextSincePreset(filter.since())));
            }
        });

        inv.open();
    }

    private List<Message> filterLore() {
        return List.of(new Message("REPLAY_FILTER_CHANGE"), new Message("REPLAY_FILTER_RESET"));
    }

    private void openPlayerSearch(PlayerChatter sender, ReplayFilter filter) {
        SWAnvilInv.builder()
                .player(sender.getPlayer())
                .title(sender.parseToLegacy("REPLAY_FILTER_PLAYER_TITLE"))
                .defaultText(filter.player() != null ? filter.player().getUserName() : "")
                .material("NAME_TAG")
                .callback(name -> {
                    if (name.isBlank()) {
                        openList(sender, filter.withPlayer(null));
                        return;
                    }

                    SteamwarUser user = SteamwarUser.get(name.trim());
                    if (user == null) {
                        sender.system("REPLAY_FILTER_UNKNOWN_PLAYER", name);
                        return;
                    }
                    openList(sender, filter.withPlayer(user));
                })
                .closeCallback(() -> {})
                .leftClickCallback(() -> {})
                .build()
                .open();
    }

    private void openModeSelection(PlayerChatter sender, ReplayFilter filter) {
        List<SWListInv.SWListEntry<GameModeConfig<String, String>>> entries = getReplayModes().stream()
                .map(mode -> new SWListInv.SWListEntry<>(new SWItem(mode.Schematic.Type.getMaterial(), new Message("REPLAY_FILTER_MODE_ENTRY", mode.GameName)), mode))
                .toList();
        new SWListInv<>(sender, new Message("REPLAY_FILTER_MODE_TITLE"), entries, (click, mode) -> openList(sender, filter.withMode(mode))).open();
    }

    private void openMapSelection(PlayerChatter sender, boolean isAdmin, Fight fight) {
        GameModeConfig<String, String> mode = ArenaMode.getBySchemType(fight.getSchemType());
        if (mode == null || mode.Server.Maps.size() <= 1 || !fight.replayAllowed()) {
            startReplay(sender, isAdmin, "", fight);
            return;
        }

        List<SWListInv.SWListEntry<String>> entries = mode.Server.Maps.stream()
                .map(map -> new SWListInv.SWListEntry<>(new SWItem("PAPER", new Message("REPLAY_MAP_ENTRY", map)), map))
                .toList();
        new SWListInv<>(sender, new Message("REPLAY_MAP_TITLE"), entries, (click, map) -> {
            SWInventory.close(sender);
            startReplay(sender, isAdmin, map, fight);
        }).open();
    }

    private static List<GameModeConfig<String, String>> getReplayModes() {
        return ArenaMode.getAllModes().stream()
                .filter(mode -> mode.Schematic.loaded && ArenaMode.getBySchemType(mode.Schematic.Type) == mode)
                .toList();
    }

    private static GameModeConfig<String, String> getReplayMode(String name) {
        GameModeConfig<String, String> mode = ArenaMode.getByChat(name);
        if (mode == null || !getReplayModes().contains(mode)) return null;
        return mode;
    }

    private static Instant parseTime(String value, boolean endOfDay) {
        if (value.matches("\\d{1,4}[hdw]")) {
            long amount = Long.parseLong(value.substring(0, value.length() - 1));
            Duration duration = switch (value.charAt(value.length() - 1)) {
                case 'h' -> Duration.ofHours(amount);
                case 'd' -> Duration.ofDays(amount);
                default -> Duration.ofDays(amount * 7);
            };
            return Instant.now().minus(duration);
        }

        try {
            LocalDate date = LocalDate.parse(value, DATE_FORMAT);
            return (endOfDay ? date.plusDays(1) : date).atStartOfDay(ZoneId.systemDefault()).toInstant();
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static Instant nextSincePreset(Instant since) {
        Instant now = Instant.now();
        for (Duration preset : SINCE_PRESETS) {
            Instant presetSince = now.minus(preset);
            if (since == null || presetSince.isBefore(since)) return presetSince;
        }
        return null;
    }

    private static String formatDate(Instant instant) {
        return DATE_FORMAT.format(instant.atZone(ZoneId.systemDefault()));
    }

    interface FilterArgument {
        ReplayFilter apply(ReplayFilter filter);
    }

    private void startReplay(PlayerChatter sender, boolean isAdmin, String optionalMap, Fight fight) {
        if (PunishmentCommand.isPunishedWithMessage(sender, Punishment.PunishmentType.NoFightServer)) return;

        GameModeConfig<String, String> mode = ArenaMode.getBySchemType(fight.getSchemType());
        ServerStarter starter = new ServerStarter().replay(fight.getFightID()).blueLeader(sender.getPlayer());

        String map = mode.getRandomMap();
        if (!optionalMap.isEmpty()) {
            String tMap = mode.hasMap(optionalMap);
            if (tMap != null) map = tMap;
        }

        if (sender.user().hasPerm(UserPerm.MODERATION) && isAdmin && fight.replayExists()) {
            System.out.println("Starting admin replay");
            starter.test(mode, map, sender.getPlayer()).start();
        } else if (!fight.replayAllowed()) {
            sender.system("REPLAY_UNAVAILABLE");
        } else {
            starter.arena(mode, map).start();
        }
    }

    private SWItem getFightItem(Fight fight) {
        SchematicType type = fight.getSchemType();
        SWItem item = new SWItem(type != null ? type.getMaterial() : "BARRIER", parseLeader(fight.getBlueLeader(), fight.getBluePlayers().size(), fight.getWin() == 1));

        List<Message> lore = new ArrayList<>();
        lore.add(parseLeader(fight.getRedLeader(), fight.getRedPlayers().size(), fight.getWin() == 2));
        lore.add(new Message("REPLAY_TIME", fight.getStartTime()));
        lore.add(new Message("SPACER"));
        lore.add(new Message("REPLAY_SERVER", fight.getServer(), Integer.toString(fight.getFightID())));
        if (fight.replayAllowed()) {
            lore.add(new Message("REPLAY_CLICK_MAP"));
        } else {
            lore.add(new Message("REPLAY_UNAVAILABLE"));
        }
        item.setLore(lore);

        if (fight.replayAllowed()) {
            item.setEnchanted(true);
        }

        return item;
    }

    private Message parseLeader(SteamwarUser leader, int players, boolean winner) {
        return new Message("REPLAY_" + (players > 1 ? "" : "SOLO_") + (winner ? "WINNER" : "LOSER"), leader.getUserName(), players - 1);
    }

}
