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

package de.steamwar.core.worldedit;

import com.fastasyncworldedit.core.util.TaskManager;
import com.sk89q.worldedit.LocalSession;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.bukkit.WorldEditPlugin;
import com.sk89q.worldedit.extension.platform.Actor;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.RegionSelector;
import com.sk89q.worldedit.regions.selector.CuboidRegionSelector;
import com.sk89q.worldedit.regions.selector.limit.PermissiveSelectorLimits;
import de.steamwar.core.Core;
import de.steamwar.inventory.SWItem;
import de.steamwar.result.Result;
import io.papermc.paper.event.player.PlayerPickBlockEvent;
import net.minecraft.server.level.ServerLevel;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.Block;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

public class SteamEditWand implements Listener {

    public static final Material MATERIAL = Material.GOLDEN_AXE;
    public static final String NAME = "§eSteam§8Edit §7Wand";
    public static final String[] LORE = {
            "§eL-Click§8: §7Set Pos1",
            "§eR-Click§8: §7Set Pos2",
            "§eShift §8+ §eR-Click§8: §7Set Pos2 or Expand Selection",
            "§eM-Click§8: §7Select connected",
            "§eSwap-Hands§8: §7Open CUI"
    };
    public static final ItemStack ITEM = new SWItem(MATERIAL, NAME).setLore(LORE).getItemStack();

    static {
        ItemMeta itemMeta = ITEM.getItemMeta();
        itemMeta.addAttributeModifier(Attribute.BLOCK_INTERACTION_RANGE, new AttributeModifier(
                NamespacedKey.fromString("range", Core.getInstance()),
                35.0,
                AttributeModifier.Operation.ADD_NUMBER
        ));
        ITEM.setItemMeta(itemMeta);
    }

    private static final long MAX_CONNECTED_NANOS = TimeUnit.MILLISECONDS.toNanos(500);

    private boolean checkWand(Player player) {
        ItemStack item = player.getInventory().getItemInMainHand();
        if (item.getType() != MATERIAL) return false;
        if (!ITEM.equals(item)) player.getInventory().setItemInMainHand(ITEM);
        return true;
    }

    private final WorldEditPlugin we;
    private final Set<UUID> selectingConnected = new HashSet<>();

    SteamEditWand() {
        we = WorldEditWrapper.getWorldEditPlugin();
        Bukkit.getPluginManager().registerEvents(this, Core.getInstance());
    }

    @EventHandler
    public void onPlayerInteract(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        if (!checkWand(player)) return;
        Block block = event.getClickedBlock();
        if (block == null) return;
        BlockVector3 clicked = BukkitAdapter.asBlockVector(block.getLocation());
        switch (event.getAction()) {
            case LEFT_CLICK_BLOCK -> {
                setCorner(player, Corner.PRIMARY, clicked);
            }
            case RIGHT_CLICK_BLOCK -> {
                if (player.isSneaking()) {
                    setPos2OrExpand(player, clicked);
                } else {
                    setCorner(player, Corner.SECONDARY, clicked);
                }
            }
            default -> {
                return;
            }
        }
        event.setCancelled(true);
    }

    private void setCorner(Player player, Corner corner, BlockVector3 position) {
        LocalSession session = we.getSession(player);
        select(corner, regionSelector(player, session), player, session, position);
    }

    private static RegionSelector regionSelector(Player player, LocalSession session) {
        return session.getRegionSelector(BukkitAdapter.adapt(player.getWorld()));
    }

    private void setPos2OrExpand(Player player, BlockVector3 expand) {
        LocalSession session = we.getSession(player);
        RegionSelector regionSelector = regionSelector(player, session);

        if (!(regionSelector instanceof CuboidRegionSelector cuboidSelector) || !cuboidSelector.isDefined()) {
            select(Corner.SECONDARY, regionSelector, player, session, expand);
            return;
        }

        List<BlockVector3> vertices = cuboidSelector.getVertices();
        BlockVector3 pos1 = vertices.get(0);
        BlockVector3 pos2 = vertices.get(1);
        if (expand.containedWithin(pos1.getMinimum(pos2), pos1.getMaximum(pos2))) return;

        int[][] corners = {toArray(pos1), toArray(pos2)};
        int[] target = toArray(expand);

        Corner[] closer = new Corner[3];
        for (int axis = 0; axis < 3; axis++) {
            closer[axis] = Corner.closer(corners[0][axis], corners[1][axis], target[axis]);
        }

        for (int axis = 0; axis < 3; axis++) {
            Corner corner = closer[axis];
            // Both corners share this coordinate, move the one the other axes agree on
            if (corners[0][axis] == corners[1][axis] && corners[0][axis] != target[axis]) {
                corner = Objects.requireNonNullElse(Corner.agree(closer[(axis + 1) % 3], closer[(axis + 2) % 3]), Corner.PRIMARY);
            }
            if (corner != null) corners[corner.ordinal()][axis] = target[axis];
        }

        BlockVector3 newPos1 = BlockVector3.at(corners[0][0], corners[0][1], corners[0][2]);
        BlockVector3 newPos2 = BlockVector3.at(corners[1][0], corners[1][1], corners[1][2]);
        if (!newPos1.equals(pos1)) select(Corner.PRIMARY, regionSelector, player, session, newPos1);
        if (!newPos2.equals(pos2)) select(Corner.SECONDARY, regionSelector, player, session, newPos2);
    }

