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

import de.steamwar.velocitycore.Config;
import de.steamwar.velocitycore.VelocityCore;
import lombok.Getter;

import java.io.File;

/**
 * Access to the Gitea repository the error groups are synced into, loaded from {@code ~/gitea.yml}.
 */
@Getter
public class GiteaConfig {

    /**
     * @return {@code null} if the file is missing, in event mode or on a secondary proxy
     */
    public static GiteaConfig load() {
        File file = new File(System.getProperty("user.home"), "gitea.yml");
        if (!file.exists() || VelocityCore.get().getConfig().isEventmode() || !VelocityCore.MAIN_SERVER) return null;

        return Config.load(GiteaConfig.class, file, description -> {});
    }

    /**
     * Base url of the Gitea instance.
     *
     * @implSpec defaults to {@code https://git.steamwar.de}
     */
    private String url = "https://git.steamwar.de";

    /**
     * Access token with write access to the issues of the repository.
     */
    private String token;

    /**
     * Repository the issues are created in, as {@code owner/name}.
     *
     * @implSpec defaults to the private {@code SteamWar/Errors}, as issue bodies contain player data
     */
    private String repository = "SteamWar/Errors";

    /**
     * Name of the label every created issue gets.
     *
     * @implSpec defaults to {@code Typ/Bug}
     */
    private String label = "Typ/Bug";
}
