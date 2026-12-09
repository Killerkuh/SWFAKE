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

package de.steamwar.velocitycore.discord.channels;

import de.steamwar.sql.SteamwarUser;
import de.steamwar.velocitycore.VelocityCore;
import de.steamwar.velocitycore.discord.DiscordBot;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.channel.concrete.ThreadChannel;
import net.dv8tion.jda.api.utils.messages.MessageCreateBuilder;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.stream.Collectors;

public class CouncilChannel extends StaticMessageChannel {

    private static final Set<CouncilChannel> channels = new HashSet<>();

    private static final Set<Role> roleSet = DiscordBot.getInstance()
            .getConfig()
            .getCouncilThread()
            .keySet()
            .stream()
            .map(roleId -> DiscordBot.getGuild().getRoleById(roleId))
            .collect(Collectors.toSet());

    private static final int BATCH_SIZE = 100;

    private static volatile Map<Role, List<Member>> membersByRole = Map.of();

    private static void initRolesAndMembers(Runnable loaded) {
        List<Long> discordIds = SteamwarUser.getUsersWithDiscordId().stream()
                .map(SteamwarUser::getDiscordId)
                .distinct()
                .collect(Collectors.toList());

        Map<Role, Queue<Member>> collected = new ConcurrentHashMap<>();
        int batches = (discordIds.size() + BATCH_SIZE - 1) / BATCH_SIZE;
        if (batches == 0) {
            publish(collected);
            loaded.run();
            return;
        }

        AtomicInteger countdown = new AtomicInteger(batches);
        AtomicBoolean failed = new AtomicBoolean(false);
        for (int i = 0; i < discordIds.size(); i += BATCH_SIZE) {
            List<Long> retrieveIds = discordIds.subList(i, Math.min(discordIds.size(), i + BATCH_SIZE));

            DiscordBot.getGuild().retrieveMembersByIds(retrieveIds)
                    .onSuccess(members -> {
                        members.forEach(member -> {
                            for (Role role : roleSet) {
                                if (member.getUnsortedRoles().contains(role)) {
                                    collected.computeIfAbsent(role, __ -> new ConcurrentLinkedQueue<>()).add(member);
                                }
                            }
                        });

                        if (countdown.decrementAndGet() == 0 && !failed.get()) {
                            publish(collected);
                            loaded.run();
                        }
                    })
                    .onError(throwable -> {
                        if (failed.compareAndSet(false, true)) {
                            VelocityCore.getLogger().log(Level.SEVERE, "Could not retrieve council members", throwable);
                        }
                    });
        }
    }

    private static void publish(Map<Role, Queue<Member>> collected) {
        Map<Role, List<Member>> result = new HashMap<>();
        collected.forEach((role, members) -> result.put(role, List.copyOf(members)));
        membersByRole = Map.copyOf(result);
    }

    public static void initCouncilChannels() {
        initRolesAndMembers(() -> {
            DiscordBot.getInstance()
                    .getConfig()
                    .getCouncilThread()
                    .forEach((roleId, threadId) -> {
                        new CouncilChannel(DiscordBot.getGuild().getRoleById(roleId), DiscordBot.getGuild().getThreadChannelById(threadId));
                    });
        });
    }

    public static void updateAll() {
        initRolesAndMembers(() -> {
            channels.forEach(StaticMessageChannel::update);
        });
    }

    public CouncilChannel(Role role, ThreadChannel threadChannel) {
        super(threadChannel, () -> {
            MessageCreateBuilder messageCreateBuilder = new MessageCreateBuilder();
            messageCreateBuilder.setContent("# Ratsmitglieder");
            membersByRole.getOrDefault(role, List.of())
                    .stream()
                    .map(member -> {
                        SteamwarUser steamwarUser = SteamwarUser.get(member.getIdLong());
                        String name = steamwarUser == null ? member.getEffectiveName() : steamwarUser.getUserName();
                        UUID uuid = steamwarUser == null ? null : steamwarUser.getUUID();
                        return Map.entry(name, uuid);
                    })
                    .sorted(Map.Entry.comparingByKey())
                    .forEach(entry -> {
                        messageCreateBuilder.addEmbeds(new EmbedBuilder()
                                .setTitle(entry.getKey())
                                .setImage(entry.getValue() == null ? null : "https://api.steamwar.de/data/skin/" + entry.getValue())
                                .build());
                    });
            return messageCreateBuilder;
        }, event -> {
        });

        channels.add(this);
    }
}
