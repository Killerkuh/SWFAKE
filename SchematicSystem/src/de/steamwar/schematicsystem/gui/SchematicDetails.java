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

import com.sk89q.worldedit.extent.clipboard.Clipboard;
import de.steamwar.inventory.SWDialog;
import de.steamwar.inventory.SWItem;
import de.steamwar.inventory.UtilGui;
import de.steamwar.schematicsystem.SafeSchematicNode;
import de.steamwar.schematicsystem.SchematicSystem;
import de.steamwar.schematicsystem.autocheck.AutoChecker;
import de.steamwar.schematicsystem.commands.schematiccommand.SchematicCommandUtils;
import de.steamwar.sql.*;
import io.papermc.paper.dialog.DialogResponseView;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static de.steamwar.schematicsystem.gui.SchematicBrowser.text;

/**
 * The dialogs of one schematic or folder: its details with the editable settings, and the actions on it.
 */
class SchematicDetails {

    private static final int THREE_COLUMN_WIDTH = 100;

    private final Player player;
    private final SchematicBrowser browser;
    private final int nodeId;
    private SchematicNode node;

    SchematicDetails(Player player, SchematicNode node, SchematicBrowser browser) {
        this.player = player;
        this.browser = browser;
        this.nodeId = node.getId();
    }

    void open() {
        open(null);
    }

    void open(String notice) {
        node = SchematicNode.byId(nodeId);
        if (node == null) {
            browser.open();
            return;
        }

        SteamwarUser user = browser.actingUser();
        boolean owner = node.getOwner() == user.getId();
        boolean member = !owner && NodeMember.getNodeMember(nodeId, user.getId()) != null;
        boolean fightType = !node.isDir() && node.getSchemtype().fightType();

        SWDialog dialog = new SWDialog(player, msg(node.isDir() ? "GUI_DETAILS_TITLE_FOLDER" : "GUI_DETAILS_TITLE", node.getName()));
        dialog.item(icon(node), describe(user, owner));
        if (notice != null) {
            dialog.text(notice);
        }
        if (owner) {
            dialog.textInput("name", msg("GUI_NAME"), node.getName(), 64);
            if (fightType) {
                dialog.booleanInput("replaceColor", msg("GUI_DETAILS_COLOR"), node.replaceColor());
                if (node.allowReplay()) {
                    dialog.booleanInput("allowReplay", msg("GUI_DETAILS_REPLAY"), true);
                }
            }
        }

        if (!node.isDir()) {
            dialog.button(msg("GUI_DETAILS_LOAD"), msg("GUI_DETAILS_LOAD_HOVER"), THREE_COLUMN_WIDTH, response -> SchematicCommandUtils.loadSchem(player, node, -1));
            dialog.button(msg("GUI_DETAILS_REVISIONS"), msg("GUI_DETAILS_REVISIONS_HOVER"), THREE_COLUMN_WIDTH, response -> openRevisions());
        }
        if (owner) {
            if (!node.isDir()) {
                dialog.button(msg("GUI_DETAILS_DOWNLOAD"), msg("GUI_DETAILS_DOWNLOAD_HOVER"), THREE_COLUMN_WIDTH, response -> openDownload());
            }
            dialog.button(msg("GUI_DETAILS_SAVE"), msg("GUI_DETAILS_SAVE_HOVER"), THREE_COLUMN_WIDTH, this::save);
            if (!node.isDir()) {
                dialog.button(msg("GUI_DETAILS_TYPE"), msg("GUI_DETAILS_TYPE_HOVER"), THREE_COLUMN_WIDTH, response -> openType());
            }
            dialog.button(msg("GUI_DETAILS_ITEM"), msg("GUI_DETAILS_ITEM_HOVER"), THREE_COLUMN_WIDTH, response -> openItem(null));
        }
        if (owner || member) {
            dialog.button(msg("GUI_DETAILS_MOVE"), msg("GUI_DETAILS_MOVE_HOVER"), THREE_COLUMN_WIDTH, response -> openMove(SchematicBrowser.parentOf(node, user), null));
        }
        if (owner) {
            dialog.button(msg("GUI_DETAILS_MEMBERS"), msg("GUI_DETAILS_MEMBERS_HOVER"), THREE_COLUMN_WIDTH, response -> openMembers(null));
            if (node.getOwner() != 0) {
                dialog.button(msg("GUI_DETAILS_DELETE"), msg("GUI_DETAILS_DELETE_HOVER"), THREE_COLUMN_WIDTH, response -> openDelete(true));
            }
        } else if (member) {
            dialog.button(msg("GUI_DETAILS_REMOVE_ACCESS"), msg("GUI_DETAILS_REMOVE_ACCESS_HOVER"), THREE_COLUMN_WIDTH, response -> openDelete(false));
        }
        dialog.columns(3);
        dialog.exit(msg("GUI_BACK"), () -> browser.open());
        dialog.open();
    }

