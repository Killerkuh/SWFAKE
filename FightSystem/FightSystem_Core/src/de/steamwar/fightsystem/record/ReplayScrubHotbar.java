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

package de.steamwar.fightsystem.record;

import de.steamwar.core.SWPlayer;
import de.steamwar.fightsystem.FightSystem;
import de.steamwar.fightsystem.fight.Kit;
import de.steamwar.sql.SteamwarUser;
import de.steamwar.sql.UserPerm;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;

public class ReplayScrubHotbar implements Listener {

    private static final double[] SPEED_LADDER = {-8.0, -4.0, -2.0, -1.0, -0.5, 0.5, 1.0, 2.0, 4.0, 8.0};
    private static final int CONTROL_COOLDOWN_TICKS = 2;
    private static final int SEEK_COOLDOWN_TICKS = 4;
    private static final int SLOT_REWIND = 0;
    private static final int SLOT_SLOWER = 1;
    private static final int SLOT_STEP_BACK = 2;
    private static final int SLOT_PLAY_PAUSE = 4;
    private static final int SLOT_STEP_FORWARD = 6;
    private static final int SLOT_FASTER = 7;
    private static final int SLOT_FAST_FORWARD = 8;
    private static final int[] CONTROL_SLOTS = {
            SLOT_REWIND,
            SLOT_SLOWER,
            SLOT_STEP_BACK,
            SLOT_PLAY_PAUSE,
            SLOT_STEP_FORWARD,
            SLOT_FASTER,
            SLOT_FAST_FORWARD
    };
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();

    private final NamespacedKey actionKey = new NamespacedKey(FightSystem.getPlugin(), "replay_scrub_action");
    private final ScrubbableReplay replay;
    private double lastRenderedSpeed = Double.NaN;
    private boolean closed = false;

    ReplayScrubHotbar(ScrubbableReplay replay) {
        this.replay = replay;
        Bukkit.getPluginManager().registerEvents(this, FightSystem.getPlugin());
        for (Player player : Bukkit.getOnlinePlayers()) {
            enableForPlayer(player);
        }
    }

    public boolean toggle(Player player) {
        if (isEnabled(player)) {
            disableForPlayer(player);
            return false;
        }
        enableForPlayer(player);
        return isEnabled(player);
    }

    public boolean isEnabled(Player player) {
        return SWPlayer.of(player).getComponent(HotbarState.class).isPresent();
    }

    void refreshPlayState() {
        double currentSpeed = replay.getSpeed();
        if (Double.compare(currentSpeed, lastRenderedSpeed) == 0) {
            return;
        }
        lastRenderedSpeed = currentSpeed;

        SWPlayer.allWithSingleComponent(HotbarState.class).forEach(entry -> {
            Player player = entry.getSwPlayer().getPlayer();
            if (player.isOnline()) {
                player.getInventory().setItem(SLOT_PLAY_PAUSE, createPlayPauseItem(player));
            }
        });
    }

    void close() {
        if (closed) {
            return;
        }
        closed = true;
        HandlerList.unregisterAll(this);
        List<Player> active = SWPlayer.allWithSingleComponent(HotbarState.class)
                .map(entry -> entry.getSwPlayer().getPlayer())
                .toList();
        for (Player player : active) {
            disableForPlayer(player);
        }
    }

    private boolean hasModerationPermission(Player player) {
        SteamwarUser user = SteamwarUser.get(player.getUniqueId());
        return user != null && user.hasPerm(UserPerm.MODERATION);
    }

    private void enableForPlayer(Player player) {
        if (!hasModerationPermission(player)) {
            clearScrubItems(player);
            return;
        }
        SWPlayer swPlayer = SWPlayer.of(player);
        if (swPlayer.getComponent(HotbarState.class).isPresent()) {
            return;
        }

        Kit.clearActiveKit(player);

        PlayerInventory inv = player.getInventory();
        ItemStack[] savedSlots = new ItemStack[CONTROL_SLOTS.length];
        for (int i = 0; i < CONTROL_SLOTS.length; i++) {
            ItemStack existing = inv.getItem(CONTROL_SLOTS[i]);
            savedSlots[i] = existing != null && getAction(existing) == null ? existing.clone() : null;
        }

        boolean switchedFromSpectator = player.getGameMode() == GameMode.SPECTATOR;
        HotbarState state = new HotbarState(savedSlots, switchedFromSpectator);
        swPlayer.setComponent(state);

        if (switchedFromSpectator) {
            player.setGameMode(GameMode.ADVENTURE);
            player.setAllowFlight(true);
            player.setFlying(true);
        }

        populateHotbar(player);
    }

    private void disableForPlayer(Player player) {
        SWPlayer.of(player).removeComponent(HotbarState.class);
    }