    private static int[] toArray(BlockVector3 vector) {
        return new int[]{vector.x(), vector.y(), vector.z()};
    }

    @EventHandler
    public void onPickBlock(PlayerPickBlockEvent event) {
        Player player = event.getPlayer();
        if (!checkWand(player)) return;
        event.setCancelled(true);
        if (!selectingConnected.add(player.getUniqueId())) return;

        Block origin = event.getBlock();
        World world = origin.getWorld();
        SteamEdit.AdjacentFilter filter = SteamEdit.ADJACENT_FILTERS.apply(origin.getLocation());
        com.sk89q.worldedit.world.World weWorld = BukkitAdapter.adapt(world);
        ServerLevel level = ((CraftWorld) world).getHandle();
        int x = origin.getX(), y = origin.getY(), z = origin.getZ();

        TaskManager.taskManager().async(() -> {
            BlockVector3[] result = Result.catching(Exception.class, () -> new ConnectedSearch(weWorld, level, x, y, z, filter)
                            .run(System.nanoTime() + MAX_CONNECTED_NANOS)
                            .bounds())
                    .onErr(e -> Core.getInstance().getLogger().log(Level.SEVERE, "Could not select connected blocks", e))
                    .orElse(null);
            TaskManager.taskManager().task(() -> {
                selectingConnected.remove(player.getUniqueId());
                if (result != null && player.isOnline()) selectConnected(player, result);
            });
        });
    }

    private void selectConnected(Player player, BlockVector3[] bounds) {
        LocalSession session = we.getSession(player);
        RegionSelector regionSelector = regionSelector(player, session);

        boolean primaryChanged = Corner.PRIMARY.changed(regionSelector, bounds[0]);
        boolean secondaryChanged = Corner.SECONDARY.changed(regionSelector, bounds[1]);
        Corner.PRIMARY.select(regionSelector, bounds[0]);
        Corner.SECONDARY.select(regionSelector, bounds[1]);
        Actor actor = BukkitAdapter.adapt(player);
        if (primaryChanged) Corner.PRIMARY.explain(regionSelector, actor, session, bounds[0]);
        if (secondaryChanged) Corner.SECONDARY.explain(regionSelector, actor, session, bounds[1]);
        WorldEditRenderer.renderPlayer(player);
    }

    private enum Corner {
        PRIMARY {
            @Override
            void select(RegionSelector regionSelector, BlockVector3 position) {
                regionSelector.selectPrimary(position, PermissiveSelectorLimits.getInstance());
            }

            @Override
            void explain(RegionSelector regionSelector, Actor actor, LocalSession session, BlockVector3 position) {
                regionSelector.explainPrimarySelection(actor, session, position);
            }
        },
        SECONDARY {
            @Override
            void select(RegionSelector regionSelector, BlockVector3 position) {
                regionSelector.selectSecondary(position, PermissiveSelectorLimits.getInstance());
            }

            @Override
            void explain(RegionSelector regionSelector, Actor actor, LocalSession session, BlockVector3 position) {
                regionSelector.explainSecondarySelection(actor, session, position);
            }
        },
        ;

        static Corner closer(int primary, int secondary, int target) {
            if (Math.min(primary, secondary) < target && target < Math.max(primary, secondary)) return null;
            int difference = Math.abs(primary - target) - Math.abs(secondary - target);
            if (difference < 0) return PRIMARY;
            if (difference > 0) return SECONDARY;
            return null;
        }

        static Corner agree(Corner a, Corner b) {
            if (a == null) return b;
            if (b == null || a == b) return a;
            return null;
        }

        boolean changed(RegionSelector regionSelector, BlockVector3 position) {
            BlockVector3 current = regionSelector instanceof CuboidRegionSelector cuboidSelector ? cuboidSelector.getVertices().get(ordinal()) : null;
            return !position.equals(current);
        }

        abstract void select(RegionSelector regionSelector, BlockVector3 position);

        abstract void explain(RegionSelector regionSelector, Actor actor, LocalSession session, BlockVector3 position);
    }

    private void select(Corner corner, RegionSelector regionSelector, Player player, LocalSession session, BlockVector3 position) {
        boolean changed = corner.changed(regionSelector, position);
        corner.select(regionSelector, position);
        if (changed) corner.explain(regionSelector, BukkitAdapter.adapt(player), session, position);
        WorldEditRenderer.renderPlayer(player);
    }

    @EventHandler
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (!checkWand(player)) return;
        event.setCancelled(true);
        WorldEditRendererCUIEditor.open(player, true);
    }
}