    private String describe(SteamwarUser user, boolean owner) {
        List<String> lines = new ArrayList<>();
        lines.add(msg("GUI_DETAILS_PATH", node.generateBreadcrumbs(user)));
        if (node.isDir()) {
            lines.add(msg("GUI_ENTRY_TYPE_FOLDER"));
        } else {
            lines.add(msg("GUI_ENTRY_TYPE", node.getSchemtype().name()));
        }
        lines.add(msg("GUI_ENTRY_OWNER", SteamwarUser.byId(node.getOwner()).getUserName()));
        lines.add(msg("GUI_ENTRY_UPDATED", SchematicBrowser.DATE_FORMAT.format(node.getLastUpdate().toInstant())));
        if (!node.isDir()) {
            lines.add(msg("GUI_DETAILS_REVISION_COUNT", NodeData.getRevisions(node)));
            if (node.getSchemtype().fightType() && !owner) {
                lines.add(msg("GUI_DETAILS_COLOR_STATE", msg(node.replaceColor() ? "ON" : "OFF")));
                lines.add(msg("GUI_DETAILS_REPLAY_STATE", msg(node.allowReplay() ? "ON" : "OFF")));
            }
        }

        Set<NodeMember> members = node.getMembers();
        if (!members.isEmpty()) {
            lines.add(msg("GUI_DETAILS_MEMBER_LIST", String.join("§7, §e", members.stream()
                    .map(member -> SteamwarUser.byId(member.getMember()).getUserName())
                    .sorted(String.CASE_INSENSITIVE_ORDER)
                    .toList())));
        }

        if (owner && !node.isDir() && node.getSchemtype().writeable()) {
            CheckedSchematic.getLastDeclinedOfNode(nodeId).stream().findFirst().ifPresent(checked ->
                    lines.add(msg("GUI_DETAILS_DECLINED", checked.getDeclineReason().replace('&', '§'))));
        }
        return String.join("\n", lines);
    }

    private void save(DialogResponseView response) {
        SteamwarUser user = browser.actingUser();
        String name = text(response, "name");
        if (!name.isEmpty() && !name.equals(node.getName())) {
            SafeSchematicNode.Result result = SafeSchematicNode.setName(user, node, name);
            if (!result.isSuccessful()) {
                open(msg("SAFE_NODE_" + result.name()));
                return;
            }
        }

        Boolean replaceColor = response.getBoolean("replaceColor");
        if (replaceColor != null && replaceColor != node.replaceColor()) {
            node.setReplaceColor(replaceColor);
        }

        if (Boolean.FALSE.equals(response.getBoolean("allowReplay")) && node.allowReplay()) {
            SWDialog dialog = new SWDialog(player, msg("GUI_REPLAY_OFF_TITLE"));
            dialog.text(msg("GUI_REPLAY_OFF_TEXT", node.getName()));
            dialog.button(msg("GUI_REPLAY_OFF_CONFIRM"), null, () -> {
                node.setAllowReplay(false);
                open(msg("GUI_DETAILS_SAVED"));
            });
            dialog.exit(msg("GUI_CANCEL"), () -> open());
            dialog.open();
            return;
        }
        open(msg("GUI_DETAILS_SAVED"));
    }

