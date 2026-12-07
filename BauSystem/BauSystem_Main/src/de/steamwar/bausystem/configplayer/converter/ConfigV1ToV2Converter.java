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

package de.steamwar.bausystem.configplayer.converter;

import de.steamwar.bausystem.config.ConfigConverter;
import de.steamwar.bausystem.config.legacy.YapionItemDeserializer;
import de.steamwar.bausystem.configplayer.Config;
import de.steamwar.bausystem.configplayer.ConfigV1;
import de.steamwar.core.Core;
import de.steamwar.result.Result;
import org.bukkit.Bukkit;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.List;
import java.util.logging.Level;

@Deprecated
public class ConfigV1ToV2Converter implements ConfigConverter<ConfigV1, Config> {

    @Override
    public int version() {
        return ConfigV1.VERSION;
    }

    @Override
    public Config convert(ConfigV1 old) {
        Config config = new Config();
        config.setBauGui(new HashMap<>(old.getBauGui()));
        config.setBauGuiSize(old.getBauGuiSize());

        List<?> hotbar = old.getHotbars().get(Core.getVersion());
        if (hotbar != null) {
            config.setHotbar(convertHotbar(hotbar));
        }

        config.setNightVision(old.isNightVision());
        config.setTntClickDetails(old.isTntClickDetails());
        config.setDetonatorAutostart(old.isDetonatorAutostart());
        config.setInventoryFill(old.isInventoryFill());
        config.setRayVisualizer(old.isRayVisualizer());
        config.setSmartPlace(old.isSmartPlace());
        config.setBlockCounter(old.isBlockCounter());
        config.setDepthMessage(old.isDepthMessage());
        return config;
    }

    private ItemStack[] convertHotbar(List<?> hotbar) {
        ItemStack[] items = new ItemStack[13];
        for (int i = 0; i < Math.min(hotbar.size(), items.length); i++) {
            int index = i;
            items[i] = Result.catching(Exception.class, () -> YapionItemDeserializer.deserializeItem(hotbar.get(index)))
                    .onErr(e -> Bukkit.getLogger().log(Level.WARNING, "Could not convert hotbar item " + index, e))
                    .orElse(null);
        }
        return items;
    }
}
