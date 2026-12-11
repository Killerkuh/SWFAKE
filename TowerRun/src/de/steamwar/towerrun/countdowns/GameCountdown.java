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

public class GameCountdown extends Countdown {

    private long startTime = 0;

    public GameCountdown() {
        super(TowerRun.getInstance(), Config.GAME_TIMER, countdown -> Unit.INSTANCE, () -> {
            if (TowerRunGame.PLAYERS_ESCAPED.isEmpty()) {
                TowerRunGame.tie();
            } else {
                TowerRunGame.win(TowerRunGame.PLAYERS_ESCAPED.get(TowerRunGame.PLAYERS_ESCAPED.size() - 1));
            }
            return Unit.INSTANCE;
        });
    }

    /**
     * Sets the remaining time, which may also be longer than the time left.
     */
    public void setTime(int seconds) {
        // Skipping a negative time adds it
        skip(getRemaining() - seconds);
    }

    @Override
    protected void announce() {
        int time = getRemaining();
        if (time == 0) {
            return;
        }

        int timeMinutes = Math.floorDiv(time, 60);
        int timeSeconds = time % 60;

        TowerRun.getMessage().broadcastActionbar("GAME_TIME", String.format("%02d", timeMinutes), String.format("%02d", timeSeconds));
    }

    @Override
    protected void started() {
        startTime = System.currentTimeMillis();
    }

    @Override
    protected void stopped() {
        startTime = 0;
    }

    public int getPlayTimeInSeconds() {
        if (startTime == 0) return 0;
        return (int) ((System.currentTimeMillis() - startTime) / 1000);
    }
}