    private void openRevisions() {
        List<NodeData> revisions = NodeData.get(node);
        SWDialog dialog = new SWDialog(player, msg("GUI_REVISIONS_TITLE", node.getName()));
        dialog.text(msg(revisions.isEmpty() ? "GUI_REVISIONS_EMPTY" : "GUI_REVISIONS_TEXT"));
        for (int revision = revisions.size(); revision >= 1; revision--) {
            int selected = revision;
            String date = SchematicBrowser.DATE_FORMAT.format(revisions.get(revision - 1).getCreatedAt().getValue());
            dialog.button(msg(revision == revisions.size() ? "GUI_REVISION_LATEST" : "GUI_REVISION", revision, date), msg("GUI_REVISION_HOVER"),
                    () -> SchematicCommandUtils.loadSchem(player, node, selected));
        }
        dialog.exit(msg("GUI_BACK"), () -> open());
        dialog.open();
    }

    private void openDownload() {
        String link = SchematicCommandUtils.downloadLink(player, node);
        if (link == null) return;

        SWDialog dialog = new SWDialog(player, msg("GUI_DOWNLOAD_TITLE", node.getName()));
        dialog.text(msg("GUI_DOWNLOAD_TEXT"));
        dialog.link(msg("GUI_DOWNLOAD_OPEN"), link, link);
        dialog.columns(1);
        dialog.keepOpen();
        dialog.exit(msg("GUI_BACK"), () -> open());
        dialog.open();
    }

    private void openType() {
        Clipboard clipboard = null;
        try {
            clipboard = new SchematicData(node).load();
        } catch (IOException ignored) {
            // Without a clipboard the size of the schematic is unknown, the type change checks it again
        }

        Map<SchematicType, Boolean> fits = new LinkedHashMap<>();
        for (SchematicType type : SchematicType.values()) {
            if (!type.isAssignable()) continue;
            fits.put(type, clipboard == null || SchematicSystem.getGameModeConfig(type) == null
                    || AutoChecker.impl.sizeCheck(clipboard, SchematicSystem.getGameModeConfig(type)).fastOk());
        }
        openType(fits);
    }

    private void openType(Map<SchematicType, Boolean> fits) {
        SchematicType current = node.getSchemtype();
        SWDialog dialog = new SWDialog(player, msg("GUI_TYPE_TITLE", node.getName()));
        dialog.text(msg("GUI_TYPE_TEXT", current.name()));
        fits.forEach((type, fit) -> {
            if (type.equals(current)) {
                dialog.button(msg("GUI_TYPE_CURRENT", type.name()), msg("GUI_TYPE_CURRENT_HOVER"), THREE_COLUMN_WIDTH, response -> openType(fits));
            } else if (!fit) {
                dialog.button(msg("GUI_TYPE_TOO_BIG", type.name()), msg("GUI_CHANGE_TYPE_NOT_POSSIBLE"), THREE_COLUMN_WIDTH, response -> openType(fits));
            } else if (type.fightType()) {
                dialog.button(msg("GUI_TYPE_FIGHT", type.name()), msg("GUI_TYPE_SUBMIT_HOVER"), THREE_COLUMN_WIDTH, response -> changeType(type));
            } else {
                dialog.button(msg("GUI_TYPE_NORMAL", type.name()), msg("GUI_TYPE_SELECT_HOVER"), THREE_COLUMN_WIDTH, response -> changeType(type));
            }
        });
        dialog.columns(3);
        dialog.exit(msg("GUI_BACK"), () -> open());
        dialog.open();
    }

    private void changeType(SchematicType type) {
        // A fight type opens the submission dialog, a failed change reports the reason in chat after the dialog closed
        SchematicCommandUtils.changeType(player, node, type, null);
        SchematicNode changed = SchematicNode.byId(nodeId);
        if (changed != null && !changed.isDir() && changed.getSchemtype().equals(type)) {
            open(msg("GUI_TYPE_DONE", type.name()));
        }
    }

