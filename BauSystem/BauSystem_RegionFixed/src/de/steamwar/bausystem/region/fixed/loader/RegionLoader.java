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

package de.steamwar.bausystem.region.fixed.loader;

import de.steamwar.bausystem.region.fixed.FixedGlobalRegion;
import de.steamwar.bausystem.region.fixed.FixedGlobalRegionData;
import de.steamwar.bausystem.region.fixed.Prototype;
import de.steamwar.bausystem.worlddata.WorldData;
import de.steamwar.result.Result;
import lombok.experimental.UtilityClass;
import org.bukkit.Bukkit;
import yapion.hierarchy.diff.DiffChange;
import yapion.hierarchy.diff.YAPIONDiff;
import yapion.hierarchy.types.YAPIONObject;
import yapion.parser.YAPIONParser;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

@UtilityClass
public class RegionLoader {

    private YAPIONObject loaded = null;
    public static final File file = new File(Bukkit.getWorlds().get(0).getWorldFolder(), "regions.yapion");

    public Result<Void, Exception> load() {
        return Result.<BufferedInputStream, YAPIONObject, IOException>using(IOException.class, () -> new BufferedInputStream(new FileInputStream(file)), in -> YAPIONParser.parse(in))
                .<Exception>mapErr(e -> e)
                .flatMap(RegionLoader::apply);
    }

    private Result<Void, Exception> apply(YAPIONObject yapionObject) {
        if (loaded != null && new YAPIONDiff(loaded, yapionObject).getDiffs().stream().anyMatch(diffBase -> !(diffBase instanceof DiffChange))) {
            return Result.err(new IllegalStateException("Version was not the specified version needed."));
        }
        loaded = yapionObject;

        WorldData worldData = WorldData.STORE.get();
        List<String> invalidRegions = new ArrayList<>();
        yapionObject.forEach((key, yapionAnyType) -> {
            if (key.equals("global")) {
                return;
            }
            if (!(yapionAnyType instanceof YAPIONObject)) {
                return;
            }

            YAPIONObject regionConfig = (YAPIONObject) yapionAnyType;
            WorldData.RegionEntry regionData = worldData.getRegions().computeIfAbsent(key, k -> new WorldData.RegionEntry());
            Prototype.generateRegion(key, regionConfig, regionData).onErr(error -> invalidRegions.add(key + ": " + error));
        });

        FixedGlobalRegion.setFLAG_STORAGE(new FixedGlobalRegionData(worldData.getGlobalRegion(), WorldData.STORE::save));
        if (!invalidRegions.isEmpty()) {
            return Result.err(new IllegalArgumentException("Invalid regions " + String.join(", ", invalidRegions)));
        }
        return Result.ok();
    }
}
