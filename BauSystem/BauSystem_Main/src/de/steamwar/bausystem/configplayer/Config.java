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

package de.steamwar.bausystem.configplayer;

import com.google.gson.GsonBuilder;
import de.steamwar.bausystem.config.ConfigConverter;
import de.steamwar.bausystem.config.ConfigStore;
import de.steamwar.bausystem.config.VersionedConfig;
import de.steamwar.bausystem.config.serializer.ItemStackTypeAdapter;
import de.steamwar.bausystem.configplayer.converter.ConfigV1ToV2Converter;
import de.steamwar.bausystem.features.hotbar.DefaultHotbar;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Map;

/**
 * The current player config. It is stored as JSON, fields missing in the
 * stored JSON keep the default value of their initializer, so adding a new
 * field does not need a new version.
 * <p>
 * When a field gets removed, renamed or its meaning changes, copy this class
 * to ConfigV{@link #VERSION} (without the {@link #STORE}), increase {@link #VERSION},
 * write a {@link ConfigConverter} from the copy to this class and register it in the {@link #STORE}.
 */
@Getter
@Setter
public class Config implements VersionedConfig {

    public static final int VERSION = 2;

    public static final ConfigStore<Config> STORE = new ConfigStore<>(Config.class, VERSION, Config::new)
            .gson(new GsonBuilder().registerTypeHierarchyAdapter(ItemStack.class, new ItemStackTypeAdapter()).create())
            .legacy(s -> s.startsWith("{@version(1)"), ConfigV1::parse)
            .converter(new ConfigV1ToV2Converter())
            .userConfig("bausystem-json")
            // Bau servers below 1.21 still run the old BauSystem, which can only read YAPION from "bausystem"
            .legacyUserConfig("bausystem");

    @Setter(AccessLevel.NONE)
    protected int version = VERSION;

    /**
     * BauGui item id to inventory slot
     */
    protected Map<Integer, Integer> bauGui = defaultBauGui();
    protected int bauGuiSize = 45;

    /**
     * Slots 0-8 are the hotbar, slots 9-12 the armor contents
     */
    protected ItemStack[] hotbar = DefaultHotbar.defaultHotbar();

    protected boolean nightVision = false;
    protected boolean tntClickDetails = true;
    protected boolean detonatorAutostart = false;
    protected boolean inventoryFill = false;
    protected boolean rayVisualizer = false;
    protected boolean smartPlace = false;
    protected boolean blockCounter = false;
    protected boolean depthMessage = true;

    public static Map<Integer, Integer> defaultBauGui() {
        //  0:  ? |  1:  ? |  2: 10 |  3:  3 |  4:  7 |  5: 17 |  6: 15 |  7:  ? |  8:  ?
        //  9:  5 | 10:  ? | 11:  ? | 12:  ? | 13:  ? | 14:  ? | 15:  ? | 16:  ? | 17: 16
        // 18:  4 | 19:  ? | 20: 19 | 21: 21 | 22:  9 | 23:  0 | 24:  1 | 25:  ? | 26: 11
        // 27:  6 | 28:  ? | 29:  ? | 30:  ? | 31:  ? | 32:  ? | 33:  ? | 34:  ? | 35: 18
        // 36:  ? | 37: 23 | 38: 20 | 39:  8 | 40: 22 | 41: 26 | 42: 12 | 43: 14 | 44:  ?
        Map<Integer, Integer> bauGui = new HashMap<>();
        bauGui.put(10, 2); bauGui.put(3, 3); bauGui.put(7, 4); bauGui.put(17, 5); bauGui.put(15, 6);
        bauGui.put(5, 9); bauGui.put(4, 18); bauGui.put(6, 27);
        bauGui.put(16, 17); bauGui.put(11, 26); bauGui.put(18, 35);
        bauGui.put(19, 20); bauGui.put(21, 21); bauGui.put(9, 22); bauGui.put(0, 23); bauGui.put(1, 24);
        bauGui.put(23, 37); bauGui.put(20, 38); bauGui.put(8, 39); bauGui.put(22, 40); bauGui.put(26, 41); bauGui.put(12, 42); bauGui.put(14, 43);
        return bauGui;
    }
}