    private void openItem(String error) {
        Material current = SWItem.getMaterial(node.getItem());
        SWDialog dialog = new SWDialog(player, msg("GUI_ITEM_TITLE", node.getName()));
        dialog.item(icon(node), msg("GUI_ITEM_TEXT"));
        if (error != null) {
            dialog.text(error);
        }
        dialog.textInput("item", msg("GUI_ITEM_LABEL"), current.getKey().getKey(), 64);
        dialog.button(msg("GUI_ITEM_APPLY"), msg("GUI_ITEM_APPLY_HOVER"), THREE_COLUMN_WIDTH, response -> {
            String name = text(response, "item");
            Material material = Material.matchMaterial(name);
            if (material == null || !material.isItem() || material.isAir()) {
                openItem(msg("GUI_ERROR_UNKNOWN_ITEM", name));
                return;
            }
            setItem(material);
        });
        dialog.button(msg("GUI_ITEM_HELD"), msg("GUI_ITEM_HELD_HOVER"), THREE_COLUMN_WIDTH, response -> {
            Material held = player.getInventory().getItemInMainHand().getType();
            if (held.isAir()) {
                openItem(msg("GUI_ITEM_HELD_EMPTY"));
                return;
            }
            setItem(held);
        });
        dialog.button(msg("GUI_ITEM_BROWSE"), msg("GUI_ITEM_BROWSE_HOVER"), THREE_COLUMN_WIDTH, response ->
                UtilGui.openMaterialSelector(player, msg("GUI_CHANGE_ITEM"), material -> {
                    player.closeInventory();
                    setItem(material);
                }));
        dialog.columns(3);
        dialog.exit(msg("GUI_BACK"), () -> open());
        dialog.open();
    }

    private void setItem(Material material) {
        node.setItem(material.name());
        open(msg("GUI_ITEM_DONE", material.getKey().getKey()));
    }

    private void openMove(Integer targetId, String error) {
        SteamwarUser user = browser.actingUser();
        SchematicNode target = targetId == null ? null : SchematicNode.byId(targetId);
        if (targetId != null && target == null) {
            openMove(null, error);
            return;
        }

        SWDialog dialog = new SWDialog(player, msg("GUI_MOVE_TITLE", node.getName()));
        dialog.text(msg("GUI_MOVE_TARGET", target == null ? "/" : target.generateBreadcrumbs(user)));
        if (error != null) {
            dialog.text(error);
        }
        dialog.button(msg("GUI_MOVE_HERE"), msg("GUI_MOVE_HERE_HOVER"), () -> move(target));
        if (target == null) {
            dialog.button(msg("GUI_MOVE_UP_DISABLED"), null, () -> openMove(null, null));
        } else {
            dialog.button(msg("GUI_MOVE_UP"), null, () -> openMove(SchematicBrowser.parentOf(target, user), null));
        }

        List<SchematicNode> folders = new ArrayList<>(SchematicNode.list(user, targetId));
        folders.removeIf(folder -> !folder.isDir() || folder.getId() == nodeId);
        folders.sort(Comparator.comparing(SchematicNode::getName, String.CASE_INSENSITIVE_ORDER));
        for (SchematicNode folder : folders) {
            dialog.button(msg("GUI_ENTRY_FOLDER", folder.getName()), msg("GUI_ENTRY_OPEN_FOLDER"), () -> openMove(folder.getId(), null));
        }
        dialog.exit(msg("GUI_CANCEL"), () -> open());
        dialog.open();
    }

    private void move(SchematicNode target) {
        SteamwarUser user = browser.actingUser();
        Integer targetId = target == null ? null : target.getId();
        if (target != null && SchematicNode.parentsOfNode(user, target.getId()).stream().anyMatch(parent -> parent.getId() == nodeId)) {
            openMove(targetId, msg("COMMAND_MOVE_RECURSIVE"));
            return;
        }

        if (node.getOwner() == user.getId()) {
            SafeSchematicNode.Result result = SafeSchematicNode.setParent(user, node, target);
            if (!result.isSuccessful()) {
                openMove(targetId, msg("SAFE_NODE_" + result.name()));
                return;
            }
        } else {
            NodeMember member = NodeMember.getNodeMember(nodeId, user.getId());
            if (member == null) {
                open(msg("COMMAND_NOT_OWN"));
                return;
            }
            member.setParentId(targetId);
        }
        open(msg("GUI_MOVE_DONE", target == null ? "/" : target.generateBreadcrumbs(user)));
    }

