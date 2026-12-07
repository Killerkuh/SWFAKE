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
public class TestblockCopyCommand extends SWCommand {

    public TestblockCopyCommand() {
        super("testblockcopy", "tbcopy", "tbc");
    }

    @Register(description = "REGION_TB_HELP_COPY")
    public void copyCommand(@Validator Player p, @OptionalValue("") @StaticValue(value = {"", "-e"}, allowISE = true) int option) {
        Region.Area testblockArea = Region.getRegion(p.getLocation()).getTestblockArea();
        if (testblockArea.isEmpty()) {
            BauSystem.MESSAGE.send("REGION_TB_NO_REGION", p);
            return;
        }

        boolean extension = option == 1;
        RegionCommand.copyToClipboard(p, testblockArea.getMinPoint(extension), testblockArea.getMaxPoint(extension), testblockArea.getCopyPoint());
        BauSystem.MESSAGE.send("REGION_TB_COPY_DONE", p);
    }
}
