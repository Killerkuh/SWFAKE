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

package de.steamwar.sql;

import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import de.steamwar.velocitycore.VelocityCore;

import java.io.File;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public class SQLWrapperImpl implements SQLWrapper<String> {

    @Override
    public File getSchemTypesFolder() {
        return new File(VelocityCore.get().getDataDirectory().getParent().toFile(), "FightSystem");
    }

    @Override
    public GameModeConfig<String, String> loadGameModeConfig(File file) {
        return new GameModeConfig<>(file, GameModeConfig.ToString, GameModeConfig.ToString, GameModeConfig.ToInternalName, true);
    }

    @Override
    public ErrorEnvironment errorEnvironment() {
        Map<String, Object> servers = new LinkedHashMap<>();
        for (RegisteredServer server : VelocityCore.getProxy().getAllServers()) {
            if (!server.getPlayersConnected().isEmpty()) {
                servers.put(server.getServerInfo().getName(), server.getPlayersConnected().size());
            }
        }

        ProxyServer proxy = VelocityCore.getProxy();
        return new ErrorEnvironment(ErrorSource.VELOCITY, AuditLog.SERVER_NAME_VELOCITY, proxy.getVersion().getVersion(), proxy.getPlayerCount(), null, Collections.singletonMap("servers", servers));
    }
}