    private void openMembers(String notice) {
        List<SteamwarUser> members = new ArrayList<>(NodeMember.getNodeMembers(nodeId).stream()
                .map(member -> SteamwarUser.byId(member.getMember()))
                .sorted(Comparator.comparing(SteamwarUser::getUserName, String.CASE_INSENSITIVE_ORDER))
                .toList());

        SWDialog dialog = new SWDialog(player, msg("GUI_MEMBERS_TITLE", node.getName()));
        dialog.text(msg(members.isEmpty() ? "GUI_MEMBERS_EMPTY" : "GUI_MEMBERS_TEXT", members.size()));
        if (notice != null) {
            dialog.text(notice);
        }
        dialog.textInput("player", msg("GUI_MEMBERS_ADD_LABEL"), "", 16);
        dialog.button(msg("GUI_MEMBERS_ADD"), msg("GUI_MEMBERS_ADD_HOVER"), response -> addMember(text(response, "player")));
        dialog.button(msg("GUI_MEMBERS_ADD_TEAM"), msg("GUI_MEMBERS_ADD_TEAM_HOVER"), () -> {
            schematicCommand("addteam");
            int added = NodeMember.getNodeMembers(nodeId).size() - members.size();
            if (added > 0) {
                openMembers(msg("GUI_MEMBERS_TEAM_ADDED", added));
            }
        });
        for (SteamwarUser member : members) {
            dialog.button(msg("GUI_MEMBERS_ENTRY", member.getUserName()), msg("GUI_MEMBERS_REMOVE_HOVER", member.getUserName()), () -> {
                schematicCommand("delmember", member.getUserName());
                if (NodeMember.getNodeMember(nodeId, member.getId()) == null) {
                    openMembers(msg("GUI_MEMBERS_REMOVED", member.getUserName()));
                }
            });
        }
        dialog.exit(msg("GUI_BACK"), () -> open());
        dialog.open();
    }

    private void addMember(String name) {
        if (name.isEmpty()) {
            openMembers(msg("GUI_MEMBERS_ADD_EMPTY"));
            return;
        }
        SteamwarUser target = SteamwarUser.get(name);
        if (target == null) {
            openMembers(msg("GUI_ERROR_UNKNOWN_PLAYER", name));
            return;
        }
        if (NodeMember.getNodeMember(nodeId, target.getId()) != null) {
            openMembers(msg("COMMAND_ADD_ALREADY", target.getUserName()));
            return;
        }

        // The command checks punishments and sends its reason to chat, which the closed dialog reveals
        schematicCommand("addmember", target.getUserName());
        if (NodeMember.getNodeMember(nodeId, target.getId()) != null) {
            openMembers(msg("GUI_MEMBERS_ADDED", target.getUserName()));
        }
    }

    private void openDelete(boolean owner) {
        String path = node.generateBreadcrumbs(browser.actingUser());
        SWDialog dialog = new SWDialog(player, msg(owner ? "GUI_DELETE_TITLE" : "GUI_REMOVE_ACCESS_TITLE", node.getName()));
        dialog.text(msg(owner ? "GUI_DELETE_TEXT" : "GUI_REMOVE_ACCESS_TEXT", path));
        dialog.button(msg(owner ? "GUI_DELETE_CONFIRM" : "GUI_REMOVE_ACCESS_CONFIRM"), null, () -> {
            SteamwarUser user = browser.actingUser();
            Integer parentId = SchematicBrowser.parentOf(node, user);
            if (!owner) {
                NodeMember member = NodeMember.getNodeMember(nodeId, user.getId());
                if (member != null) member.delete();
                browser.leave(nodeId, parentId, msg("GUI_REMOVE_ACCESS_DONE", path));
            } else if (node.isDir() && !SchematicNode.getSchematicNodeInNode(node).isEmpty()) {
                open(msg("COMMAND_DELETE_DIR_FULL"));
            } else {
                node.delete();
                browser.leave(nodeId, parentId, msg("GUI_DELETE_DONE", path));
            }
        });
        dialog.columns(1);
        dialog.exit(msg("GUI_CANCEL"), () -> open());
        dialog.open();
    }

    private void schematicCommand(String subcommand, String... arguments) {
        StringBuilder command = new StringBuilder("schematic ").append(subcommand).append(' ').append(node.generateBreadcrumbs(browser.actingUser()));
        for (String argument : arguments) {
            command.append(' ').append(argument);
        }
        player.performCommand(command.toString());
    }

    private static ItemStack icon(SchematicNode node) {
        Material material = SWItem.getMaterial(node.getItem());
        return new ItemStack(material.isItem() && !material.isAir() ? material : Material.BARRIER);
    }

    private String msg(String key, Object... params) {
        return browser.msg(key, params);
    }
}
