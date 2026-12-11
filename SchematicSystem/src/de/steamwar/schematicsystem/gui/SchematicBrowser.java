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

package de.steamwar.schematicsystem.gui;

import de.steamwar.inventory.SWDialog;
import de.steamwar.schematicsystem.SchematicSystem;
import de.steamwar.schematicsystem.commands.schematiccommand.SchematicCommandUtils;
import de.steamwar.sql.NodeMember;
import de.steamwar.sql.SchematicNode;
import de.steamwar.sql.SchematicType;
import de.steamwar.sql.SteamwarUser;
import io.papermc.paper.dialog.DialogResponseView;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * The schematic browser of {@code /schem gui}: the folders and schematics of the player or the public ones, searchable
 * across all folders. One instance keeps the state of one player's session while they move between its dialogs.
 */
public class SchematicBrowser {

    static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.systemDefault());
    private static final int PAGE_SIZE = 40;
    private static final String ANY_TYPE = "any";

    private final Player player;
    private boolean publicView = false;
    private Integer folderId = null;
    private String search = "";
    private Sorting sorting = Sorting.NAME;
    private boolean descending = false;
    private SchematicType typeFilter = null;
    private SteamwarUser ownerFilter = null;
    private Material itemFilter = null;
    private int page = 0;

    public SchematicBrowser(Player player) {
        this.player = player;
    }

    public void open() {
        open(null);
    }

    /**
     * @param notice a line shown above the entries, such as the result of the last action
     */
    public void open(String notice) {
        SchematicNode folder = currentFolder();
        boolean searching = isSearching();
        List<SchematicNode> nodes = searching ? searchResults() : new ArrayList<>(SchematicNode.list(browsedUser(), folderId));
        nodes.removeIf(node -> node.getName().equals("//copy"));
        nodes.sort(comparator());

        int pages = Math.max(1, (nodes.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        page = Math.min(page, pages - 1);

        SWDialog dialog = new SWDialog(player, msg(publicView ? "GUI_TITLE_PUBLIC" : "GUI_TITLE"));
        dialog.text(msg("GUI_PATH", folder == null ? "/" : folder.generateBreadcrumbs(browsedUser())));
        if (searching) {
            dialog.text(msg("GUI_SEARCH_RESULTS", nodes.size(), describeSearch()));
        } else if (nodes.isEmpty()) {
            dialog.text(msg("GUI_EMPTY_FOLDER"));
        }
        if (pages > 1) {
            dialog.text(msg("GUI_PAGE", page + 1, pages));
        }
        if (notice != null) {
            dialog.text(notice);
        }
        dialog.textInput("search", msg("GUI_SEARCH"), search, 64);

        dialog.button(msg("GUI_SEARCH_BUTTON"), msg("GUI_SEARCH_BUTTON_HOVER"), response -> {
            search = text(response, "search");
            page = 0;
            open();
        });
        dialog.button(msg("GUI_FILTER_BUTTON"), msg("GUI_FILTER_BUTTON_HOVER"), () -> openFilter(null));
        if (publicView) {
            dialog.button(msg("GUI_NEW_FOLDER_DISABLED"), msg("GUI_NEW_FOLDER_PUBLIC"), () -> open());
            dialog.button(msg("GUI_SHOW_OWN"), msg("GUI_SHOW_OWN_HOVER"), () -> switchView(false));
        } else {
            dialog.button(msg("GUI_NEW_FOLDER"), msg("GUI_NEW_FOLDER_HOVER"), () -> openNewFolder(null));
            dialog.button(msg("GUI_SHOW_PUBLIC"), msg("GUI_SHOW_PUBLIC_HOVER"), () -> switchView(true));
        }
        if (folder != null && !searching) {
            dialog.button(msg("GUI_FOLDER_SETTINGS"), msg("GUI_FOLDER_SETTINGS_HOVER"), () -> new SchematicDetails(player, folder, this).open());
            dialog.button(msg("GUI_TO_ROOT"), msg("GUI_TO_ROOT_HOVER"), () -> openFolder(null));
        }

        for (SchematicNode node : nodes.subList(page * PAGE_SIZE, Math.min(nodes.size(), (page + 1) * PAGE_SIZE))) {
            dialog.button(label(node), tooltip(node, searching), () -> select(node));
        }

        if (pages > 1) {
            dialog.button(msg("GUI_PREVIOUS_PAGE"), null, () -> {
                page = (page + pages - 1) % pages;
                open();
            });
            dialog.button(msg("GUI_NEXT_PAGE"), null, () -> {
                page = (page + 1) % pages;
                open();
            });
        }

        if (searching) {
            dialog.exit(msg("GUI_CLEAR_SEARCH"), () -> {
                clearSearch();
                open();
            });
        } else if (folder != null) {
            dialog.exit(msg("GUI_UP"), () -> openFolder(parentOf(folder, browsedUser())));
        } else {
            dialog.exit(msg("GUI_CLOSE"), () -> {
            });
        }
        dialog.open();
    }

    /**
     * Opens the browser in the folder {@code parentId} if it showed the deleted node {@code nodeId}.
     */
    void leave(int nodeId, Integer parentId, String notice) {
        if (folderId != null && folderId == nodeId) {
            folderId = parentId;
        }
        open(notice);
    }

    SteamwarUser actingUser() {
        return SchematicCommandUtils.getUser(player);
    }

    private SteamwarUser browsedUser() {
        return publicView ? SteamwarUser.byId(0) : actingUser();
    }

    private SchematicNode currentFolder() {
        if (folderId == null) return null;

        SchematicNode folder = SchematicNode.byId(folderId);
        if (folder == null) {
            folderId = null;
        }
        return folder;
    }

    private void select(SchematicNode node) {
        if (node.isDir()) {
            clearSearch();
            openFolder(node.getId());
        } else {
            new SchematicDetails(player, node, this).open();
        }
    }

    private void openFolder(Integer id) {
        folderId = id;
        page = 0;
        open();
    }

    private void switchView(boolean publicView) {
        this.publicView = publicView;
        folderId = null;
        ownerFilter = null;
        page = 0;
        open();
    }

    /**
     * The folder {@code user} sees {@code node} in, members place shared nodes in their own folders.
     */
    static Integer parentOf(SchematicNode node, SteamwarUser user) {
        NodeMember member = NodeMember.getNodeMember(node.getId(), user.getId());
        if (member != null) {
            return member.getParent().orElse(null);
        }
        return node.getParent();
    }

    private boolean isSearching() {
        return !search.isEmpty() || typeFilter != null || ownerFilter != null || itemFilter != null;
    }

    private void clearSearch() {
        search = "";
        typeFilter = null;
        ownerFilter = null;
        itemFilter = null;
        page = 0;
    }

    private List<SchematicNode> searchResults() {
        String query = search.toLowerCase(Locale.ROOT);
        List<SchematicNode> results = new ArrayList<>();
        for (SchematicNode node : SchematicNode.getAll(browsedUser())) {
            if (!node.getName().toLowerCase(Locale.ROOT).contains(query)) continue;
            if (typeFilter != null && (node.isDir() || !node.getSchemtype().equals(typeFilter))) continue;
            if (ownerFilter != null && node.getOwner() != ownerFilter.getId()) continue;
            if (itemFilter != null && !node.getItem().equals(itemFilter.name())) continue;
            results.add(node);
        }
        return results;
    }

    private String describeSearch() {
        List<String> parts = new ArrayList<>();
        if (!search.isEmpty()) parts.add(msg("GUI_FILTER_NAME", search));
        if (typeFilter != null) parts.add(msg("GUI_FILTER_TYPE", typeFilter.name()));
        if (ownerFilter != null) parts.add(msg("GUI_FILTER_OWNER", ownerFilter.getUserName()));
        if (itemFilter != null) parts.add(msg("GUI_FILTER_ITEM", itemFilter.getKey().getKey()));
        return String.join("§8, ", parts);
    }

    private Comparator<SchematicNode> comparator() {
        Comparator<SchematicNode> order = descending ? sorting.comparator.reversed() : sorting.comparator;
        return Comparator.comparing((SchematicNode node) -> !node.isDir()).thenComparing(order);
    }

    private String label(SchematicNode node) {
        if (node.isDir()) {
            return msg("GUI_ENTRY_FOLDER", node.getName());
        }
        SchematicType type = node.getSchemtype();
        if (type.check()) {
            return msg("GUI_ENTRY_SCHEMATIC_IN_CHECK", node.getName());
        } else if (type.fightType()) {
            return msg("GUI_ENTRY_SCHEMATIC_FIGHT", node.getName());
        }
        return msg("GUI_ENTRY_SCHEMATIC", node.getName());
    }

    private String tooltip(SchematicNode node, boolean showPath) {
        List<String> lines = new ArrayList<>();
        if (showPath) {
            lines.add(msg("GUI_ENTRY_PATH", node.generateBreadcrumbs(browsedUser())));
        }
        if (node.isDir()) {
            lines.add(msg("GUI_ENTRY_TYPE_FOLDER"));
        } else {
            lines.add(msg("GUI_ENTRY_TYPE", node.getSchemtype().name()));
            lines.add(msg("GUI_ENTRY_UPDATED", DATE_FORMAT.format(node.getLastUpdate().toInstant())));
        }
        if (node.getOwner() != browsedUser().getId()) {
            lines.add(msg("GUI_ENTRY_OWNER", SteamwarUser.byId(node.getOwner()).getUserName()));
        }
        lines.add(msg(node.isDir() ? "GUI_ENTRY_OPEN_FOLDER" : "GUI_ENTRY_OPEN_SCHEMATIC"));
        return String.join("\n", lines);
    }

    private void openFilter(String error) {
        SWDialog dialog = new SWDialog(player, msg("GUI_FILTER_TITLE"));
        if (error != null) {
            dialog.text(error);
        }

        dialog.optionInput("sorting", msg("GUI_FILTER_SORTING"), Arrays.stream(Sorting.values())
                .map(value -> new SWDialog.Option(value.name(), msg(value.messageKey)))
                .toList(), sorting.name());
        dialog.booleanInput("descending", msg("GUI_FILTER_DESCENDING"), descending);

        List<SWDialog.Option> types = new ArrayList<>();
        types.add(new SWDialog.Option(ANY_TYPE, msg("GUI_FILTER_ANY_TYPE")));
        SchematicType.values().forEach(type -> types.add(new SWDialog.Option(type.toDB(), type.name())));
        dialog.optionInput("type", msg("GUI_FILTER_TYPE_LABEL"), types, typeFilter == null ? ANY_TYPE : typeFilter.toDB());
        dialog.textInput("owner", msg("GUI_FILTER_OWNER_LABEL"), ownerFilter == null ? "" : ownerFilter.getUserName(), 16);
        dialog.textInput("item", msg("GUI_FILTER_ITEM_LABEL"), itemFilter == null ? "" : itemFilter.getKey().getKey(), 64);

        dialog.button(msg("GUI_FILTER_APPLY"), null, this::applyFilter);
        dialog.button(msg("GUI_FILTER_RESET"), null, () -> {
            clearSearch();
            sorting = Sorting.NAME;
            descending = false;
            open();
        });
        dialog.exit(msg("GUI_BACK"), () -> open());
        dialog.open();
    }

    private void applyFilter(DialogResponseView response) {
        String ownerName = text(response, "owner");
        SteamwarUser owner = null;
        if (!ownerName.isEmpty()) {
            owner = SteamwarUser.get(ownerName);
            if (owner == null) {
                openFilter(msg("GUI_ERROR_UNKNOWN_PLAYER", ownerName));
                return;
            }
        }

        String itemName = text(response, "item");
        Material item = null;
        if (!itemName.isEmpty()) {
            item = Material.matchMaterial(itemName);
            if (item == null || !item.isItem()) {
                openFilter(msg("GUI_ERROR_UNKNOWN_ITEM", itemName));
                return;
            }
        }

        try {
            sorting = Sorting.valueOf(text(response, "sorting"));
        } catch (IllegalArgumentException e) {
            sorting = Sorting.NAME;
        }
        descending = Boolean.TRUE.equals(response.getBoolean("descending"));
        String type = text(response, "type");
        typeFilter = type.equals(ANY_TYPE) ? null : SchematicType.fromDB(type);
        ownerFilter = owner;
        itemFilter = item;
        page = 0;
        open();
    }

    private void openNewFolder(String error) {
        SchematicNode folder = currentFolder();
        SWDialog dialog = new SWDialog(player, msg("GUI_NEW_FOLDER_TITLE"));
        dialog.text(msg("GUI_NEW_FOLDER_IN", folder == null ? "/" : folder.generateBreadcrumbs(actingUser())));
        if (error != null) {
            dialog.text(error);
        }
        dialog.textInput("name", msg("GUI_NAME"), "", 64);
        dialog.button(msg("GUI_NEW_FOLDER_CREATE"), null, response -> {
            String name = text(response, "name");
            if (SchematicNode.invalidSchemName(new String[]{name})) {
                openNewFolder(msg("SAFE_NODE_INVALID_NAME"));
                return;
            }
            if (SchematicNode.list(actingUser(), folderId).stream().anyMatch(node -> node.getName().equalsIgnoreCase(name))) {
                openNewFolder(msg("SAFE_NODE_ALREADY_IN_DIRECTORY"));
                return;
            }
            SchematicNode.createSchematicDirectory(actingUser().getId(), name, folderId);
            open(msg("GUI_NEW_FOLDER_DONE", name));
        });
        dialog.exit(msg("GUI_CANCEL"), () -> open());
        dialog.open();
    }

    String msg(String key, Object... params) {
        return SchematicSystem.MESSAGE.parse(key, player, params);
    }

    static String text(DialogResponseView response, String key) {
        String value = response.getText(key);
        return value == null ? "" : value.trim();
    }

    private enum Sorting {
        NAME("GUI_SORTING_NAME", Comparator.comparing(SchematicNode::getName, String.CASE_INSENSITIVE_ORDER)),
        TYPE("GUI_SORTING_TYPE", Comparator.comparing((SchematicNode node) -> node.isDir() ? "" : node.getSchemtype().name())
                .thenComparing(SchematicNode::getName, String.CASE_INSENSITIVE_ORDER)),
        LAST_UPDATED("GUI_SORTING_UPDATED", Comparator.comparing(SchematicNode::getLastUpdate));

        private final String messageKey;
        private final Comparator<SchematicNode> comparator;

        Sorting(String messageKey, Comparator<SchematicNode> comparator) {
            this.messageKey = messageKey;
            this.comparator = comparator;
        }
    }
}
