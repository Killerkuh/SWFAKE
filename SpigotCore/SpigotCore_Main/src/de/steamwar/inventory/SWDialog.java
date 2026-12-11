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

package de.steamwar.inventory;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.SingleOptionDialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.ItemStack;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * A dialog screen (Minecraft 1.21.6+) built from legacy formatted strings, the dialog counterpart to {@link SWInventory}.
 * <p>
 * Inputs are shown above the buttons, and every button press sends their current values to its action. An action
 * either opens the next screen (a dialog or an inventory) or nothing, then the dialog closes.
 */
public class SWDialog {

    public static final int DEFAULT_BUTTON_WIDTH = 150;

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();
    private static final int BODY_WIDTH = 310;
    private static final int INPUT_WIDTH = 300;
    private static final ClickCallback.Options CALLBACK_OPTIONS = ClickCallback.Options.builder()
            .uses(1)
            .lifetime(Duration.ofMinutes(30))
            .build();

    // Counts the dialogs opened so far, an action that leaves it unchanged opened no follow-up dialog
    private static long opened = 0;

    private final Player player;
    private final String title;
    private final List<DialogBody> body = new ArrayList<>();
    private final List<DialogInput> inputs = new ArrayList<>();
    private final List<ActionButton> buttons = new ArrayList<>();
    private ActionButton exit;
    private int columns = 2;
    private DialogBase.DialogAfterAction afterAction = DialogBase.DialogAfterAction.WAIT_FOR_RESPONSE;

    public SWDialog(Player player, String title) {
        this.player = player;
        this.title = title;
    }

    public SWDialog text(String text) {
        body.add(DialogBody.plainMessage(LEGACY.deserialize(text), BODY_WIDTH));
        return this;
    }

    public SWDialog item(ItemStack item, String description) {
        body.add(DialogBody.item(item)
                .description(DialogBody.plainMessage(LEGACY.deserialize(description), BODY_WIDTH - 20))
                .showTooltip(true)
                .build());
        return this;
    }

    public SWDialog textInput(String key, String label, String initial, int maxLength) {
        String value = initial == null ? "" : initial;
        if (value.length() > maxLength) {
            value = value.substring(0, maxLength);
        }
        inputs.add(DialogInput.text(key, LEGACY.deserialize(label))
                .width(INPUT_WIDTH)
                .initial(value)
                .maxLength(maxLength)
                .build());
        return this;
    }

    public SWDialog booleanInput(String key, String label, boolean initial) {
        inputs.add(DialogInput.bool(key, LEGACY.deserialize(label)).initial(initial).build());
        return this;
    }

    /**
     * A drop-down of options, the action reads the id of the chosen one with {@link DialogResponseView#getText}.
     */
    public SWDialog optionInput(String key, String label, List<Option> options, String initialId) {
        List<SingleOptionDialogInput.OptionEntry> entries = options.stream()
                .map(option -> SingleOptionDialogInput.OptionEntry.create(option.id(), LEGACY.deserialize(option.label()), option.id().equals(initialId)))
                .toList();
        inputs.add(DialogInput.singleOption(key, LEGACY.deserialize(label), entries).width(INPUT_WIDTH).build());
        return this;
    }

    public SWDialog button(String label, String tooltip, Runnable action) {
        return button(label, tooltip, DEFAULT_BUTTON_WIDTH, response -> action.run());
    }

    public SWDialog button(String label, String tooltip, Consumer<DialogResponseView> action) {
        return button(label, tooltip, DEFAULT_BUTTON_WIDTH, action);
    }

    public SWDialog button(String label, String tooltip, int width, Consumer<DialogResponseView> action) {
        buttons.add(createButton(label, tooltip, width, callback(action)));
        return this;
    }

    /**
     * A button that asks the client to open {@code url}. The dialog stays open, so the dialog should not use the
     * default after action.
     */
    public SWDialog link(String label, String tooltip, String url) {
        buttons.add(createButton(label, tooltip, DEFAULT_BUTTON_WIDTH, DialogAction.staticAction(ClickEvent.openUrl(url))));
        return this;
    }

    /**
     * The button below the scrolling area, pressing Escape closes the dialog without it.
     */
    public SWDialog exit(String label, Runnable action) {
        exit = createButton(label, null, DEFAULT_BUTTON_WIDTH, callback(response -> action.run()));
        return this;
    }

    public SWDialog columns(int columns) {
        this.columns = columns;
        return this;
    }

    /**
     * Keeps the dialog interactive after a button press instead of showing a waiting screen until the next one.
     */
    public SWDialog keepOpen() {
        afterAction = DialogBase.DialogAfterAction.NONE;
        return this;
    }

    public void open() {
        DialogBase base = DialogBase.builder(LEGACY.deserialize(title))
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(afterAction)
                .body(body)
                .inputs(inputs)
                .build();
        DialogType type;
        if (buttons.isEmpty()) {
            type = exit == null ? DialogType.notice() : DialogType.notice(exit);
        } else {
            type = DialogType.multiAction(buttons).columns(columns).exitAction(exit).build();
        }

        opened++;
        player.showDialog(Dialog.create(factory -> factory.empty().base(base).type(type)));
    }

    private DialogAction callback(Consumer<DialogResponseView> action) {
        return DialogAction.customClick((response, audience) -> {
            if (!(audience instanceof Player clicker) || !clicker.getUniqueId().equals(player.getUniqueId())) return;

            long openedBefore = opened;
            action.accept(response);
            InventoryType openInventory = player.getOpenInventory().getType();
            if (opened == openedBefore && (openInventory == InventoryType.CRAFTING || openInventory == InventoryType.CREATIVE)) {
                player.closeDialog();
            }
        }, CALLBACK_OPTIONS);
    }

    private static ActionButton createButton(String label, String tooltip, int width, DialogAction action) {
        ActionButton.Builder builder = ActionButton.builder(LEGACY.deserialize(label)).width(width).action(action);
        if (tooltip != null) {
            builder.tooltip(LEGACY.deserialize(tooltip));
        }
        return builder.build();
    }

    public record Option(String id, String label) {
    }
}
