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

package de.steamwar.towerrun.countdowns;

import de.steamwar.gamecore.countdown.Countdown;
import de.steamwar.towerrun.TowerRun;
import de.steamwar.towerrun.config.Config;
import de.steamwar.towerrun.game.TowerRunGame;
import kotlin.Unit;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.scheduler.BukkitTask;

/**
 * Starts the round once enough players are online, and starts over whenever too few are left. Bound to the lobby, it
 * checks the players every second while the lobby lasts.
 */
public class LobbyCountdown extends Countdown {

    private boolean override = false;
    private BukkitTask waiting;

    public LobbyCountdown() {
        super(TowerRun.getInstance(), Config.LOBBY_TIMER, countdown -> Unit.INSTANCE, () -> {
            TowerRunGame.prepareTowerOrStart();
            return Unit.INSTANCE;
        });
    }

    /**
     * Shortens the countdown to the seconds, and starts it even with too few players.
     */
    public void skipTo(int seconds) {
        if (waiting == null || (getRunning() ? getRemaining() : getDuration()) <= seconds) {
            return;
        }

        override = true;
        if (getRunning()) {
            skip(getRemaining() - seconds);
        } else {
            start(seconds);
        }
    }

    @Override
    public void enable() {
        waiting = Bukkit.getScheduler().runTaskTimer(TowerRun.getInstance(), this::waitForPlayers, 0, 20);
    }

    @Override
    public void disable() {
        waiting.cancel();
        waiting = null;
        stop();
        override = false;
    }

    private boolean canStart() {
        return override || Bukkit.getOnlinePlayers().size() >= Config.MIN_PLAYERS;
    }

    private void waitForPlayers() {
        if (!canStart()) {
            stop();
            TowerRun.getMessage().broadcastActionbar("GAME_WAITING");
        } else if (!getRunning()) {
            start(getDuration());
        }
    }

    @Override
    protected void announce() {
        if (!canStart()) {
            // Players left since the last check, the round must not start
            stop();
            return;
        }
        if (getRemaining() == 0) {
            return;
        }

        TowerRun.getMessage().broadcastActionbar("GAME_STARTING", getRemaining());
        if (getRemaining() < 10) {
            Bukkit.getOnlinePlayers().forEach(player -> player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1, 1));
        }
    }
}