    private void restorePlayer(Player player, HotbarState state) {
        clearScrubItems(player);
        PlayerInventory inv = player.getInventory();
        for (int i = 0; i < CONTROL_SLOTS.length; i++) {
            if (state.savedSlots[i] != null) {
                inv.setItem(CONTROL_SLOTS[i], state.savedSlots[i]);
            }
        }

        if (state.switchedFromSpectator && player.getGameMode() == GameMode.ADVENTURE) {
            player.setGameMode(GameMode.SPECTATOR);
        }
    }

    private void populateHotbar(Player player) {
        PlayerInventory inv = player.getInventory();
        clearScrubItems(player);
        inv.setItem(SLOT_REWIND, createTool(player, Material.RED_DYE, ScrubAction.REWIND, "SCRUB_ITEM_REWIND", "SCRUB_ITEM_REWIND_LORE"));
        inv.setItem(SLOT_SLOWER, createTool(player, Material.ORANGE_DYE, ScrubAction.SLOWER, "SCRUB_ITEM_SLOWER", "SCRUB_ITEM_SLOWER_LORE"));
        inv.setItem(SLOT_STEP_BACK, createTool(player, Material.IRON_NUGGET, ScrubAction.STEP_BACK, "SCRUB_ITEM_STEP_BACK", "SCRUB_ITEM_STEP_BACK_LORE"));
        inv.setItem(SLOT_PLAY_PAUSE, createPlayPauseItem(player));
        inv.setItem(SLOT_STEP_FORWARD, createTool(player, Material.GOLD_NUGGET, ScrubAction.STEP_FORWARD, "SCRUB_ITEM_STEP_FORWARD", "SCRUB_ITEM_STEP_FORWARD_LORE"));
        inv.setItem(SLOT_FASTER, createTool(player, Material.LIGHT_BLUE_DYE, ScrubAction.FASTER, "SCRUB_ITEM_FASTER", "SCRUB_ITEM_FASTER_LORE"));
        inv.setItem(SLOT_FAST_FORWARD, createTool(player, Material.LIME_DYE, ScrubAction.FAST_FORWARD, "SCRUB_ITEM_FAST_FORWARD", "SCRUB_ITEM_FAST_FORWARD_LORE"));
        inv.setHeldItemSlot(SLOT_PLAY_PAUSE);
    }

    private void clearScrubItems(Player player) {
        PlayerInventory inv = player.getInventory();
        for (int i = 0; i < inv.getSize(); i++) {
            if (getAction(inv.getItem(i)) != null) {
                inv.setItem(i, null);
            }
        }
    }

