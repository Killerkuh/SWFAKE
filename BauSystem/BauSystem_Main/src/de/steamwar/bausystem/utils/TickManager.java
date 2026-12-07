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

package de.steamwar.bausystem.utils;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.ServerTickRateManager;
import org.bukkit.event.Listener;

public class TickManager implements Listener {
    // Before impl: the constructor uses it
    private static final ServerTickRateManager manager = MinecraftServer.getServer().tickRateManager();

    public static final TickManager impl = new TickManager();

    /** Ticks of the current step, vanilla only keeps the remaining ones */
    private int totalSteps;
    /** Tick rate set for the server, the server runs faster if a region needs it */
    private float tickRate = manager.tickrate();
    /** Tick rate the fastest region needs, 0 if none needs more than the server */
    private float regionTickRate = 0;

    private TickManager() {
        setBlockTpsPacket(true);
    }

    public boolean canFreeze() {
        return true;
    }

    /** Whether clients are told the tick rate is 20, so their animations stay smooth */
    public void setBlockTpsPacket(boolean block) {
        ServerTickRateManager.steamwar$fakeTickRate = block;
        manager.updateStateToClients();
    }

    public void setTickRate(float tickRate) {
        if (isFrozen()) {
            setFreeze(false);
        }
        this.tickRate = tickRate;
        updateTickRate();
    }

    /** Lets the server run at least at the given tick rate, so a region can run faster than the others */
    public void setRegionTickRate(float regionTickRate) {
        this.regionTickRate = regionTickRate;
        updateTickRate();
    }

    private void updateTickRate() {
        float serverTickRate = Math.max(tickRate, regionTickRate);
        if (serverTickRate != manager.tickrate()) manager.setTickRate(serverTickRate);
    }

    public boolean isFrozen() {
        return manager.isFrozen();
    }

    public void setFreeze(boolean freeze) {
        manager.setFrozen(freeze);
    }

    /**
     * Whether the game runs in the current tick: not frozen, or frozen but stepping. Valid from the start of the tick's
     * game logic on, e.g. in scheduler tasks and ServerTickEndEvent.
     */
    public boolean isGameRunning() {
        return manager.runsNormally();
    }

    /**
     * {@link #isGameRunning()} for the tick that is about to run, for ServerTickStartEvent: the server decides it right
     * after that event, the same way.
     */
    public boolean willGameRunThisTick() {
        return !manager.isFrozen() || manager.frozenTicksToRun() > 0;
    }

    /** Freezes the game and runs the given number of ticks */
    public void stepTicks(int ticks) {
        if (manager.isSprinting()) {
            manager.stopSprinting();
        } else if (manager.isSteppingForward()) {
            manager.stopStepping();
        }
        this.totalSteps = ticks;
        manager.setFrozen(true);
        manager.stepGameIfPaused(ticks);
    }

    public void sprintTicks(int ticks) {
        if (manager.isSteppingForward()) {
            manager.stopStepping();
        } else if (manager.isSprinting()) {
            manager.stopSprinting();
        }
        manager.requestGameToSprint(ticks, true);
    }

    public boolean isSprinting() {
        return manager.isSprinting();
    }

    public boolean isStepping() {
        return manager.isSteppingForward();
    }

    public float getTickRate() {
        return tickRate;
    }

    /** The tick rate the server actually runs at, can be higher than {@link #getTickRate()} for a faster region */
    public float getServerTickRate() {
        return manager.tickrate();
    }

    public long getRemainingTicks() {
        if (isSprinting()) {
            return manager.remainingSprintTicks;
        } else {
            return manager.frozenTicksToRun();
        }
    }

    public long getDoneTicks() {
        return getTotalTicks() - getRemainingTicks();
    }

    public long getTotalTicks() {
        return isSprinting() ? manager.scheduledCurrentSprintTicks : totalSteps;
    }
}
