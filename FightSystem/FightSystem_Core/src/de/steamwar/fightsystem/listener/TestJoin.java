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

package de.steamwar.fightsystem.listener;

import de.steamwar.fightsystem.ArenaMode;
import de.steamwar.fightsystem.Config;
import de.steamwar.fightsystem.FightSystem;
import de.steamwar.fightsystem.states.FightState;
import de.steamwar.fightsystem.states.StateDependentListener;
import de.steamwar.linkage.Linked;
import de.steamwar.sql.BauweltMember;
import de.steamwar.sql.SteamwarUser;
import de.steamwar.sql.UserPerm;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

@Linked
public class TestJoin implements Listener {

    public TestJoin() {
        new StateDependentListener(ArenaMode.Test, FightState.All, this);
    }

    @EventHandler
    public void handlePlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();

        if (Config.ReplayID != 0 && !SteamwarUser.get(player.getUniqueId()).hasPerm(UserPerm.MODERATION)) {
            FightSystem.getMessage().send("CHECK_JOIN_DENIED", player);
            player.kickPlayer("");
            return;
        }

        if (isBauSpectator(player)) {
            FightSystem.getMessage().send("TEST_JOIN_DENIED", player);
            player.kickPlayer("");
            return;
        }

        player.setOp(true);

        if (FightState.getFightState() == FightState.PRE_LEADER_SETUP) {
            FightState.setFightState(FightState.PRE_SCHEM_SETUP);
            FightState.setFightState(FightState.POST_SCHEM_SETUP);
        }
    }

    private boolean isBauSpectator(Player player) {
        // Reviewers and moderators join foreign check arenas and replays without being build members
        if (Config.BauOwner == null || Config.mode == ArenaMode.CHECK || Config.ReplayID != 0 || Config.BauOwner.equals(player.getUniqueId())) return false;

        BauweltMember member = BauweltMember.getBauMember(SteamwarUser.get(Config.BauOwner).getId(), SteamwarUser.get(player.getUniqueId()).getId());
        return member == null || !member.isBuild();
    }
}