    private ItemStack createPlayPauseItem(Player player) {
        double speed = replay.getSpeed();
        String nameKey;
        Object[] params;
        if (speed == 0.0) {
            nameKey = "SCRUB_ITEM_PAUSED";
            params = new Object[0];
        } else if (speed < 0.0) {
            nameKey = "SCRUB_ITEM_REVERSING";
            params = new Object[]{ScrubbableReplay.formatSpeed(speed)};
        } else {
            nameKey = "SCRUB_ITEM_PLAYING";
            params = new Object[]{ScrubbableReplay.formatSpeed(speed)};
        }

        ItemStack item = createTool(player, Material.CLOCK, ScrubAction.PLAY_PAUSE, nameKey, "SCRUB_ITEM_PLAY_PAUSE_LORE", params);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setEnchantmentGlintOverride(speed != 0.0);
            item.setItemMeta(meta);
        }
        return item;
    }

    private ItemStack createTool(Player player, Material material, ScrubAction action, String nameKey, String loreKey, Object... nameParams) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            String name = FightSystem.getMessage().parse(nameKey, player, nameParams);
            meta.displayName(LEGACY.deserialize(name).decoration(TextDecoration.ITALIC, false));

            String rawLore = FightSystem.getMessage().parse(loreKey, player);
            List<Component> lore = new ArrayList<>();
            for (String line : rawLore.split("\\|")) {
                lore.add(LEGACY.deserialize(line).decoration(TextDecoration.ITALIC, false));
            }
            meta.lore(lore);
            meta.getPersistentDataContainer().set(actionKey, PersistentDataType.STRING, action.name());
            stack.setItemMeta(meta);
        }
        return stack;
    }

    private ScrubAction getAction(ItemStack stack) {
        if (stack == null || stack.getType() == Material.AIR || !stack.hasItemMeta()) {
            return null;
        }
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return null;
        }
        String value = meta.getPersistentDataContainer().get(actionKey, PersistentDataType.STRING);
        if (value == null) {
            return null;
        }
        for (ScrubAction action : ScrubAction.values()) {
            if (action.name().equals(value)) {
                return action;
            }
        }
        return null;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTask(FightSystem.getPlugin(), () -> {
            if (!closed && player.isOnline()) {
                enableForPlayer(player);
            }
        });
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent event) {
        Action click = event.getAction();
        if (click == Action.PHYSICAL || event.getHand() != EquipmentSlot.HAND) {
            return;
        }

        Player player = event.getPlayer();
        ScrubAction action = getAction(player.getInventory().getItemInMainHand());
        if (action == null) {
            return;
        }

        event.setCancelled(true);

        HotbarState state = SWPlayer.of(player).getComponent(HotbarState.class).orElse(null);
        if (state == null) {
            return;
        }

        int now = Bukkit.getCurrentTick();
        int cooldown = (action == ScrubAction.REWIND || action == ScrubAction.FAST_FORWARD) ? SEEK_COOLDOWN_TICKS : CONTROL_COOLDOWN_TICKS;
        if (state.lastUseTick != Integer.MIN_VALUE && now - state.lastUseTick < cooldown) {
            return;
        }
        state.lastUseTick = now;

        boolean leftClick = click == Action.LEFT_CLICK_AIR || click == Action.LEFT_CLICK_BLOCK;
        boolean sneaking = player.isSneaking();
        executeAction(action, leftClick, sneaking);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        if (getAction(event.getPlayer().getInventory().getItemInMainHand()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (getAction(event.getItemDrop().getItemStack()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        if (getAction(event.getMainHandItem()) != null || getAction(event.getOffHandItem()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (getAction(event.getCurrentItem()) != null || getAction(event.getCursor()) != null) {
            event.setCancelled(true);
            return;
        }
        if (event.getClick() == ClickType.NUMBER_KEY && event.getHotbarButton() >= 0) {
            ItemStack hotbarItem = event.getWhoClicked().getInventory().getItem(event.getHotbarButton());
            if (getAction(hotbarItem) != null) {
                event.setCancelled(true);
                return;
            }
        }
        if (event.getClick() == ClickType.SWAP_OFFHAND && getAction(event.getWhoClicked().getInventory().getItemInOffHand()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (getAction(event.getOldCursor()) != null || getAction(event.getCursor()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFoodLevelChange(FoodLevelChangeEvent event) {
        if (event.getEntity() instanceof Player player && isEnabled(player)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player player && isEnabled(player)) {
            event.setCancelled(true);
        }
    }

    private void executeAction(ScrubAction action, boolean leftClick, boolean sneaking) {
        switch (action) {
            case REWIND -> {
                if (leftClick) {
                    replay.seekTo(0);
                } else {
                    replay.seekRelative(sneaking ? -600 : -200);
                }
            }
            case SLOWER -> {
                if (sneaking) {
                    replay.setSpeed(-1.0);
                } else {
                    replay.setSpeed(stepSpeedDown(replay.getSpeed()));
                }
            }
            case STEP_BACK -> replay.step(sneaking ? -5 : -1);
            case PLAY_PAUSE -> {
                if (sneaking) {
                    replay.setSpeed(1.0);
                } else if (leftClick) {
                    replay.toggleReverse();
                } else {
                    replay.togglePause();
                }
            }
            case STEP_FORWARD -> replay.step(sneaking ? 5 : 1);
            case FASTER -> {
                if (sneaking) {
                    replay.setSpeed(1.0);
                } else {
                    replay.setSpeed(stepSpeedUp(replay.getSpeed()));
                }
            }
            case FAST_FORWARD -> {
                if (leftClick) {
                    replay.seekTo(Math.max(0, replay.getTotalTicks() - 1));
                } else {
                    replay.seekRelative(sneaking ? 600 : 200);
                }
            }
        }
    }

    private static double stepSpeedDown(double currentSpeed) {
        if (currentSpeed == 0.0) {
            return -1.0;
        }
        for (int i = SPEED_LADDER.length - 1; i >= 0; i--) {
            if (SPEED_LADDER[i] < currentSpeed - 0.01) {
                return SPEED_LADDER[i];
            }
        }
        return SPEED_LADDER[0];
    }

    private static double stepSpeedUp(double currentSpeed) {
        if (currentSpeed == 0.0) {
            return 1.0;
        }
        for (double candidate : SPEED_LADDER) {
            if (candidate > currentSpeed + 0.01) {
                return candidate;
            }
        }
        return SPEED_LADDER[SPEED_LADDER.length - 1];
    }

    private enum ScrubAction {
        REWIND,
        SLOWER,
        STEP_BACK,
        PLAY_PAUSE,
        STEP_FORWARD,
        FASTER,
        FAST_FORWARD
    }

    private final class HotbarState implements SWPlayer.Component {

        final ItemStack[] savedSlots;
        final boolean switchedFromSpectator;
        int lastUseTick = Integer.MIN_VALUE;

        HotbarState(ItemStack[] savedSlots, boolean switchedFromSpectator) {
            this.savedSlots = savedSlots;
            this.switchedFromSpectator = switchedFromSpectator;
        }

        @Override
        public void onUnmount(SWPlayer swPlayer) {
            Player player = swPlayer.getPlayer();
            if (player.isOnline()) {
                restorePlayer(player, this);
            }
        }
    }
}
