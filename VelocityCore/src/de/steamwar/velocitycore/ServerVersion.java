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

import com.velocitypowered.api.network.ProtocolVersion;
import de.steamwar.sql.GameModeConfig;
import lombok.Getter;

import java.io.File;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Getter
public enum ServerVersion {
    SPIGOT_8("spigot-1.8.8.jar", 8, ProtocolVersion.MINECRAFT_1_8),
    SPIGOT_9("spigot-1.9.4.jar", 9, ProtocolVersion.MINECRAFT_1_9),
    SPIGOT_10("spigot-1.10.2.jar", 10, ProtocolVersion.MINECRAFT_1_10),
    SPIGOT_12("spigot-1.12.2.jar", 12, ProtocolVersion.MINECRAFT_1_12_2),
    SPIGOT_14("spigot-1.14.4.jar", 14, ProtocolVersion.MINECRAFT_1_14_4),
    SPIGOT_15("spigot-1.15.2.jar", 15, ProtocolVersion.MINECRAFT_1_15_2),

    PAPER_8("paper-1.8.8.jar", 8, ProtocolVersion.MINECRAFT_1_8),
    PAPER_10("paper-1.10.2.jar", 10, ProtocolVersion.MINECRAFT_1_10),
    PAPER_12("paper-1.12.2.jar", 12, ProtocolVersion.MINECRAFT_1_12_2),
    PAPER_18("paper-1.18.2.jar", 15, ProtocolVersion.MINECRAFT_1_18_2),
    PAPER_19("paper-1.19.3.jar", 19, ProtocolVersion.MINECRAFT_1_19_3),
    PAPER_20("paper-1.20.1.jar", 20, ProtocolVersion.MINECRAFT_1_20),
    PAPER_21("paper-1.21.6.jar", 21, ProtocolVersion.MINECRAFT_1_21_6, true),
    // Beta, only reachable with an explicit version (/bau 26, /buildercloud 26), its plugins are deployed from the branch version/26.3
    PAPER_26("paper-26.3.jar", 26, ProtocolVersion.MINECRAFT_26_3, true, "/usr/lib/jvm/openj9-25/bin/java", "/jars/26.3/Mixins.jar");

    private static final String JAVA_21 = "/usr/lib/jvm/openj9-21/bin/java";
    private static final String MIXINS = "/jars/Mixins.jar";

    private static final Map<String, ServerVersion> chatMap = new HashMap<>();

    static {
        chatMap.put("26", ServerVersion.PAPER_26);
        chatMap.put("26.3", ServerVersion.PAPER_26);
        chatMap.put("beta", ServerVersion.PAPER_26);

        chatMap.put("21", ServerVersion.PAPER_21);
        chatMap.put("1.21", ServerVersion.PAPER_21);
        chatMap.put("1.21.6", ServerVersion.PAPER_21);

        chatMap.put("20", ServerVersion.PAPER_20);
        chatMap.put("1.20", ServerVersion.PAPER_20);
        chatMap.put("1.20.1", ServerVersion.PAPER_20);
        chatMap.put("as", ServerVersion.PAPER_20);
        chatMap.put("airship", ServerVersion.PAPER_20);
        chatMap.put("wg", ServerVersion.PAPER_20);
        chatMap.put("wargear", ServerVersion.PAPER_20);
        chatMap.put("ws", ServerVersion.PAPER_20);
        chatMap.put("warship", ServerVersion.PAPER_20);
        chatMap.put("mwg", ServerVersion.PAPER_20);
        chatMap.put("miniwargear", ServerVersion.PAPER_20);

        chatMap.put("19", ServerVersion.PAPER_19);
        chatMap.put("1.19", ServerVersion.PAPER_19);
        chatMap.put("1.19.2", ServerVersion.PAPER_19);

        chatMap.put("15", ServerVersion.SPIGOT_15);
        chatMap.put("1.15", ServerVersion.SPIGOT_15);
        chatMap.put("1.15.2", ServerVersion.SPIGOT_15);

        chatMap.put("12", ServerVersion.SPIGOT_12);
        chatMap.put("1.12", ServerVersion.SPIGOT_12);
        chatMap.put("1.12.2", ServerVersion.SPIGOT_12);
    }

    public static ServerVersion get(String chat) {
        return chatMap.get(chat.toLowerCase());
    }

    public static Set<String> chatVersions() {
        return chatMap.keySet();
    }

    public static ServerVersion forClient(ProtocolVersion version) {
        if (version.greaterThan(ProtocolVersion.MINECRAFT_1_20_5)) {
            return ServerVersion.PAPER_21;
        } else if (version.greaterThan(ProtocolVersion.MINECRAFT_1_19_4)) {
            return ServerVersion.PAPER_20;
        } else if (version.greaterThan(ProtocolVersion.MINECRAFT_1_15_2)) {
            return ServerVersion.PAPER_19;
        } else if (version.greaterThan(ProtocolVersion.MINECRAFT_1_12_2)) {
            return ServerVersion.SPIGOT_15;
        } else {
            return ServerVersion.SPIGOT_12;
        }
    }

    private static final Map<Integer, ServerVersion> versionMap = new HashMap<>();

    static {
        for (ServerVersion version : values()) {
            versionMap.put(version.getVersionSuffix(), version);
        }
    }

    public static ServerVersion get(int version) {
        return versionMap.get(version);
    }

    private final String serverJar;
    private final int versionSuffix;
    private final ProtocolVersion protocolVersion;
    /**
     * Adding the Mixins agent and setting System Property (paper.disablePluginRemapping) to true
     */
    private final boolean extendedStartup;
    /**
     * Java of the versions after 1.10, the older ones run on Java 8, see {@link Node}
     */
    private final String java;
    /**
     * The Mixins agent of the extended startup, it has to target the same Minecraft version as the plugins
     */
    private final String mixinsJar;

    ServerVersion(String serverJar, int versionSuffix, ProtocolVersion protocolVersion) {
        this(serverJar, versionSuffix, protocolVersion, false, JAVA_21, MIXINS);
    }

    ServerVersion(String serverJar, int versionSuffix, ProtocolVersion protocolVersion, boolean extendedStartup) {
        this(serverJar, versionSuffix, protocolVersion, extendedStartup, JAVA_21, MIXINS);
    }

    ServerVersion(String serverJar, int versionSuffix, ProtocolVersion protocolVersion, boolean extendedStartup, String java, String mixinsJar) {
        this.serverJar = serverJar;
        this.versionSuffix = versionSuffix;
        this.protocolVersion = protocolVersion;
        this.extendedStartup = extendedStartup;
        this.java = java;
        this.mixinsJar = mixinsJar;
    }

    public String getWorldFolder(String base) {
        return base + versionSuffix + "/";
    }

    public File getServerDirectory(String base) {
        return new File(ServerStarter.SERVER_PATH, base + versionSuffix);
    }

    private static final Pattern terminatingNumber = Pattern.compile("(\\d+)$");

    public static ServerVersion from(GameModeConfig<String, String> type) {
        Matcher matcher = terminatingNumber.matcher(type.Server.Folder);
        matcher.find();
        return ServerVersion.valueOf((type.Server.Spigot ? "SPIGOT_" : "PAPER_") + matcher.group(1));
    }
}
