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

package de.steamwar.bausystem.features.region;

import de.steamwar.bausystem.BauSystem;
import de.steamwar.bausystem.region.Region;
import de.steamwar.command.SWCommand;
import de.steamwar.linkage.Linked;
import org.bukkit.entity.Player;

@Linked
public class TestblockPasteCommand extends SWCommand {

    public TestblockPasteCommand() {
        super("testblockpaste", "tbpaste", "tbp");
    }

    @Register(description = "REGION_TB_HELP_PASTE")
    public void pasteCommand(@Validator Player p, @OptionalValue("") @StaticValue(value = {"", "-a", "-s", "-as", "-sa"}, allowISE = true) int option) {
        Region.Area testblockArea = Region.getRegion(p.getLocation()).getTestblockArea();
        if (testblockArea.isEmpty()) {
            BauSystem.MESSAGE.send("REGION_TB_NO_REGION", p);
            return;
        }

        boolean ignoreAir = option == 1 || option >= 3;
        boolean selectPasted = option >= 2;
        RegionCommand.pasteFromClipboard(p, testblockArea.getCopyPoint(), ignoreAir, selectPasted);
        BauSystem.MESSAGE.send("REGION_REGION_PASTE_DONE", p);
    }
}
