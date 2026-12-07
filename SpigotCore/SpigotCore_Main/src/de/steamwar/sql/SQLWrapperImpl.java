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

import de.steamwar.core.Core;
import de.steamwar.data.GameModeConfigUtils;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.io.File;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

public class SQLWrapperImpl implements SQLWrapper<Material> {

    @Override
    public File getSchemTypesFolder() {
        return new File(Core.getInstance().getDataFolder().getParentFile(), "FightSystem");
    }

    @Override
    public GameModeConfig<Material, String> loadGameModeConfig(File file) {
        return new GameModeConfig<>(file, GameModeConfigUtils.ToMaterial, GameModeConfig.ToString, GameModeConfig.ToStaticWarGear, true);
    }

    @Override
    public List<Material> getMaterialWithGreaterBlastResistance(double maxBlastResistance) {
        return Arrays.stream(Material.values())
                .filter(material -> !material.isLegacy())
                .filter(Material::isBlock)
                .filter(material -> material.getBlastResistance() > maxBlastResistance)
                .collect(Collectors.toList());
    }

    /**
     * Storage-type inventory materials (chests, barrels, shulker boxes of any color).
     */
    private static final Set<Material> STORAGE_MATERIALS = Collections.unmodifiableSet(EnumSet.of(
            Material.CHEST, Material.TRAPPED_CHEST, Material.BARREL, Material.SHULKER_BOX,
            Material.WHITE_SHULKER_BOX, Material.ORANGE_SHULKER_BOX, Material.MAGENTA_SHULKER_BOX, Material.LIGHT_BLUE_SHULKER_BOX,
            Material.YELLOW_SHULKER_BOX, Material.LIME_SHULKER_BOX, Material.PINK_SHULKER_BOX, Material.GRAY_SHULKER_BOX,
            Material.LIGHT_GRAY_SHULKER_BOX, Material.CYAN_SHULKER_BOX, Material.PURPLE_SHULKER_BOX, Material.BLUE_SHULKER_BOX,
            Material.BROWN_SHULKER_BOX, Material.GREEN_SHULKER_BOX, Material.RED_SHULKER_BOX, Material.BLACK_SHULKER_BOX
    ));

    /**
     * Every inventory material - {@link #STORAGE_MATERIALS} plus the "functional" containers that
     * are not storage (dispenser, dropper, hopper, the furnace family, brewing stand, campfire,
     * jukebox). Built on top of {@link #STORAGE_MATERIALS} so anything added there is automatically
     * included here.
     */
    private static final Set<Material> INVENTORY_MATERIALS;

    static {
        Set<Material> materials = EnumSet.copyOf(STORAGE_MATERIALS);
        materials.addAll(EnumSet.of(
                Material.DISPENSER, Material.DROPPER, Material.HOPPER,
                Material.FURNACE, Material.BLAST_FURNACE, Material.SMOKER,
                Material.BREWING_STAND, Material.CAMPFIRE, Material.JUKEBOX
        ));
        INVENTORY_MATERIALS = Collections.unmodifiableSet(materials);
    }

    @Override
    public Set<Material> getStorageMaterials() {
        return STORAGE_MATERIALS;
    }

    @Override
    public Set<Material> getInventoryMaterials() {
        return INVENTORY_MATERIALS;
    }

    private static final String SERVER_VERSION = Bukkit.getServer().getVersion();

    @Override
    public ErrorEnvironment errorEnvironment() {
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("players", Bukkit.getOnlinePlayers().stream().map(Player::getName).collect(Collectors.toList()));
        context.put("worlds", Bukkit.getWorlds().stream().map(World::getName).collect(Collectors.toList()));
        context.put("mspt", Bukkit.getAverageTickTime());

        String server = Core.getServerName().isEmpty() ? new File(System.getProperty("user.dir")).getName() : Core.getServerName();
        return new ErrorEnvironment(ErrorSource.SPIGOT, server, SERVER_VERSION, Bukkit.getOnlinePlayers().size(), Bukkit.getTPS()[0], context);
    }
}
