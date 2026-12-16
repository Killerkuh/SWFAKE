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

package de.steamwar.bausystem.worlddata;

import com.google.gson.GsonBuilder;
import de.steamwar.bausystem.config.ConfigStore;
import de.steamwar.bausystem.config.VersionedConfig;
import de.steamwar.bausystem.worlddata.converter.WorldDataV1ToV2Converter;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import org.bukkit.Bukkit;

import java.io.File;
import java.util.HashMap;
import java.util.Map;

/**
 * The current world data. It is stored as JSON, fields missing in the
 * stored JSON keep the default value of their initializer, so adding a new
 * field does not need a new version.
 * <p>
 * When a field gets removed, renamed or its meaning changes, copy this class
 * to WorldDataV{@link #VERSION} (without the {@link #STORE}), increase {@link #VERSION}, write a
 * {@link de.steamwar.bausystem.config.ConfigConverter} from the copy to this class and register it in the {@link #STORE}.
 */
@Getter
@Setter
public class WorldData implements VersionedConfig {

    public static final int VERSION = 2;

    public static final ConfigStore<WorldData> STORE = new ConfigStore<>(WorldData.class, VERSION, WorldData::new)
            .gson(new GsonBuilder().setPrettyPrinting().create())
            .converter(new WorldDataV1ToV2Converter())
            .file(new File(Bukkit.getServer().getLevelDirectory().toFile(), "options.json"))
            .legacyFile(new File(Bukkit.getServer().getLevelDirectory().toFile(), "options.yapion"), WorldDataV1::parse);

    @Setter(AccessLevel.NONE)
    protected int version = VERSION;

    /**
     * Region name to the data of the region
     */
    protected Map<String, RegionEntry> regions = new HashMap<>();
    protected RegionEntry globalRegion = new RegionEntry();

    /**
     * Warp name to warp
     */
    protected Map<String, WarpEntry> warps = new HashMap<>();

    @Getter
    @Setter
    public static class RegionEntry {

        /**
         * Overrides the prototype of the region config, null if not overridden
         */
        protected String prototype = null;

        /**
         * Flag name to flag value name
         */
        protected Map<String, String> flags = new HashMap<>();

        /**
         * Id of the testblock SchematicNode, null if the default testblock is used
         */
        protected Integer testblockSchematic = null;
    }

    @Getter
    @Setter
    public static class WarpEntry {

        protected double x;
        protected double y;
        protected double z;
        protected float yaw;
        protected float pitch;
        protected String material;
    }
}
